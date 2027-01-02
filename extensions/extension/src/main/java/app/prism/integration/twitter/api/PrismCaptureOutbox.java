package app.prism.integration.twitter.api;

import app.prism.integration.twitter.api.PrismPostCapture.Outcome;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/** Stores pending saves in app-private storage. Entries contain no authentication tokens. */
final class PrismCaptureOutbox {
    private static final int CAPACITY = 32;
    private static final int MAX_ATTEMPTS = 10;
    private static final int MAX_ENTRY_BYTES = 8192;
    private static final Object PROCESS_LOCK = new Object();

    enum Queued { ACCEPTED, ALREADY_PENDING, UNAVAILABLE }
    enum Completion { RETRY, SAVED, FAILED, REMOVED }

    interface Jobs {
        UUID operationAt(int slot);
        boolean occupied(int slot);
        boolean schedule(int slot, UUID operation);
        void cancel(int slot, UUID operation);
    }

    static final class Entry {
        final int slot;
        final String postId;
        final String origin;
        final UUID connectionId;
        final int failures;
        /** Why delivery ended. Kept until the user retries or dismisses it, or null while pending. */
        final Outcome failed;
        final PrismCaptureRequest request;

        Entry(int slot, String postId, String origin, UUID connectionId, int failures, Outcome failed,
                PrismCaptureRequest request) {
            this.slot = slot;
            this.postId = postId;
            this.origin = origin;
            this.connectionId = connectionId;
            this.failures = failures;
            this.failed = failed;
            this.request = request;
        }

        boolean belongsTo(PrismConnection connection) {
            return connection != null && connectionId.equals(connection.connectionId())
                    && origin.equals(connection.origin().toString());
        }
    }

    private final Path directory;

    PrismCaptureOutbox(Path directory) {
        this.directory = directory;
    }

    Queued enqueue(String postId, PrismConnection connection, PrismCaptureRequest request, Jobs jobs) throws IOException {
        return locked(() -> {
            int freeSlot = -1;
            boolean pending = false;
            boolean scheduled = true;
            for (int slot = 0; slot < CAPACITY; slot++) {
                Entry entry = read(slot);
                if (entry != null && entry.failed != null) {
                    if (!entry.postId.equals(postId)) continue;
                    Files.deleteIfExists(file(slot));
                    entry = null;
                }
                if (entry != null && !entry.belongsTo(connection)) {
                    Files.deleteIfExists(file(slot));
                    jobs.cancel(slot, entry.request.operationId());
                    entry = null;
                }
                if (entry == null) {
                    if (freeSlot == -1 && !jobs.occupied(slot)) freeSlot = slot;
                } else {
                    UUID operation = entry.request.operationId();
                    UUID active = jobs.operationAt(slot);
                    boolean armed = operation.equals(active) || (active == null && jobs.schedule(slot, operation));
                    if (entry.postId.equals(postId)) {
                        pending = true;
                        scheduled = armed;
                    }
                }
            }
            if (pending) return scheduled ? Queued.ALREADY_PENDING : Queued.UNAVAILABLE;
            if (freeSlot == -1) return Queued.UNAVAILABLE;

            // Store first: if the process dies before the job is scheduled, resume() picks the save up.
            write(new Entry(freeSlot, postId, connection.origin().toString(), connection.connectionId(), 0, null,
                    request));
            if (jobs.schedule(freeSlot, request.operationId())) return Queued.ACCEPTED;
            Files.deleteIfExists(file(freeSlot));
            return Queued.UNAVAILABLE;
        });
    }

    /** Schedules stored saves to run now, whether their job was lost in a force stop or is backing off. */
    void resume(Jobs jobs) throws IOException {
        locked(() -> {
            for (int slot = 0; slot < CAPACITY; slot++) {
                Entry entry = read(slot);
                if (entry == null || entry.failed != null) continue;
                UUID operation = entry.request.operationId();
                jobs.cancel(slot, operation);
                jobs.schedule(slot, operation);
            }
            return null;
        });
    }

    Entry load(int slot, UUID operation) throws IOException {
        if (!validSlot(slot)) return null;
        return locked(() -> matching(slot, operation));
    }

