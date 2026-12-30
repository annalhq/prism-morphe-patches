package app.prism.integration.twitter;

import android.content.Context;
import android.widget.Toast;
import java.util.regex.Pattern;
import kotlin.jvm.functions.Function0;

public final class PrismInlineAction implements Function0<Object> {
    private static final Pattern POST_ID = Pattern.compile("[1-9][0-9]{0,18}");
    private static final Pattern SCREEN_NAME = Pattern.compile("[A-Za-z0-9_]{1,15}");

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
        String message = "Prism prototype: post link unavailable";
        if (postId != null && POST_ID.matcher(postId).matches()) {
            String handle = screenName != null && SCREEN_NAME.matcher(screenName).matches() ? screenName : "i";
            message = "https://x.com/" + handle + "/status/" + postId;
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
        return unit;
    }
}
