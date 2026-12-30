package app.prism.integration.twitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.prism.integration.twitter.api.PrismCaptureJob;
import app.prism.integration.twitter.api.PrismCaptureRequest;
import app.prism.integration.twitter.api.PrismConnectionClient;
import app.prism.integration.twitter.api.PrismConnectionClient.Tag;
import app.prism.integration.twitter.api.PrismConnectionStore;
import app.prism.integration.twitter.api.PrismHttpException;
import app.prism.integration.twitter.api.PrismTitlePreferences;
import app.prism.integration.twitter.api.PrismTitleTemplate;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class PrismSaveEditor {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor WORKER = new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS, new SynchronousQueue<>());

    private final Activity activity;
    private final Context app;
    private final String postId;
    private final String screenName;
    private final String displayName;
    private final AlertDialog dialog;
    private final EditText title;
    private final Button tagButton;
    private final TextView tagStatus;
    private Tag selectedTag;

    static void open(Context context, String postId, String screenName, String displayName) {
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        new PrismSaveEditor(context, activity, postId, screenName, displayName).show();
    }

    private PrismSaveEditor(Context context, Activity activity, String postId, String screenName, String displayName) {
        this.activity = activity;
        app = context.getApplicationContext();
        this.postId = postId;
        this.screenName = screenName;
        this.displayName = displayName;

        dialog = new AlertDialog.Builder(context)
                .setTitle(text(context, "prism_save_to_prism"))
                .setPositiveButton(text(context, "prism_editor_save"), null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        Context theme = dialog.getContext();
        int padding = Math.round(24 * theme.getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(theme);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, padding / 2, padding, 0);
        content.setFocusableInTouchMode(true);

        title = new EditText(theme);
        title.setHint(text(theme, "prism_editor_title"));
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        title.setSingleLine(true);
        title.setEnabled(false);
        content.addView(title, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

        tagButton = new Button(theme, null, android.R.attr.borderlessButtonStyle);
        tagButton.setAllCaps(false);
        tagButton.setText(text(theme, "prism_editor_add_tag"));
        tagButton.setOnClickListener(view -> loadTags());
        content.addView(tagButton, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);

        tagStatus = new TextView(theme);
        tagStatus.setVisibility(View.GONE);
        tagStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(tagStatus, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

        dialog.setView(content);
        content.requestFocus();
    }

    private void show() {
        var window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.BOTTOM);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();

        var save = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        save.setEnabled(false);
        save.setOnClickListener(view -> {
            String value = title.getText().toString().trim();
            if (!PrismCaptureRequest.validTitle(value)) return;
            PrismCaptureJob.enqueueEdited(app, postId, screenName, value, selectedTag);
            dialog.dismiss();
        });
        title.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                boolean valid = PrismCaptureRequest.validTitle(value.toString().trim());
                save.setEnabled(valid);
                title.setError(!valid && value.length() > 0 ? text(title.getContext(), "prism_capture_invalid_title") : null);
            }
        });
        try {
            WORKER.execute(() -> {
                String template = PrismTitlePreferences.load(app);
                MAIN.post(() -> prefill(template));
            });
        } catch (RejectedExecutionException busy) {
            prefill(PrismTitleTemplate.DEFAULT);
        }
    }

    private void prefill(String template) {
        if (!isOpen()) return;
        title.setText(PrismTitleTemplate.render(template, screenName, displayName));
        title.setSelection(title.length());
        title.setEnabled(true);
    }

    private void loadTags() {
        tagButton.setEnabled(false);
        tagButton.setText(text(tagButton.getContext(), "prism_editor_loading_tags"));
        tagStatus.setVisibility(View.GONE);
        try {
            WORKER.execute(() -> {
                try {
                    var connection = new PrismConnectionStore(app).load();
                    if (connection == null) {
                        MAIN.post(() -> showTagError("prism_editor_tags_not_paired"));
                    } else {
                        List<Tag> tags = new PrismConnectionClient().listTags(connection);
                        MAIN.post(() -> showTagPicker(tags));
                    }
                } catch (PrismHttpException error) {
                    MAIN.post(() -> showTagError(error.statusCode() == 401
                            ? "prism_capture_auth_required" : "prism_editor_tags_unavailable"));
                } catch (IOException error) {
                    MAIN.post(() -> showTagError("prism_editor_tags_unavailable"));
                }
            });
        } catch (RejectedExecutionException busy) {
            showTagError("prism_editor_tags_unavailable");
        }
    }

    private void showTagPicker(List<Tag> tags) {
        if (!isOpen()) return;
        refreshTagButton();
        if (tags.isEmpty() && selectedTag == null) {
            showTagError("prism_editor_no_tags");
            return;
        }

        CharSequence[] names = new CharSequence[tags.size() + 1];
        Context context = dialog.getContext();
        names[0] = text(context, "prism_editor_no_tag");
        for (int index = 0; index < tags.size(); index++) names[index + 1] = tags.get(index).name();
        new AlertDialog.Builder(context)
                .setTitle(text(context, "prism_editor_select_tag"))
                .setItems(names, (picker, index) -> {
                    selectedTag = index == 0 ? null : tags.get(index - 1);
                    refreshTagButton();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showTagError(String label) {
        if (!isOpen()) return;
        refreshTagButton();
        tagStatus.setText(text(tagStatus.getContext(), label));
        tagStatus.setVisibility(View.VISIBLE);
    }

    private void refreshTagButton() {
        Context context = tagButton.getContext();
        tagButton.setText(selectedTag == null ? text(context, "prism_editor_add_tag")
                : text(context, "prism_editor_selected_tag", selectedTag.name()));
        tagButton.setEnabled(true);
    }

    private boolean isOpen() {
        return dialog.isShowing() && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static Activity findActivity(Context context) {
        while (context instanceof ContextWrapper wrapper) {
            if (context instanceof Activity activity) return activity;
            Context base = wrapper.getBaseContext();
            if (base == context) break;
            context = base;
        }
        return null;
    }

    private static String text(Context context, String name, Object... values) {
        int id = context.getResources().getIdentifier(name, "string", context.getPackageName());
        return context.getString(id, values);
    }
}
