package app.prism.integration.twitter;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import app.prism.integration.twitter.api.PrismConnectionStore;
import app.prism.integration.twitter.api.PrismPostCapture;
import java.util.Locale;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import kotlin.jvm.functions.Function0;

public final class PrismInlineAction implements Function0<Object> {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PrismPostCapture CAPTURE = new PrismPostCapture(
            new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS, new SynchronousQueue<>()));

    private final Context context;
    private final String postId;
    private final String screenName;
    private final Object unit;

    private PrismInlineAction(Context context, String postId, String screenName, Object unit) {
        this.context = context.getApplicationContext();
        this.postId = postId;
        this.screenName = screenName;
        this.unit = unit;
    }

    public static Function0<Object> create(Context context, String postId, String screenName, Object unit) {
        return new PrismInlineAction(context, postId, screenName, unit);
    }

    @Override
    public Object invoke() {
        CAPTURE.submit(postId, screenName, () -> new PrismConnectionStore(context).load(), this::showFeedback);
        return unit;
    }

    private void showFeedback(PrismPostCapture.Outcome outcome) {
        MAIN.post(() -> {
            String name = "prism_capture_" + outcome.name().toLowerCase(Locale.ROOT);
            if (outcome == PrismPostCapture.Outcome.NOT_PAIRED
                    && context.getResources().getIdentifier("prism_settings_title", "string", context.getPackageName()) != 0) {
                name = "prism_capture_pair_in_settings";
            }
            int message = context.getResources().getIdentifier(name, "string", context.getPackageName());
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        });
    }
}
