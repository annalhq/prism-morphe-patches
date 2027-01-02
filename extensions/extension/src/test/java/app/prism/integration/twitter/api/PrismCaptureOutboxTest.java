package app.prism.integration.twitter.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import app.prism.integration.twitter.api.PrismPostCapture.Outcome;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PrismCaptureOutboxTest {
    private static final String POST = "20";
    private static final String ID = "00000000-0000-4000-8000-000000000001";
    private static final PrismConnection CONNECTION = connection("https://prism.example", ID);

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void reopensTheSamePayloadAndDeduplicatesTapsAfterRestart() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Jobs jobs = new Jobs();
        PrismCaptureRequest initial = PrismPostCapture.prepare(POST, "example");
        assertEquals(PrismCaptureOutbox.Queued.ACCEPTED,
                new PrismCaptureOutbox(directory).enqueue(POST, CONNECTION, initial, jobs));

        var reopened = new PrismCaptureOutbox(directory);
        var entry = reopened.load(0, initial.operationId());
        assertEquals(initial.json(), entry.request.json());
        assertEquals(initial.bookmarkId(), entry.request.bookmarkId());
        assertFalse(Files.readString(directory.resolve("0.json")).contains(CONNECTION.token()));
        assertEquals(PrismCaptureOutbox.Queued.ALREADY_PENDING,
                reopened.enqueue(POST, CONNECTION, PrismPostCapture.prepare(POST, null), jobs));
        assertEquals(1, jobs.active.size());

        jobs.active.clear();
        assertEquals(PrismCaptureOutbox.Queued.ALREADY_PENDING,
                reopened.enqueue(POST, CONNECTION, PrismPostCapture.prepare(POST, null), jobs));
        assertEquals(initial.operationId(), jobs.operationAt(0));
    }

    @Test
    public void persistsTheRetryLimitAndIgnoresAStaleJob() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Jobs jobs = new Jobs();
        PrismCaptureRequest initial = PrismPostCapture.prepare(POST, null);
        new PrismCaptureOutbox(directory).enqueue(POST, CONNECTION, initial, jobs);
        for (int attempt = 1; attempt <= 10; attempt++) {
            var reopened = new PrismCaptureOutbox(directory);
            var entry = reopened.load(0, initial.operationId());
            assertEquals(attempt - 1, entry.failures);
            assertEquals(initial.json(), entry.request.json());
            assertEquals(attempt == 10 ? PrismCaptureOutbox.Completion.FAILED : PrismCaptureOutbox.Completion.RETRY,
                    reopened.complete(entry, Outcome.SERVER_ERROR));
        }
        var reopened = new PrismCaptureOutbox(directory);
        assertNull(reopened.load(0, initial.operationId()));
        jobs.active.clear();
        PrismCaptureRequest next = PrismPostCapture.prepare(POST, null);
        reopened.enqueue(POST, CONNECTION, next, jobs);
        assertNull(reopened.load(0, initial.operationId()));
        assertEquals(next.operationId(), reopened.load(0, next.operationId()).request.operationId());
    }

    @Test
    public void keepsSavesBoundToTheirPrismConnectionAndClearsScheduledWork() throws Exception {
        var queue = new PrismCaptureOutbox(temporary.newFolder().toPath());
        Jobs jobs = new Jobs();
        PrismCaptureRequest first = PrismPostCapture.prepare(POST, null);
        queue.enqueue(POST, CONNECTION, first, jobs);
        var entry = queue.load(0, first.operationId());
        var otherOrigin = connection("https://other-prism.example", ID);
        var otherId = connection("https://prism.example", "00000000-0000-4000-8000-000000000002");
        assertTrue(entry.belongsTo(CONNECTION));
        assertFalse(entry.belongsTo(null));
        assertFalse(entry.belongsTo(otherOrigin));
        assertFalse(entry.belongsTo(otherId));

        PrismCaptureRequest replacement = PrismPostCapture.prepare(POST, "another");
        assertEquals(PrismCaptureOutbox.Queued.ACCEPTED, queue.enqueue(POST, otherOrigin, replacement, jobs));
        assertEquals(PrismCaptureOutbox.Completion.REMOVED, queue.complete(entry, Outcome.SAVED));
        assertEquals(replacement.operationId(), jobs.operationAt(0));
        queue.clear(jobs);
        assertTrue(jobs.active.isEmpty());
        assertNull(queue.load(0, replacement.operationId()));
    }

    @Test
    public void leavesAHostJobAloneAndDoesNotStoreAnUnscheduledSave() throws Exception {
        var queue = new PrismCaptureOutbox(temporary.newFolder().toPath());
        Jobs jobs = new Jobs();
        PrismCaptureRequest request = PrismPostCapture.prepare(POST, null);
        jobs.reject = true;
        assertEquals(PrismCaptureOutbox.Queued.UNAVAILABLE, queue.enqueue(POST, CONNECTION, request, jobs));
        assertNull(queue.load(0, request.operationId()));

        jobs.reject = false;
        jobs.hostSlot = 0;
        assertEquals(PrismCaptureOutbox.Queued.ACCEPTED, queue.enqueue(POST, CONNECTION, request, jobs));
        assertEquals(request.operationId(), jobs.operationAt(1));
        assertNull(jobs.operationAt(0));
        queue.clear(jobs);
        assertTrue(jobs.occupied(0));
    }

    @Test
    public void keepsRetryingWhilePrismIsUnreachable() throws Exception {
        var queue = new PrismCaptureOutbox(temporary.newFolder().toPath());
        PrismCaptureRequest request = PrismPostCapture.prepare(POST, null);
        queue.enqueue(POST, CONNECTION, request, new Jobs());
        for (int attempt = 0; attempt < 50; attempt++) {
            assertEquals(PrismCaptureOutbox.Completion.RETRY,
                    queue.complete(queue.load(0, request.operationId()), Outcome.NETWORK_ERROR));
        }
        assertEquals(0, queue.load(0, request.operationId()).failures);
    }

    @Test
    public void resumesASaveStoredJustBeforeTheProcessDied() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Jobs jobs = new Jobs();
        jobs.dieOnSchedule = true;
        PrismCaptureRequest request = PrismPostCapture.prepare(POST, null);
        assertThrows(IllegalStateException.class,
                () -> new PrismCaptureOutbox(directory).enqueue(POST, CONNECTION, request, jobs));

        Jobs restarted = new Jobs();
        var reopened = new PrismCaptureOutbox(directory);
        reopened.resume(restarted);
        reopened.resume(restarted);
        assertEquals(Map.of(0, request.operationId()), restarted.active);
        assertEquals(request.json(), reopened.load(0, request.operationId()).request.json());
    }

    @Test
    public void keepsAFailedSaveUntilItIsRetriedOrDiscarded() throws Exception {
        var queue = new PrismCaptureOutbox(temporary.newFolder().toPath());
        Jobs jobs = new Jobs();
        UUID tag = UUID.randomUUID();
        PrismCaptureRequest request = PrismPostCapture.prepareEdited(POST, "example", "My title", tag);
        queue.enqueue(POST, CONNECTION, request, jobs);
        assertEquals(PrismCaptureOutbox.Completion.FAILED,
                queue.complete(queue.load(0, request.operationId()), Outcome.REJECTED));
        jobs.active.clear();

        queue.resume(jobs);
        assertTrue(jobs.active.isEmpty());
        assertEquals(List.of(Outcome.REJECTED), queue.failures());

        var current = connection("https://other-prism.example", ID);
        assertEquals(List.of(POST), queue.retryFailed(current, jobs));
        assertTrue(queue.failures().isEmpty());
        var retried = queue.load(0, jobs.operationAt(0));
        assertTrue(retried.belongsTo(current));
        assertEquals(0, retried.failures);
        assertNotEquals(request.operationId(), retried.request.operationId());
        assertNotEquals(request.bookmarkId(), retried.request.bookmarkId());
        assertTrue(retried.request.json().contains("My title"));
        assertTrue(retried.request.json().contains(tag.toString()));

        queue.complete(retried, Outcome.REJECTED);
        queue.discardFailed();
        assertTrue(queue.failures().isEmpty());
    }

    private static PrismConnection connection(String origin, String id) {
        return PrismConnection.verified(URI.create(origin), id, "prismext." + id + "." + "A".repeat(43));
    }

    private static final class Jobs implements PrismCaptureOutbox.Jobs {
        final Map<Integer, UUID> active = new HashMap<>();
        boolean reject;
        boolean dieOnSchedule;
        int hostSlot = -1;

        @Override public UUID operationAt(int slot) { return active.get(slot); }
        @Override public boolean occupied(int slot) { return slot == hostSlot || active.containsKey(slot); }

        @Override
        public boolean schedule(int slot, UUID operation) {
            if (dieOnSchedule) throw new IllegalStateException("process died");
            return !reject && !occupied(slot) && active.putIfAbsent(slot, operation) == null;
        }

        @Override public void cancel(int slot, UUID operation) { active.remove(slot, operation); }
    }
}
