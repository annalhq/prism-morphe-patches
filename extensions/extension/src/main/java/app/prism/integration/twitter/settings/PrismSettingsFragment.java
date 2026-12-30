package app.prism.integration.twitter.settings;

import android.app.Fragment;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import app.prism.integration.twitter.api.PrismCaptureJob;
import app.prism.integration.twitter.api.PrismConnection;
import app.prism.integration.twitter.api.PrismConnectionClient;
import app.prism.integration.twitter.api.PrismConnectionStore;
import app.prism.integration.twitter.api.PrismHttpException;
import java.io.IOException;
import java.net.ProtocolException;
import java.net.URI;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Hosted by Piko's settings activity through its custom-screen registration API. */
@SuppressWarnings("deprecation")
public final class PrismSettingsFragment extends Fragment {
    private static final Executor WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Screen screen;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        Screen current = new Screen(inflater.getContext());
        screen = current;
        current.connect.setOnClickListener(view -> connect(current));
        current.test.setOnClickListener(view -> test(current));
        current.disconnect.setOnClickListener(view -> disconnect(current));
        current.code.setOnEditorActionListener((field, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE || !current.connect.isEnabled()) return false;
            connect(current);
            return true;
        });
        run(current, "loading", "storage_unreadable", store -> Status.from(store.load(), null));
        return current.root;
    }

    @Override
    public void onDestroyView() {
        if (screen != null) screen.code.setText("");
        screen = null;
        super.onDestroyView();
    }

    private void connect(Screen current) {
        String code = current.code.getText().toString();
        run(current, "pairing", "storage_unreadable", store -> {
            PrismConnection existing = store.load();
            if (existing != null) return Status.from(existing, null);

            PrismConnection paired;
            try {
                paired = new PrismConnectionClient().pair(code);
            } catch (IllegalArgumentException invalid) {
                return Status.from(null, "code_invalid");
            } catch (PrismHttpException error) {
                return Status.from(null, error.statusCode() == 410 ? "code_expired" : "pairing_failed");
            } catch (ProtocolException error) {
                return Status.from(null, "pairing_failed");
            } catch (IOException error) {
                return Status.from(null, "pairing_network_failed");
            }

            try {
                store.save(paired);
            } catch (IOException error) {
                return Status.unreadable("pairing_save_failed");
            }
            return Status.from(paired, "pairing_complete");
        });
    }

    private void test(Screen current) {
        run(current, "checking", "storage_unreadable", store -> {
            PrismConnection saved = store.load();
            if (saved == null) return Status.from(null, null);
            try {
                new PrismConnectionClient().testConnection(saved);
                return Status.from(saved, "check_success");
            } catch (PrismHttpException error) {
                return Status.from(saved, error.statusCode() == 401 ? "connection_rejected" : "check_failed");
            } catch (ProtocolException error) {
                return Status.from(saved, "check_failed");
            } catch (IOException error) {
                return Status.from(saved, "check_network_failed");
            }
        });
    }

    private void disconnect(Screen current) {
        Context app = current.root.getContext().getApplicationContext();
        run(current, "disconnecting", "disconnect_failed", store -> {
            store.clear();
            PrismCaptureJob.clearPending(app);
            return Status.from(null, "disconnected");
        });
    }

    private void run(Screen current, String progress, String storageError, Operation operation) {
        if (current.busy) return;
        current.setBusy(progress);
        Context app = current.root.getContext().getApplicationContext();
        WORKER.execute(() -> {
            Status result;
            try {
                result = operation.run(new PrismConnectionStore(app));
            } catch (IOException error) {
                result = Status.unreadable(storageError);
            }
            Status completed = result;
            MAIN.post(() -> {
                if (screen == current) current.render(completed);
            });
        });
    }

    private interface Operation {
        Status run(PrismConnectionStore store) throws IOException;
    }

    private static final class Status {
        final URI origin;
        final boolean unreadable;
        final String message;

        private Status(URI origin, boolean unreadable, String message) {
            this.origin = origin;
            this.unreadable = unreadable;
            this.message = message;
        }

        static Status from(PrismConnection connection, String message) {
            return new Status(connection == null ? null : connection.origin(), false, message);
        }

        static Status unreadable(String message) {
            return new Status(null, true, message);
        }
    }

    private static final class Screen {
        final ScrollView root;
        final TextView title;
        final TextView details;
        final TextView preview;
        final TextView feedback;
        final EditText code;
        final TextView connect;
        final TextView test;
        final TextView disconnect;
        Status state;
        boolean busy;

        Screen(Context context) {
            root = new ScrollView(context);
            root.setFillViewport(true);
            root.setBackgroundColor(PrismSettingsWidgets.backgroundColor(context));

            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setFocusableInTouchMode(true);
            body.setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 16));
            root.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            title = PrismSettingsWidgets.titleText(context);
            title.setAccessibilityHeading(true);
            details = PrismSettingsWidgets.summaryText(context);
            preview = PrismSettingsWidgets.summaryText(context);
            feedback = PrismSettingsWidgets.summaryText(context);
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            code = PrismSettingsWidgets.textInput(context, text(context, "pairing_code"),
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            code.setSingleLine(true);
            code.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            code.setSaveEnabled(false);
            code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            connect = PrismSettingsWidgets.sheetButton(context, text(context, "connect"));
            test = PrismSettingsWidgets.sheetButton(context, text(context, "test"));
            disconnect = PrismSettingsWidgets.dialogButton(context, text(context, "disconnect"));
            connect.setMinHeight(dp(context, 48));
            test.setMinHeight(dp(context, 48));
            disconnect.setMinHeight(dp(context, 48));

            add(body, title, 0);
            add(body, details, 6);
            add(body, code, 16);
            add(body, preview, 8);
            add(body, connect, 12);
            add(body, test, 12);
            add(body, disconnect, 8);
            add(body, feedback, 12);
            body.requestFocus();
            code.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable value) { updatePreview(); }
            });
        }

        void setBusy(String message) {
            busy = true;
            updateControls();
            showFeedback(message);
        }

        void render(Status result) {
            state = result;
            busy = false;
            if (result.origin != null || result.unreadable) code.setText("");
            updateControls();
            showFeedback(result.message);
        }

        private void updateControls() {
            Context context = root.getContext();
            boolean paired = state != null && state.origin != null;
            boolean unreadable = state != null && state.unreadable;
            boolean unpaired = state != null && !paired && !unreadable;
            setVisible(title, state != null);
            setVisible(details, state != null && !unreadable);
            setVisible(code, unpaired);
            setVisible(connect, unpaired);
            setVisible(test, paired);
            setVisible(disconnect, paired || unreadable);
            if (state != null) {
                title.setText(text(context, paired ? "paired" : unreadable ? "unavailable" : "connect_title"));
                details.setText(paired ? state.origin.toString() : text(context, "pairing_help"));
            }
            disconnect.setText(text(context, unreadable ? "reset" : "disconnect"));
            code.setEnabled(!busy);
            test.setEnabled(!busy);
            disconnect.setEnabled(!busy);
            updatePreview();
        }

        private void updatePreview() {
            String value = code.getText().toString().trim();
            boolean entered = state != null && state.origin == null && !state.unreadable && !value.isEmpty();
            URI origin = null;
            if (entered) {
                try {
                    origin = PrismConnectionClient.pairingOrigin(value);
                } catch (IllegalArgumentException ignored) {
                    // Keep incomplete codes editable until they have a valid instance address.
                }
            }
            if (origin != null) preview.setText(text(root.getContext(), "instance_preview", origin));
            setVisible(preview, origin != null);
            connect.setEnabled(entered && !busy);
        }

        private void showFeedback(String message) {
            feedback.setText(message == null ? "" : text(root.getContext(), message));
            setVisible(feedback, message != null);
        }
    }

    private static void add(LinearLayout body, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(body.getContext(), top);
        body.addView(view, params);
    }

    private static void setVisible(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static String text(Context context, String name, Object... values) {
        int id = context.getResources().getIdentifier("prism_settings_" + name, "string", context.getPackageName());
        return context.getString(id, values);
    }
}
