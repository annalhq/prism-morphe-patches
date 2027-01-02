package app.prism.integration.twitter;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.prism.integration.twitter.api.PrismCaptureJob;
import java.lang.ref.WeakReference;

/** Save confirmations and the retry notice in the foreground NewX window. Main thread only. */
public final class PrismSaveConfirmation {
    private static final int DISPLAY_MS = 1800;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable DISMISS = PrismSaveConfirmation::dismiss;
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static boolean tracking;
    private static TextView pill;
    private static View failed;

    private PrismSaveConfirmation() {}

    static Activity track(Context context) {
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;

        foreground = new WeakReference<>(activity);
        if (!tracking) {
            activity.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity activity, Bundle state) {}
                @Override public void onActivityStarted(Activity activity) {}
                @Override public void onActivityStopped(Activity activity) {}
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
                @Override public void onActivityDestroyed(Activity activity) {}

                @Override
                public void onActivityResumed(Activity activity) {
                    dismiss();
                    foreground = new WeakReference<>(activity);
                    dismissFailed();
                    PrismCaptureJob.showFailures(activity.getApplicationContext());
                }

                @Override
                public void onActivityPaused(Activity activity) {
                    if (foreground.get() == activity) {
                        foreground.clear();
                        dismiss();
                        dismissFailed();
                    }
                }
            });
            tracking = true;
        }
        return activity;
    }

    /** Offers to retry failed saves. Stays until the user retries, dismisses it, or leaves the screen. */
    public static void showFailed(int count, boolean connectionRejected) {
        Activity activity = foreground.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!(activity.getWindow().peekDecorView() instanceof FrameLayout decor)) return;
        dismissFailed();

        Context app = activity.getApplicationContext();
        int[] colors = colors(activity);
        var notice = new LinearLayout(activity);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setBackground(surface(activity, colors[0]));
        notice.setElevation(dp(activity, 4));
        notice.setPaddingRelative(dp(activity, 16), 0, dp(activity, 4), 0);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        var message = new TextView(activity);
        message.setText(connectionRejected ? text(activity, "prism_capture_auth_required")
                : count == 1 ? text(activity, "prism_capture_failed")
                : text(activity, "prism_capture_failed_many", count));
        message.setTextColor(colors[1]);
        message.setTextSize(14);
        notice.addView(message, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        notice.addView(action(activity, text(activity, "prism_capture_retry"), colors[1], () -> PrismCaptureJob.retryFailed(app)));
        var close = action(activity, "✕", colors[1], () -> PrismCaptureJob.discardFailed(app));
        close.setContentDescription(text(activity, "prism_capture_dismiss"));
        notice.addView(close);

        var position = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        int side = dp(activity, 12);
        // Clears NewX's bottom navigation bar.
        position.setMargins(side, 0, side, dp(activity, 72));
        var insets = decor.getRootWindowInsets();
        if (insets != null) {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            position.bottomMargin += safe.bottom;
            position.leftMargin += safe.left;
            position.rightMargin += safe.right;
        }
        decor.addView(notice, position);
        failed = notice;
    }

    public static void dismissFailed() {
        if (failed != null && failed.getParent() instanceof ViewGroup parent) parent.removeView(failed);
        failed = null;
    }

    private static TextView action(Activity activity, String label, int color, Runnable run) {
        var view = new TextView(activity);
        view.setText(label);
        view.setTextColor(color);
        view.setTextSize(14);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(dp(activity, 48));
        view.setMinHeight(dp(activity, 48));
        view.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        view.setOnClickListener(clicked -> {
            dismissFailed();
            run.run();
        });
        return view;
    }

    private static String text(Context context, String name, Object... values) {
        int id = context.getResources().getIdentifier(name, "string", context.getPackageName());
        return context.getString(id, values);
    }

    /** NewX's text color as the background, and its background color as the text. */
    private static int[] colors(Activity activity) {
        var colors = activity.obtainStyledAttributes(new int[] {android.R.attr.textColorPrimary,
                android.R.attr.colorBackground});
        int background = colors.getColor(0, Color.BLACK) | 0xFF000000;
        int foreground = colors.getColor(1, Color.WHITE) | 0xFF000000;
        colors.recycle();
        return new int[] {background, foreground};
    }

    private static GradientDrawable surface(Activity activity, int color) {
        var shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(activity, 32));
        return shape;
    }

    /** Corrects a pill that is still on screen. A late answer to an old save shows nothing. */
    public static void showAlreadySaved() {
        if (pill != null) show(true);
    }

    public static void show(boolean alreadySaved) {
        Activity activity = foreground.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!(activity.getWindow().peekDecorView() instanceof FrameLayout decor) || !decor.hasWindowFocus()) return;

        var resources = activity.getResources();
        String packageName = activity.getPackageName();
        String message = alreadySaved ? "prism_capture_already_saved" : "prism_capture_saved";
        int textId = resources.getIdentifier(message, "string", packageName);
        int iconId = resources.getIdentifier("prism_ic_saved", "drawable", packageName);
        if (textId == 0 || iconId == 0) return;

        if (pill == null || pill.getParent() != decor) {
            dismiss();
            pill = createPill(activity, iconId);
            var position = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            var insets = decor.getRootWindowInsets();
            position.topMargin = dp(activity, 8);
            position.leftMargin = dp(activity, 12);
            position.rightMargin = dp(activity, 12);
            if (insets != null) {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                position.topMargin += safe.top;
                position.leftMargin += safe.left;
                position.rightMargin += safe.right;
            }
            decor.addView(pill, position);
        }
        pill.setText(textId);
        MAIN.removeCallbacks(DISMISS);
        var accessibility = activity.getSystemService(AccessibilityManager.class);
        int duration = accessibility == null ? DISPLAY_MS : accessibility.getRecommendedTimeoutMillis(
                DISPLAY_MS, AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_ICONS);
        MAIN.postDelayed(DISMISS, duration);
    }

    public static void dismiss() {
        MAIN.removeCallbacks(DISMISS);
        if (pill != null && pill.getParent() instanceof ViewGroup parent) parent.removeView(pill);
        pill = null;
    }

    private static TextView createPill(Activity activity, int iconId) {
        var view = new TextView(activity);
        int[] colors = colors(activity);
        int foreground = colors[1];
        view.setBackground(surface(activity, colors[0]));
        view.setTextColor(foreground);
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPaddingRelative(dp(activity, 12), dp(activity, 7), dp(activity, 12), dp(activity, 7));
        view.setElevation(dp(activity, 4));
        view.setFocusable(false);
        view.setClickable(false);
        view.setLongClickable(false);
        view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        var icon = activity.getDrawable(iconId).mutate();
        int size = dp(activity, 16);
        icon.setBounds(0, 0, size, size);
        icon.setTint(foreground);
        view.setCompoundDrawablePadding(dp(activity, 6));
        view.setCompoundDrawablesRelative(icon, null, null, null);
        return view;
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

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
