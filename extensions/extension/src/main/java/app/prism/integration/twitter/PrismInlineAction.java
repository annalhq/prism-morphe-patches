package app.prism.integration.twitter;

import android.content.Context;
import android.widget.Toast;
import kotlin.jvm.functions.Function0;

public final class PrismInlineAction implements Function0<Object> {
    private final Context context;
    private final Object post;
    private final Object unit;

    private PrismInlineAction(Context context, Object post, Object unit) {
        this.context = context.getApplicationContext();
        this.post = post;
        this.unit = unit;
    }

    public static Function0<Object> create(Context context, Object post, Object unit) {
        return new PrismInlineAction(context, post, unit);
    }

    @Override
    public Object invoke() {
        String message = post == null
                ? "Prism prototype: post context unavailable"
                : "Prism prototype: post context received";
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        return unit;
    }
}
