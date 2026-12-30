package app.prism.integration.twitter.api;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ProtocolException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Shares in-flight saves across action instances, including when NewX rebuilds a post row. */
public final class PrismPostCapture {
    private static final Pattern POST_ID = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern SCREEN_NAME = Pattern.compile("[A-Za-z0-9_]{1,15}");

    public enum Outcome {
        SAVED, ALREADY_SAVED, POST_UNAVAILABLE, NOT_PAIRED, CONNECTION_UNREADABLE,
        AUTH_REQUIRED, IN_PROGRESS, BUSY, TIMED_OUT, NETWORK_ERROR, SERVER_ERROR, UNCONFIRMED, REJECTED
    }

    @FunctionalInterface
    public interface ConnectionLoader {
        PrismConnection load() throws IOException;
    }

    @FunctionalInterface
    interface Sender {
        PrismCaptureResult send(PrismConnection connection, PrismCaptureRequest capture) throws IOException;
    }

    private final Executor worker;
    private final Sender sender;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public PrismPostCapture(Executor worker) {
        this(worker, (connection, capture) -> new PrismCaptureClient(connection.origin().toString())
                .capture(connection.token(), capture));
    }

    PrismPostCapture(Executor worker, Sender sender) {
        this.worker = worker;
        this.sender = sender;
    }

    public void submit(String postId, String screenName, ConnectionLoader loadConnection, Consumer<Outcome> feedback) {
        if (postId == null || !POST_ID.matcher(postId).matches()) {
            feedback.accept(Outcome.POST_UNAVAILABLE);
            return;
        }
        if (!inFlight.add(postId)) {
            feedback.accept(Outcome.IN_PROGRESS);
            return;
        }

        try {
            worker.execute(() -> {
                Outcome result;
                try {
                    result = capture(postId, screenName, loadConnection);
                } finally {
                    inFlight.remove(postId);
                }
                feedback.accept(result);
            });
        } catch (RejectedExecutionException busy) {
            inFlight.remove(postId);
            feedback.accept(Outcome.BUSY);
        }
    }

    private Outcome capture(String postId, String screenName, ConnectionLoader loadConnection) {
        PrismConnection connection;
        try {
            connection = loadConnection.load();
        } catch (IOException unavailable) {
            return Outcome.CONNECTION_UNREADABLE;
        }
        if (connection == null) return Outcome.NOT_PAIRED;

        boolean hasAuthor = screenName != null && SCREEN_NAME.matcher(screenName).matches();
        String title = hasAuthor ? "Post by @" + screenName + " on X" : "Post on X";
        String permalink = "https://x.com/" + (hasAuthor ? screenName : "i") + "/status/" + postId;
        try {
            return switch (sender.send(connection, new PrismCaptureRequest(title, permalink)).status()) {
                case ACCEPTED -> Outcome.SAVED;
                case ALREADY_EXISTS -> Outcome.ALREADY_SAVED;
                case REJECTED -> Outcome.REJECTED;
            };
        } catch (PrismHttpException error) {
            if (error.statusCode() == 401) return Outcome.AUTH_REQUIRED;
            if (error.statusCode() == 429 || error.statusCode() >= 500) return Outcome.SERVER_ERROR;
            return Outcome.REJECTED;
        } catch (ProtocolException error) {
            return Outcome.UNCONFIRMED;
        } catch (InterruptedIOException error) {
            return Outcome.TIMED_OUT;
        } catch (IOException error) {
            return Outcome.NETWORK_ERROR;
        }
    }
}
