package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The draggable panel to create a new segment, and the creation flow.
 */
final class SbPanel {
    private SbPanel() {
    }

    static final class PanelView extends FrameLayout {
        private final int slopSquare;
        private float downX, downY, startX, startY;
        boolean dragging;

        PanelView(Context context) {
            super(context);
            int slop = ViewConfiguration.get(context).getScaledTouchSlop();
            slopSquare = slop * slop;
            setVisibility(View.GONE);
            setFocusable(true);
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER);
            LinearLayout top = row(context);
            top.addView(button(context, "xsb_new_backward", () -> host.seekTo(Math.max(0L, host.time() - host.step()))));
            top.addView(button(context, "xsb_new_forward", () -> host.seekTo(host.time() + host.step())));
            top.addView(button(context, "xsb_new_adjust", () -> markLocation(getContext())));
            column.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View line = new View(context);
            line.setAlpha(0.2f);
            line.setBackgroundColor(0xFFFFFFFF);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SbUi.dp(context, 0.5f));
            lineParams.setMarginStart(SbUi.dp(context, 8));
            lineParams.setMarginEnd(SbUi.dp(context, 8));
            column.addView(line, lineParams);
            LinearLayout bottom = row(context);
            bottom.addView(button(context, "xsb_new_compare", SbPanel::preview));
            bottom.addView(button(context, "xsb_new_edit", () -> editByHand(getContext())));
            bottom.addView(button(context, "xsb_new_publish", () -> publish(getContext())));
            column.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(column, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private static LinearLayout row(Context context) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            return row;
        }

