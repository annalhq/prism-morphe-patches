package app.prism.integration.twitter;

import android.content.Context;
import app.prism.integration.twitter.api.PrismCaptureJob;
import kotlin.jvm.functions.Function0;

public final class PrismInlineAction implements Function0<Object> {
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
        PrismCaptureJob.enqueue(context, postId, screenName);
        return unit;
    }
}
