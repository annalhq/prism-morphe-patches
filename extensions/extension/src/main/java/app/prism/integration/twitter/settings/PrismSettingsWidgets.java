package app.prism.integration.twitter.settings;

import android.content.Context;
import android.widget.EditText;
import android.widget.TextView;

/** The optional patch bridge binds these methods to Piko's public settings widgets. */
final class PrismSettingsWidgets {
    private PrismSettingsWidgets() {}

    static int backgroundColor(Context context) {
        throw unavailable();
    }

    static TextView titleText(Context context) {
        throw unavailable();
    }

    static TextView summaryText(Context context) {
        throw unavailable();
    }

    static EditText textInput(Context context, CharSequence hint, int inputType) {
        throw unavailable();
    }

    static TextView sheetButton(Context context, CharSequence label) {
        throw unavailable();
    }

    static TextView dialogButton(Context context, CharSequence label) {
        throw unavailable();
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("The Piko Settings bridge is missing.");
    }
}