    /** An unreachable Prism is retried without limit. Other retries stop after MAX_ATTEMPTS. */
    Completion complete(Entry entry, Outcome outcome) throws IOException {
        return locked(() -> {
            Entry current = matching(entry.slot, entry.request.operationId());
            if (current == null) return Completion.REMOVED;
            if (outcome == Outcome.SAVED || outcome == Outcome.ALREADY_SAVED) {
                Files.delete(file(current.slot));
                return Completion.SAVED;
            }
            if (outcome.isUnreachable()) return Completion.RETRY;
            int failures = current.failures + 1;
            boolean retry = outcome.canRetry() && failures < MAX_ATTEMPTS;
            write(new Entry(current.slot, current.postId, current.origin, current.connectionId, failures,
                    retry ? null : outcome, current.request));
            return retry ? Completion.RETRY : Completion.FAILED;
        });
    }

    List<Outcome> failures() throws IOException {
        return locked(() -> {
            List<Outcome> failures = new ArrayList<>();
            for (Entry entry : failedEntries()) failures.add(entry.failed);
            return failures;
        });
    }

    /** Queues every failed save again for the current connection. Returns their post IDs. */
    List<String> retryFailed(PrismConnection connection, Jobs jobs) throws IOException {
        return locked(() -> {
            List<String> posts = new ArrayList<>();
            for (Entry entry : failedEntries()) {
                if (jobs.occupied(entry.slot)) continue;
                PrismCaptureRequest request;
                try {
                    request = entry.request.renewed();
                } catch (JSONException error) {
                    throw new IOException("Could not renew the failed Prism save.", error);
                }
                write(new Entry(entry.slot, entry.postId, connection.origin().toString(), connection.connectionId(), 0,
                        null, request));
                if (jobs.schedule(entry.slot, request.operationId())) posts.add(entry.postId);
                else write(entry);
            }
            return posts;
        });
    }

    void discardFailed() throws IOException {
        locked(() -> {
            for (Entry entry : failedEntries()) Files.deleteIfExists(file(entry.slot));
            return null;
        });
    }

    private List<Entry> failedEntries() throws IOException {
        List<Entry> failed = new ArrayList<>();
        for (int slot = 0; slot < CAPACITY; slot++) {
            Entry entry = read(slot);
            if (entry != null && entry.failed != null) failed.add(entry);
        }
        return failed;
    }

    void clear(Jobs jobs) throws IOException {
        locked(() -> {
            for (int slot = 0; slot < CAPACITY; slot++) {
                UUID operation = jobs.operationAt(slot);
                if (operation != null) jobs.cancel(slot, operation);
                Files.deleteIfExists(file(slot));
            }
            Files.deleteIfExists(directory.resolve("pending.tmp"));
            return null;
        });
    }

    static boolean validSlot(int slot) {
        return slot >= 0 && slot < CAPACITY;
    }

    private Entry matching(int slot, UUID operation) throws IOException {
        Entry entry = read(slot);
        return entry != null && entry.failed == null && entry.request.operationId().equals(operation) ? entry : null;
    }

    private Entry read(int slot) throws IOException {
        Path path = file(slot);
        try {
            if (Files.size(path) > MAX_ENTRY_BYTES) throw new IOException("Prism save exceeded the queue limit.");
            JSONObject json = new JSONObject(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            return new Entry(slot, json.getString("postId"), json.getString("origin"),
                    UUID.fromString(json.getString("connectionId")), json.getInt("failures"),
                    json.has("failed") ? Outcome.valueOf(json.getString("failed")) : null,
                    PrismCaptureRequest.restore(json.getString("request")));
        } catch (NoSuchFileException empty) {
            return null;
        } catch (JSONException | IllegalArgumentException error) {
            throw new IOException("Could not read the pending Prism save.", error);
        }
    }

    private void write(Entry entry) throws IOException {
        byte[] bytes;
        try {
            bytes = new JSONObject().put("postId", entry.postId).put("origin", entry.origin)
                    .put("connectionId", entry.connectionId.toString()).put("failures", entry.failures)
                    .put("failed", entry.failed == null ? null : entry.failed.name())
                    .put("request", entry.request.json()).toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException error) {
            throw new IOException("Could not encode the pending Prism save.", error);
        }
        if (bytes.length > MAX_ENTRY_BYTES) throw new IOException("Prism save exceeded the queue limit.");

        Path temporary = directory.resolve("pending.tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                output.write(bytes);
                output.getFD().sync();
            }
            Files.move(temporary, file(entry.slot), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Path file(int slot) {
        return directory.resolve(slot + ".json");
    }

    private <T> T locked(Operation<T> operation) throws IOException {
        synchronized (PROCESS_LOCK) {
            Files.createDirectories(directory);
            try (FileChannel channel = FileChannel.open(directory.resolve("outbox.lock"), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE); FileLock ignored = channel.lock()) {
                return operation.run();
            }
        }
    }

    private interface Operation<T> {
        T run() throws IOException;
    }
}
