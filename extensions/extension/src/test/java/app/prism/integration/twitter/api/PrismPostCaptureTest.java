package app.prism.integration.twitter.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ProtocolException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

public class PrismPostCaptureTest {
    private static final String POST_ID = "9021789081295140011";
    private static final URI ORIGIN = URI.create("https://prism.example");
    private static final String CONNECTION_ID = "00000000-0000-4000-8000-000000000001";
    private static final PrismConnection CONNECTION = PrismConnection.verified(ORIGIN, CONNECTION_ID,
            "prismext." + CONNECTION_ID + "." + "A".repeat(43));

    @Test
    public void suppressesRepeatedTapsAcrossActionsUntilTheSaveCompletes() {
        var work = new ArrayDeque<Runnable>();
        var feedback = new ArrayList<PrismPostCapture.Outcome>();
        var loads = new AtomicInteger();
        PrismPostCapture capture = new PrismPostCapture(work::add, (connection, request) -> {
            assertSame(CONNECTION, connection);
            assertCommand(request, "Post by @example on X", "https://x.com/example/status/" + POST_ID);
            return result(PrismCaptureResult.Status.ACCEPTED, request);
        });
        capture.submit(POST_ID, "example", () -> {
            loads.incrementAndGet();
            return CONNECTION;
        }, feedback::add);
        assertEquals(List.of(), feedback);
        assertEquals(0, loads.get());

        capture.submit(POST_ID, null, () -> { throw new AssertionError("Repeated tap read the connection"); },
                feedback::add);
        assertEquals(1, work.size());
        assertEquals(List.of(PrismPostCapture.Outcome.IN_PROGRESS), feedback);
        work.remove().run();
        assertEquals(1, loads.get());
        assertEquals(List.of(PrismPostCapture.Outcome.IN_PROGRESS, PrismPostCapture.Outcome.SAVED), feedback);

        capture.submit(POST_ID, "example", () -> CONNECTION, feedback::add);
        assertEquals(1, work.size());
    }

    @Test
    public void sendsTheNativeFallbackUrlAndReportsAnExistingBookmark() {
        PrismPostCapture capture = new PrismPostCapture(Runnable::run, (connection, request) -> {
            assertCommand(request, "Post on X", "https://x.com/i/status/" + POST_ID);
            return result(PrismCaptureResult.Status.ALREADY_EXISTS, request);
        });
        assertOutcome(capture, () -> CONNECTION, PrismPostCapture.Outcome.ALREADY_SAVED);
    }

    @Test
    public void stopsBeforeSendingWithoutAPostOrReadableConnection() {
        PrismPostCapture capture = new PrismPostCapture(Runnable::run, (connection, request) -> {
            throw new AssertionError("Should not send a request");
        });
        assertOutcome(capture, () -> null, PrismPostCapture.Outcome.NOT_PAIRED);
        assertOutcome(capture, () -> { throw new IOException("test store error"); },
                PrismPostCapture.Outcome.CONNECTION_UNREADABLE);
        capture.submit("invalid", null, () -> { throw new AssertionError("Should not read the connection"); },
                outcome -> assertEquals(PrismPostCapture.Outcome.POST_UNAVAILABLE, outcome));
    }

    @Test
    public void distinguishesRejectionAuthenticationTransportAndServerErrors() {
        assertOutcome(new PrismPostCapture(Runnable::run, (connection, request) ->
                result(PrismCaptureResult.Status.REJECTED, request)), () -> CONNECTION,
                PrismPostCapture.Outcome.REJECTED);
        assertFailure(new PrismHttpException(401, null, "test error", null), PrismPostCapture.Outcome.AUTH_REQUIRED);
        assertFailure(new PrismHttpException(503, null, "test error", null), PrismPostCapture.Outcome.SERVER_ERROR);
        assertFailure(new PrismHttpException(403, null, "test error", null), PrismPostCapture.Outcome.REJECTED);
        assertFailure(new ProtocolException(), PrismPostCapture.Outcome.UNCONFIRMED);
        assertFailure(new InterruptedIOException(), PrismPostCapture.Outcome.TIMED_OUT);
        assertFailure(new IOException(), PrismPostCapture.Outcome.NETWORK_ERROR);
    }

    @Test
    public void allowsRetryAfterTheWorkerRejectsASave() {
        var reject = new AtomicBoolean(true);
        PrismPostCapture capture = new PrismPostCapture(task -> {
            if (reject.getAndSet(false)) throw new RejectedExecutionException();
            task.run();
        }, (connection, request) -> result(PrismCaptureResult.Status.ACCEPTED, request));
        assertOutcome(capture, () -> { fail("Should not load if the worker is busy"); return null; },
                PrismPostCapture.Outcome.BUSY);
        assertOutcome(capture, () -> CONNECTION, PrismPostCapture.Outcome.SAVED);
    }

    private static void assertFailure(IOException failure, PrismPostCapture.Outcome expected) {
        assertOutcome(new PrismPostCapture(Runnable::run, (connection, request) -> { throw failure; }),
                () -> CONNECTION, expected);
    }

    private static void assertOutcome(PrismPostCapture capture, PrismPostCapture.ConnectionLoader connection,
            PrismPostCapture.Outcome outcome) {
        var feedback = new ArrayList<PrismPostCapture.Outcome>();
        capture.submit(POST_ID, null, connection, feedback::add);
        assertEquals(List.of(outcome), feedback);
    }

    private static PrismCaptureResult result(PrismCaptureResult.Status status, PrismCaptureRequest request) {
        return new PrismCaptureResult(status, request.operationId(), request.bookmarkId(), null);
    }

    private static void assertCommand(PrismCaptureRequest request, String title, String url) {
        try {
            JSONObject command = new JSONObject(request.json()).getJSONObject("command");
            assertEquals(title, command.getString("title"));
            assertEquals(url, command.getString("url"));
            assertEquals(0, command.getJSONArray("tagIds").length());
        } catch (JSONException error) {
            throw new AssertionError(error);
        }
    }
}
