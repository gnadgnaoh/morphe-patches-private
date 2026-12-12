package app.morphe.extension.shared.xsb;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * The skip and highlight buttons over the player, and the undo toast.
 */
final class SbOverlay {
    private SbOverlay() {
    }

    interface ClickListener {
        void onClick(Segment segment);
    }

    static final class SbButton extends FrameLayout {
        final boolean atLeft;
        final LinearLayout container;
        final TextView label;
        Segment segment;

        SbButton(Context context, boolean atLeft) {
            super(context);
            this.atLeft = atLeft;
            container = new LinearLayout(context);
            label = new TextView(context);
            setMinimumHeight(SbUi.dp(context, 48));
            setVisibility(View.GONE);
            setFocusable(true);
            container.setOrientation(LinearLayout.HORIZONTAL);
            container.setGravity(Gravity.CENTER_VERTICAL);
            int padding = SbUi.dp(context, 5);
            container.setPadding(padding, padding, padding, padding);
            container.setClickable(true);
            label.setTextColor(0xCCFFFFFF);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, context.getResources().getConfiguration().smallestScreenWidthDp >= 600 ? 14f : 12f);
            label.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(SbUi.dp(context, 6), 0, SbUi.dp(context, 4), 0);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelParams.gravity = Gravity.CENTER_VERTICAL;
            container.addView(label, labelParams);
            ImageView icon = new ImageView(context);
            icon.setImageDrawable(skipNextIcon(context));
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setAlpha(0.8f);
            icon.setPadding(0, SbUi.dp(context, 3), 0, SbUi.dp(context, 3));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(SbUi.dp(context, 24), ViewGroup.LayoutParams.MATCH_PARENT);
            iconParams.gravity = Gravity.CENTER_VERTICAL;
            container.addView(icon, iconParams);
            addView(container, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, SbUi.dp(context, 32), Gravity.CENTER_VERTICAL));
        }

        void style(boolean square) {
            GradientDrawable background = new GradientDrawable();
            background.setColor(0x99000000);
            background.setCornerRadius(square ? 0f : SbUi.dp(getContext(), 16));
            container.setBackground(background);
            int padding = square ? 0 : SbUi.dp(getContext(), 12);
            setPadding(padding, 0, padding, 0);
        }

        private static ShapeDrawable skipNextIcon(Context context) {
            Path path = new Path();
            path.moveTo(6f, 18f);
            path.lineTo(14.5f, 12f);
            path.lineTo(6f, 6f);
            path.close();
            path.moveTo(16f, 6f);
            path.lineTo(16f, 18f);
            path.lineTo(18f, 18f);
            path.lineTo(18f, 6f);
            path.close();
            ShapeDrawable drawable = new ShapeDrawable(new PathShape(path, 24f, 24f));
            drawable.getPaint().setColor(Color.WHITE);
            int size = SbUi.dp(context, 24);
            drawable.setIntrinsicWidth(size);
            drawable.setIntrinsicHeight(size);
            return drawable;
        }
    }

    private static WeakReference<View> player;
    private static WeakReference<Activity> activity;
    private static WeakReference<SbButton> skipButton;
    private static WeakReference<SbButton> highlightButton;
    private static WeakReference<View> toast;
    static volatile boolean fullscreen;
    static WeakReference<SbPanel.PanelView> panelView;
    static ClickListener onClick;

    private static <T> T get(WeakReference<T> reference) {
        return reference == null ? null : reference.get();
    }

    static Context context() {
        Activity host = get(activity);
        if (host != null) return host;
        View view = get(player);
        return view == null ? null : view.getContext();
    }

    static void setPlayer(View view) {
        if (get(player) == view) return;
        player = new WeakReference<>(view);
        Activity host = SbUi.activity(view.getContext());
        if (host != null) activity = new WeakReference<>(host);
        view.addOnLayoutChangeListener((anchor, l, t, r, b, ol, ot, or, ob) -> {
            if (get(player) != anchor) return;
            FrameLayout content = content();
            if (content == null) return;
            SbButton[] buttons = {get(skipButton), get(highlightButton)};
            for (SbButton button : buttons) {
                if (button != null && button.getVisibility() == View.VISIBLE) place(button, content, anchor);
            }
            SbPanel.PanelView panel = get(panelView);
            if (panel != null && panel.getVisibility() == View.VISIBLE && !panel.dragging) placePanel(panel);
        });
    }

    static FrameLayout content() {
        Activity host = get(activity);
        return host == null ? null : host.findViewById(android.R.id.content);
    }

    private static SbButton button(FrameLayout content, boolean left) {
        SbButton existing = get(left ? highlightButton : skipButton);
        if (existing != null && existing.getParent() == content) return existing;
        SbButton view = new SbButton(content.getContext(), left);
        view.addOnLayoutChangeListener((button, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                View anchor = get(player);
                if (anchor != null && button.getVisibility() == View.VISIBLE) place(view, content, anchor);
            }
        });
        view.container.setOnClickListener(v -> {
            view.setVisibility(View.GONE);
            Segment segment = view.segment;
            if (segment != null && onClick != null) onClick.onClick(segment);
        });
        content.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        if (left) highlightButton = new WeakReference<>(view);
        else skipButton = new WeakReference<>(view);
        return view;
    }

    private static int bottomMargin(Context context) {
        return fullscreen ? SbUi.dp(context, 112) : SbUi.dp(context, 46);
    }

    private static void place(SbButton view, FrameLayout content, View anchor) {
        int[] anchorAt = new int[2];
        int[] contentAt = new int[2];
        anchor.getLocationInWindow(anchorAt);
        content.getLocationInWindow(contentAt);
        int x = anchorAt[0] - contentAt[0] + (view.atLeft ? 0 : anchor.getWidth() - view.getWidth());
        view.setX(x);
        view.setY(anchorAt[1] - contentAt[1] + anchor.getHeight() - view.getHeight() - bottomMargin(view.getContext()));
    }

    private static float[] panelBase(View panel) {
        FrameLayout content = content();
        View anchor = get(player);
        if (content == null || anchor == null || panel.getWidth() == 0 || anchor.getWidth() == 0) return null;
        int[] anchorAt = new int[2];
        int[] contentAt = new int[2];
        anchor.getLocationInWindow(anchorAt);
        content.getLocationInWindow(contentAt);
        Context context = panel.getContext();
        float left = anchorAt[0] - contentAt[0];
        float top = anchorAt[1] - contentAt[1];
        return new float[]{left, top, anchor.getWidth(), anchor.getHeight(),
                left + (SbPanel.square ? 0 : SbUi.dp(context, 12)),
                top + anchor.getHeight() - panel.getHeight() - bottomMargin(context)};
    }

    static float[] panelOffset(View panel, float x, float y) {
        float[] base = panelBase(panel);
        if (base == null) return null;
        return new float[]{(x - base[4]) / base[2], (y - base[5]) / base[3]};
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    static void placePanel(View panel) {
        float[] base = panelBase(panel);
        if (base == null) return;
        float[] offset = SbPanel.offset();
        panel.setX(clamp(base[4] + offset[0] * base[2], base[0], Math.max(base[0], base[0] + base[2] - panel.getWidth())));
        panel.setY(clamp(base[5] + offset[1] * base[3], base[1], Math.max(base[1], base[1] + base[3] - panel.getHeight())));
    }

    static boolean show(boolean left, Segment segment, String text, boolean square) {
        FrameLayout content = content();
        View anchor = get(player);
        if (content == null || anchor == null || !anchor.isShown()) return false;
        SbButton view = button(content, left);
        if (view.getVisibility() == View.VISIBLE && view.segment == segment) {
            if (!view.label.getText().toString().equals(text)) view.label.setText(text);
            return true;
        }
        view.segment = segment;
        view.setContentDescription(text);
        if (!view.label.getText().toString().equals(text)) view.label.setText(text);
        view.style(square);
        if (view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
        view.bringToFront();
        view.post(() -> place(view, content, anchor));
        return true;
    }

    static void placeAll() {
        FrameLayout content = content();
        View anchor = get(player);
        if (content == null || anchor == null) return;
        SbButton[] buttons = {get(skipButton), get(highlightButton)};
        for (SbButton button : buttons) {
            if (button != null && button.getVisibility() == View.VISIBLE && button.getParent() == content) {
                button.post(() -> place(button, content, anchor));
            }
        }
    }

    static void setText(boolean left, Segment segment, String text) {
        SbButton view = get(left ? highlightButton : skipButton);
        if (view == null) return;
        view.segment = segment;
        view.setContentDescription(text);
        if (!view.label.getText().toString().equals(text)) view.label.setText(text);
    }

    static void hide(boolean left) {
        SbButton view = get(left ? highlightButton : skipButton);
        if (view != null && view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
    }

    @SuppressWarnings("deprecation")
    private static int bottomInset(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null) return 0;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? insets.getInsets(WindowInsets.Type.systemBars()).bottom
                : insets.getSystemWindowInsetBottom();
    }

    static void showToast(String text, int seconds, Runnable onTap) {
        Activity host = get(activity);
        if (host == null) return;
        FrameLayout decor = (FrameLayout) host.getWindow().getDecorView();
        hideToast();
        boolean dark = SbUi.dark(host);
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(SbUi.dp(host, 16), SbUi.dp(host, 8), SbUi.dp(host, 16), SbUi.dp(host, 8));
        layout.setGravity(Gravity.CENTER);
        layout.setMinimumHeight(SbUi.dp(host, 48));
        layout.setBackground(SbUi.rounded(host, dark ? 0xFF0F0F0F : Color.WHITE, 20));
        TextView label = new TextView(host);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        label.setTextColor(dark ? Color.WHITE : Color.BLACK);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.gravity = Gravity.CENTER;
        layout.addView(label, labelParams);
        layout.setAlpha(0.8f);
        long fade = host.getResources().getInteger(android.R.integer.config_shortAnimTime);
        AlphaAnimation fadeOut = new AlphaAnimation(1f, 0f);
        fadeOut.setDuration(fade);
        fadeOut.setAnimationListener(new Animation.AnimationListener() {
            @Override
            public void onAnimationStart(Animation animation) {
            }

            @Override
            public void onAnimationRepeat(Animation animation) {
            }

            @Override
            public void onAnimationEnd(Animation animation) {
                layout.post(() -> remove(layout));
            }
        });
        layout.setOnClickListener(v -> {
            layout.setOnClickListener(null);
            onTap.run();
            layout.startAnimation(fadeOut);
        });
        android.util.DisplayMetrics metrics = host.getResources().getDisplayMetrics();
        int width = (int) (Math.min(metrics.widthPixels, metrics.heightPixels) * 0.6f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = SbUi.dp(host, 72) + bottomInset(decor);
        toast = new WeakReference<>(layout);
        decor.addView(layout, params);
        AlphaAnimation fadeIn = new AlphaAnimation(0f, 1f);
        fadeIn.setDuration(fade);
        layout.startAnimation(fadeIn);
        layout.postDelayed(() -> {
            if (layout.getParent() != null) layout.startAnimation(fadeOut);
        }, seconds * 1000L);
    }

    private static void remove(View view) {
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        if (get(toast) == view) toast = null;
    }

    static void hideToast() {
        View view = get(toast);
        if (view == null) return;
        view.clearAnimation();
        remove(view);
    }
}