        private static ImageButton button(Context context, String icon, Runnable action) {
            ImageButton view = new ImageButton(context);
            int size = SbUi.dp(context, 52);
            int padding = SbUi.dp(context, 10);
            view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
            view.setPadding(padding, padding, padding, padding);
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int id = SbControlButton.id(context, "drawable", icon);
            if (id != 0) view.setImageDrawable(context.getDrawable(id));
            view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null));
            view.setOnClickListener(v -> {
                action.run();
                Drawable drawable = view.getDrawable();
                if (drawable instanceof Animatable) {
                    ((Animatable) drawable).stop();
                    ((Animatable) drawable).start();
                }
            });
            return view;
        }

        void style(boolean square) {
            GradientDrawable background = new GradientDrawable();
            background.setColor(0x99000000);
            background.setCornerRadius(square ? 0f : SbUi.dp(getContext(), 16));
            setBackground(background);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = getX();
                    startY = getY();
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (dx * dx + dy * dy > slopSquare) {
                            dragging = true;
                            ViewParent parent = getParent();
                            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                            return true;
                        }
                    }
                    return dragging;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
            }
            return false;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = getX();
                    startY = getY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    dragging = true;
                    setX(startX + event.getRawX() - downX);
                    setY(startY + event.getRawY() - downY);
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    saveOffset(this, getX(), getY());
                    performClick();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
            }
            return false;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    private static WeakReference<PanelView> view;
    static boolean visible;
    static boolean square;
    static SbCreateHost host;
    static Runnable onVisibilityChanged;
    static final SbDraft draft = new SbDraft();
    static Executor network;
    static final Handler main = new Handler(Looper.getMainLooper());

    private static PanelView created() {
        return view == null ? null : view.get();
    }

    private static PanelView panel(FrameLayout content) {
        PanelView existing = created();
        if (existing != null && existing.getParent() == content) return existing;
        PanelView panel = new PanelView(content.getContext());
        content.addView(panel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        panel.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (!panel.dragging && (r - l != oldR - oldL || b - t != oldB - oldT)) SbOverlay.placePanel(panel);
        });
        view = new WeakReference<>(panel);
        SbOverlay.panelView = new WeakReference<>(panel);
        return panel;
    }

    private static void saveOffset(PanelView panel, float x, float y) {
        float[] offset = SbOverlay.panelOffset(panel, x, y);
        if (offset == null) return;
        long packed = ((long) Float.floatToIntBits(offset[0]) << 32) | (Float.floatToIntBits(offset[1]) & 0xFFFFFFFFL);
        SbPrefs.get().edit().putLong(SbConfig.KEY_PANEL_POSITION, packed).apply();
        SbOverlay.placePanel(panel);
    }

    static float[] offset() {
        long saved = SbPrefs.get().getLong(SbConfig.KEY_PANEL_POSITION, 0L);
        return new float[]{Float.intBitsToFloat((int) (saved >> 32)), Float.intBitsToFloat((int) saved)};
    }

    static void toggle(boolean canShow, boolean squareLayout) {
        visible = !visible;
        sync(canShow, squareLayout);
        if (onVisibilityChanged != null) onVisibilityChanged.run();
    }

    static void hide() {
        if (!visible) return;
        visible = false;
        PanelView panel = created();
        if (panel != null) panel.setVisibility(View.GONE);
        if (onVisibilityChanged != null) onVisibilityChanged.run();
    }

    static void sync(boolean canShow, boolean squareLayout) {
        if (!visible || !canShow) {
            PanelView panel = created();
            if (panel != null && panel.getVisibility() != View.GONE) panel.setVisibility(View.GONE);
            return;
        }
        FrameLayout content = SbOverlay.content();
        if (content == null) return;
        PanelView panel = panel(content);
        panel.style(squareLayout);
        if (panel.getVisibility() != View.VISIBLE) {
            panel.setVisibility(View.VISIBLE);
            panel.bringToFront();
            panel.post(() -> SbOverlay.placePanel(panel));
        }
    }

    // Segment creation.

    private static String format(long time) {
        return SbDraft.formatTime(time, host.length());
    }

    static void markLocation(Context context) {
        draft.shownMillis = host.time();
        SbUi.alert(context)
                .setTitle(s("xsb_new_segment_title"))
                .setMessage(s("xsb_new_segment_mark_time_as_question", format(draft.shownMillis)))
                .setPositiveButton(s("xsb_new_segment_mark_end"), (d, w) -> {
                    long length = host.length();
                    draft.markEnd(length > 0 && draft.shownMillis >= length - 1000, length);
                })
                .setNeutralButton(s("xsb_new_segment_mark_start"), (d, w) -> draft.markStart())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void preview() {
        Context context = SbOverlay.context();
        if (context == null) return;
        switch (draft.previewStep()) {
            case NEED_MARKS:
                SbUi.toast(context, s("xsb_new_segment_mark_locations_first"), false);
                break;
            case START_AFTER_END:
                SbUi.toast(context, s("xsb_new_segment_start_is_before_end"), false);
                break;
            case PREVIEW:
                host.preview(draft.start, draft.end);
                host.seekTo(draft.start - 2000);
                break;
        }
    }

    static void editByHand(Context context) {
        SbUi.alert(context)
                .setTitle(s("xsb_new_segment_edit_by_hand_title"))
                .setMessage(s("xsb_new_segment_edit_by_hand_content"))
                .setPositiveButton(s("xsb_new_segment_mark_end"), (d, w) -> timeInput(context, false))
                .setNeutralButton(s("xsb_new_segment_mark_start"), (d, w) -> timeInput(context, true))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void timeInput(Context context, boolean isStart) {
        EditText input = new EditText(context);
        input.setHint("hh:mm:ss.sss");
        long current = isStart ? draft.start : draft.end;
        if (current >= 0) input.setText(format(current));
        AlertDialog dialog = SbUi.alert(context)
                .setTitle(s(isStart ? "xsb_new_segment_time_start" : "xsb_new_segment_time_end"))
                .setView(SbUi.padded(context, input))
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(s("xsb_new_segment_now"), null)
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            long time = SbDraft.parseTime(input.getText().toString());
            if (time < 0) {
                SbUi.toast(context, s("xsb_new_segment_edit_by_hand_parse_error"), true);
                return;
            }
            draft.setByHand(isStart, time);
            dialog.dismiss();
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            draft.setByHand(isStart, host.time());
            input.setText(format(isStart ? draft.start : draft.end));
            input.setSelection(input.getText().length());
        });
    }

    static CharSequence dotTitle(SbConfig.Category category) {
        SpannableString text = new SpannableString("⬤ " + s(category.title));
        text.setSpan(new ForegroundColorSpan(host.color(category.key) | 0xFF000000), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    static void publish(Context context) {
        if (host.userId().length() < SbConfig.USER_ID_MIN_LENGTH) {
            SbUi.errorDialog(context, s("xsb_submit_missing_user_id"));
            return;
        }
        switch (draft.publishStep()) {
            case NEED_MARKS:
                SbUi.toast(context, s("xsb_new_segment_mark_locations_first"), false);
                break;
            case START_AFTER_END:
                SbUi.toast(context, s("xsb_new_segment_start_is_before_end"), false);
                break;
            case NEED_PREVIEW:
                SbUi.toast(context, s("xsb_new_segment_preview_segment_first"), false);
                break;
            case OFFER_HIGHLIGHT:
                SbUi.alert(context)
                        .setTitle(s("xsb_new_segment_highlight_title"))
                        .setMessage(s("xsb_new_segment_highlight_content", format(draft.start)))
                        .setPositiveButton(s("xsb_new_segment_highlight_submit"), (d, w) -> {
                            draft.chooseHighlight();
                            submit(context);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                break;
            case CONFIRM:
                long seconds = (draft.end - draft.start) / 1000;
                SbUi.alert(context)
                        .setTitle(s("xsb_new_segment_confirm_title"))
                        .setMessage(s("xsb_new_segment_confirm_content", format(draft.start), format(draft.end), savedText(seconds)))
                        .setPositiveButton(s("xsb_new_segment_confirm_submit"), (d, w) -> {
                            hide();
                            chooseCategory(context);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                break;
        }
    }

    private static String savedText(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds / 60) % 60;
        if (hours > 0) return s("xsb_stats_hour", hours, minutes);
        if (minutes > 0) return s("xsb_stats_minute", minutes, seconds % 60);
        return s("xsb_stats_second", seconds % 60);
    }

    private static void chooseCategory(Context context) {
        List<SbConfig.Category> categories = SbConfig.CATEGORIES;
        draft.category = null;
        CharSequence[] titles = new CharSequence[categories.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = dotTitle(categories.get(i));
        AlertDialog dialog = SbUi.alert(context)
                .setTitle(s("xsb_new_segment_choose_category"))
                .setSingleChoiceItems(titles, -1, (d, which) -> {
                    SbConfig.Category category = categories.get(which);
                    boolean enable;
                    if (SbConfig.IGNORE.equals(host.behaviour(category.key))) {
                        SbUi.toast(context, s("xsb_new_segment_disabled_category"), true);
                        enable = false;
                    } else {
                        draft.category = category.key;
                        enable = true;
                    }
                    ((AlertDialog) d).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(enable);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    d.dismiss();
                    submit(context);
                })
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }

    private static void submit(Context context) {
        String videoId = host.videoId() == null ? "" : host.videoId();
        SbDraft.Submission submission = draft.submission(videoId, host.length());
        if (submission == null) {
            SbUi.errorDialog(context, s("xsb_submit_not_ready"));
            return;
        }
        String userId = host.userId();
        draft.clear();
        host.clearPreview();
        String url = SbDraft.submitUrl(host.apiUrl(), userId, submission, "Xessex-Morphe");
        network.execute(() -> {
            SbApi.Outcome outcome = SbApi.post(url);
            main.post(() -> finish(submission.videoId, outcome));
        });
    }

    private static void finish(String videoId, SbApi.Outcome outcome) {
        host.reload(videoId);
        Context context = SbOverlay.context();
        if (context == null) return;
        if (outcome.error != null) {
            if (outcome.error instanceof SocketTimeoutException) SbUi.toast(context, s("xsb_submit_failed_timeout"), true);
            else SbUi.toast(context, s("xsb_submit_failed_unknown_error", 0, outcome.error.getClass().getSimpleName()), true);
            return;
        }
        String message = outcome.message == null ? "" : outcome.message;
        switch (outcome.code) {
            case 200:
                SbUi.toast(context, s("xsb_submit_succeeded"), true);
                break;
            case 409:
                SbUi.errorDialog(context, s("xsb_submit_failed_duplicate"));
                break;
            case 403:
                SbUi.errorDialog(context, s("xsb_submit_failed_forbidden", message));
                break;
            case 429:
                SbUi.errorDialog(context, s("xsb_submit_failed_rate_limit"));
                break;
            case 400:
                SbUi.errorDialog(context, s("xsb_submit_failed_invalid", message));
                break;
            default:
                SbUi.errorDialog(context, s("xsb_submit_failed_unknown_error", outcome.code, message));
        }
    }
}
