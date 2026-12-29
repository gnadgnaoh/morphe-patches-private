package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbUi.dp;
import static app.morphe.extension.shared.xsb.SbUi.matchWrap;
import static app.morphe.extension.shared.xsb.SbUi.rounded;
import static app.morphe.extension.shared.xsb.SbUi.weighted;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LineHeightSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Material 3 look of the SponsorBlock settings screen, the same as in the Xessex module.
 * The colors follow the wallpaper on Android 12 and higher.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")
final class SbMaterial {
    private SbMaterial() {
    }

    private static final int CHECKED = android.R.attr.state_checked;

    static int ground, card, popup, hero, onHero, accent, onAccent, chip, onChip, text, muted, outline, trackOff, ripple;

    static void loadPalette(Context context) {
        boolean night = SbUi.dark(context);
        ripple = night ? 0x22FFFFFF : 0x1A000000;
        if (Build.VERSION.SDK_INT >= 34) {
            ground = color(context, night ? android.R.color.system_surface_container_dark : android.R.color.system_surface_container_light);
            card = color(context, night ? android.R.color.system_surface_bright_dark : android.R.color.system_surface_bright_light);
            popup = color(context, night ? android.R.color.system_surface_container_high_dark : android.R.color.system_surface_container_high_light);
            hero = color(context, night ? android.R.color.system_primary_container_dark : android.R.color.system_primary_container_light);
            onHero = color(context, night ? android.R.color.system_on_primary_container_dark : android.R.color.system_on_primary_container_light);
            accent = color(context, night ? android.R.color.system_primary_dark : android.R.color.system_primary_light);
            onAccent = color(context, night ? android.R.color.system_on_primary_dark : android.R.color.system_on_primary_light);
            chip = color(context, night ? android.R.color.system_secondary_container_dark : android.R.color.system_secondary_container_light);
            onChip = color(context, night ? android.R.color.system_on_secondary_container_dark : android.R.color.system_on_secondary_container_light);
            text = color(context, night ? android.R.color.system_on_surface_dark : android.R.color.system_on_surface_light);
            muted = color(context, night ? android.R.color.system_on_surface_variant_dark : android.R.color.system_on_surface_variant_light);
            outline = color(context, night ? android.R.color.system_outline_dark : android.R.color.system_outline_light);
            trackOff = color(context, night ? android.R.color.system_surface_container_highest_dark : android.R.color.system_surface_container_highest_light);
        } else if (Build.VERSION.SDK_INT >= 31) {
            int tone10 = color(context, android.R.color.system_neutral1_900);
            int tone20 = color(context, android.R.color.system_neutral1_800);
            int tone30 = color(context, android.R.color.system_neutral1_700);
            int tone90 = color(context, android.R.color.system_neutral1_100);
            int tone95 = color(context, android.R.color.system_neutral1_50);
            ground = night ? blend(tone10, tone20, 0.2f) : tone95;
            card = night ? blend(tone20, tone30, 0.4f) : color(context, android.R.color.system_neutral1_10);
            popup = night ? blend(tone10, tone20, 0.7f) : blend(tone95, tone90, 0.6f);
            hero = color(context, night ? android.R.color.system_accent1_700 : android.R.color.system_accent1_100);
            onHero = color(context, night ? android.R.color.system_accent1_100 : android.R.color.system_accent1_700);
            accent = color(context, night ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
            onAccent = color(context, night ? android.R.color.system_accent1_800 : android.R.color.system_accent1_0);
            chip = color(context, night ? android.R.color.system_accent2_700 : android.R.color.system_accent2_100);
            onChip = color(context, night ? android.R.color.system_accent2_100 : android.R.color.system_accent2_700);
            text = night ? tone90 : tone10;
            muted = color(context, night ? android.R.color.system_neutral2_200 : android.R.color.system_neutral2_700);
            outline = color(context, night ? android.R.color.system_neutral2_400 : android.R.color.system_neutral2_500);
            trackOff = night ? blend(tone20, tone30, 0.2f) : tone90;
        } else {
            ground = night ? 0xFF1E1F25 : 0xFFEEEDF4;
            card = night ? 0xFF38393F : 0xFFFAF8FF;
            popup = night ? 0xFF282A2F : 0xFFE8E7EF;
            hero = night ? 0xFF2F4578 : 0xFFD9E2FF;
            onHero = night ? 0xFFD9E2FF : 0xFF2F4578;
            accent = night ? 0xFFB0C6FF : 0xFF475D92;
            onAccent = night ? 0xFF152E60 : 0xFFFFFFFF;
            chip = night ? 0xFF404659 : 0xFFDCE2F9;
            onChip = night ? 0xFFDCE2F9 : 0xFF404659;
            text = night ? 0xFFE2E2E9 : 0xFF1A1B20;
            muted = night ? 0xFFC5C6D0 : 0xFF44464F;
            outline = night ? 0xFF8F9099 : 0xFF757780;
            trackOff = night ? 0xFF33343A : 0xFFE2E2E9;
        }
    }

    private static int color(Context context, int id) {
        return context.getColor(id);
    }

    private static int blend(int from, int to, float part) {
        return Color.rgb(
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * part),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * part),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * part));
    }

    static int alpha(int color, float alpha) {
        return (color & 0x00FFFFFF) | (Math.round(Color.alpha(color) * alpha) << 24);
    }

    /**
     * Gives every line the same height, the first and the last one included.
     */
    private static final class LineHeight implements LineHeightSpan {
        private final int height;

        LineHeight(int height) {
            this.height = height;
        }

        @Override
        public void chooseHeight(CharSequence value, int start, int end, int spanStart, int lineHeight, Paint.FontMetricsInt metrics) {
            int extra = height - (metrics.descent - metrics.ascent);
            metrics.ascent -= extra / 2;
            metrics.descent += extra - extra / 2;
            metrics.top = metrics.ascent;
            metrics.bottom = metrics.descent;
        }
    }

    static TextView label(Context context, CharSequence value, float sizeSp, float lineSp, int color, boolean medium) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(medium ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
        view.setIncludeFontPadding(false);
        SpannableString lines = new SpannableString(value);
        int height = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, lineSp, context.getResources().getDisplayMetrics()));
        lines.setSpan(new LineHeight(height), 0, lines.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        view.setText(lines);
        return view;
    }

    static TextView sectionTitle(Context context, CharSequence value) {
        TextView view = label(context, value, 14f, 20f, accent, true);
        view.setLetterSpacing(0.007f);
        view.setPadding(dp(context, 16), 0, dp(context, 16), 0);
        return view;
    }

    static TextView chip(Context context, CharSequence value) {
        TextView view = label(context, value, 11f, 20f, onChip, true);
        view.setLetterSpacing(0.045f);
        view.setPadding(dp(context, 8), 0, dp(context, 8), 0);
        view.setBackground(rounded(context, chip, 10));
        return view;
    }

    static Drawable pressable(Context context, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), null, rounded(context, Color.WHITE, radiusDp));
    }

    private static GradientDrawable corners(Context context, int color, float topDp, float bottomDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        float top = dp(context, topDp);
        float bottom = dp(context, bottomDp);
        drawable.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
        return drawable;
    }

    /**
     * A list whose rows are separate cards, with large corners only at the top and the bottom of the list.
     */
    static LinearLayout rows(Context context) {
        return SbUi.column(context, 2);
    }

    static void shape(LinearLayout list) {
        Context context = list.getContext();
        int last = list.getChildCount() - 1;
        for (int i = 0; i <= last; i++) {
            float top = i == 0 ? 20 : 4;
            float bottom = i == last ? 20 : 4;
            list.getChildAt(i).setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                    corners(context, card, top, bottom), corners(context, Color.WHITE, top, bottom)));
        }
    }

    /**
     * A row that centers its content if it is low and aligns it to the top if the text is long.
     */
    static final class Row extends LinearLayout {
        Row(Context context) {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMinimumHeight(dp(getContext(), 72));
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            boolean high = getMeasuredHeight() > dp(getContext(), 76);
            if (high) {
                setMinimumHeight(dp(getContext(), 88));
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
            int gravity = high ? Gravity.TOP : Gravity.CENTER_VERTICAL;
            for (int i = 0; i < getChildCount(); i++) {
                ((LayoutParams) getChildAt(i).getLayoutParams()).gravity = gravity;
            }
        }
    }

    private abstract static class Shape extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int size;

        Shape(int size) {
            this.size = size;
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        void line(Canvas canvas, float... points) {
            canvas.drawLines(points, paint);
        }
    }

    /**
     * Thumb of the switch. It is half as wide as the track, as the switch gets wider otherwise,
     * and draws the circle 3 dp further inside.
     */
    private static Drawable thumb(Context context, int color, float sizeDp, boolean on) {
        boolean rtl = context.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float shift = dp(context, 3) * (on == rtl ? 1f : -1f);
        Shape shape = new Shape(dp(context, 26)) {
            @Override
            public int getIntrinsicHeight() {
                return dp(context, 32);
            }

            @Override
            public void draw(Canvas canvas) {
                canvas.drawCircle(getBounds().exactCenterX() + shift, getBounds().exactCenterY(), dp(context, sizeDp) / 2f, paint);
            }
        };
        shape.paint.setColor(color);
        return shape;
    }

    static Switch toggle(Context context) {
        Switch view = new Switch(context);
        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(new int[]{CHECKED}, thumb(context, onAccent, 24, true));
        thumb.addState(new int[]{}, thumb(context, outline, 16, false));
        GradientDrawable on = rounded(context, accent, 16);
        GradientDrawable off = rounded(context, trackOff, 16);
        off.setStroke(dp(context, 2), outline);
        on.setSize(dp(context, 52), dp(context, 32));
        off.setSize(dp(context, 52), dp(context, 32));
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{CHECKED}, on);
        track.addState(new int[]{}, off);
        view.setShowText(false);
        view.setThumbTintList(null);
        view.setTrackTintList(null);
        view.setThumbDrawable(thumb);
        view.setTrackDrawable(track);
        view.setSwitchMinWidth(dp(context, 52));
        view.setSwitchPadding(0);
        view.setPadding(0, 0, 0, 0);
        view.setMinimumHeight(0);
        view.setMinHeight(0);
        view.setBackground(null);
        return view;
    }

    private static View iconButton(Context context, Drawable icon, CharSequence description, View.OnClickListener onClick) {
        android.widget.ImageView view = new android.widget.ImageView(context);
        view.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        view.setImageDrawable(icon);
        view.setContentDescription(description);
        view.setBackground(pressable(context, 24));
        view.setOnClickListener(onClick);
        return view;
    }

    static View backButton(Context context, View.OnClickListener onClick) {
        Shape icon = new Shape(dp(context, 24)) {
            @Override
            public void draw(Canvas canvas) {
                canvas.save();
                canvas.translate(getBounds().left, getBounds().top);
                canvas.scale(size / 24f, size / 24f);
                if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) canvas.scale(-1f, 1f, 12f, 12f);
                line(canvas, 5f, 12f, 20f, 12f, 12f, 4.7f, 4.7f, 12f, 4.7f, 12f, 12f, 19.3f);
                canvas.restore();
            }
        };
        icon.paint.setColor(text);
        icon.paint.setStrokeWidth(1.6f);
        icon.setLayoutDirection(context.getResources().getConfiguration().getLayoutDirection());
        return iconButton(context, icon, context.getString(android.R.string.cancel), onClick);
    }

    static View infoButton(Context context, CharSequence description, View.OnClickListener onClick) {
        Shape icon = new Shape(dp(context, 24)) {
            @Override
            public void draw(Canvas canvas) {
                canvas.save();
                canvas.translate(getBounds().left, getBounds().top);
                canvas.scale(size / 24f, size / 24f);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawCircle(12f, 12f, 9f, paint);
                line(canvas, 12f, 11f, 12f, 17f);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12f, 8f, 1f, paint);
                canvas.restore();
            }
        };
        icon.paint.setColor(muted);
        icon.paint.setStrokeWidth(1.6f);
        return iconButton(context, icon, description, onClick);
    }

    /**
     * Outlined text field.
     */
    static EditText outlined(EditText input) {
        Context context = input.getContext();
        GradientDrawable focused = rounded(context, Color.TRANSPARENT, 4);
        focused.setStroke(dp(context, 2), accent);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, focused);
        background.addState(new int[]{}, rounded(context, Color.TRANSPARENT, 4, outline));
        input.setBackground(background);
        input.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
        input.setTextColor(text);
        input.setMinimumHeight(dp(context, 56));
        return input;
    }

    static LinearLayout padded(Context context, View content) {
        LinearLayout container = SbUi.column(context, 12);
        container.setPadding(dp(context, 24), 0, dp(context, 24), 0);
        container.addView(content, matchWrap());
        return container;
    }

    static Popup popup(Context context) {
        return new Popup(context);
    }

    /**
     * An alert dialog with the look of Material 3.
     */
    static final class Popup extends AlertDialog.Builder {
        private final Context context;
        private AlertDialog dialog;

        private Popup(Context context) {
            super(context, SbUi.dark(context)
                    ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                    : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
            this.context = context;
        }

        @Override
        public Popup setTitle(CharSequence title) {
            TextView view = label(context, title, 24f, 32f, text, false);
            view.setPadding(dp(context, 24), dp(context, 24), dp(context, 24), dp(context, 16));
            setCustomTitle(view);
            return this;
        }

        @Override
        public Popup setMessage(CharSequence message) {
            ScrollView scroll = new ScrollView(context);
            scroll.addView(padded(context, label(context, message, 14f, 20f, muted, false)));
            setView(scroll);
            return this;
        }

        @Override
        public Popup setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener listener) {
            choices(items, checked, true, listener);
            return this;
        }

        @Override
        public Popup setItems(CharSequence[] items, DialogInterface.OnClickListener listener) {
            choices(items, -1, false, listener);
            return this;
        }

        private void choices(CharSequence[] items, int checked, boolean radio, DialogInterface.OnClickListener listener) {
            LinearLayout list = SbUi.column(context, 0);
            for (int i = 0; i < items.length; i++) {
                int index = i;
                LinearLayout row = SbUi.row(context, 16);
                row.setMinimumHeight(dp(context, 48));
                row.setPadding(dp(context, 24), dp(context, 4), dp(context, 24), dp(context, 4));
                row.setBackground(pressable(context, 0));
                if (radio) {
                    boolean selected = i == checked;
                    View mark = new View(context);
                    Shape shape = new Shape(dp(context, 24)) {
                        @Override
                        public void draw(Canvas canvas) {
                            float x = getBounds().exactCenterX();
                            float y = getBounds().exactCenterY();
                            paint.setStyle(Paint.Style.STROKE);
                            canvas.drawCircle(x, y, dp(context, 9), paint);
                            paint.setStyle(Paint.Style.FILL);
                            if (selected) canvas.drawCircle(x, y, dp(context, 5), paint);
                        }
                    };
                    shape.paint.setStrokeWidth(dp(context, 2));
                    shape.paint.setColor(selected ? accent : muted);
                    mark.setBackground(shape);
                    row.addView(mark, new LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)));
                }
                row.addView(label(context, items[i], 16f, 24f, text, false), weighted());
                row.setSelected(i == checked);
                row.setOnClickListener(v -> {
                    listener.onClick(dialog, index);
                    if (!radio) dialog.dismiss();
                });
                list.addView(row, matchWrap());
            }
            ScrollView scroll = new ScrollView(context);
            scroll.addView(list);
            setView(scroll);
        }

        @Override
        public AlertDialog create() {
            dialog = super.create();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new InsetDrawable(rounded(context, popup, 28), dp(context, 24), dp(context, 16), dp(context, 24), dp(context, 16)));
            }
            return dialog;
        }

        @Override
        public AlertDialog show() {
            AlertDialog shown = super.show();
            ViewGroup bar = null;
            for (int which : new int[]{DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE}) {
                Button button = shown.getButton(which);
                if (button == null) continue;
                button.setAllCaps(false);
                button.setTextColor(accent);
                button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                button.setBackground(pressable(context, 20));
                if (button.getParent() instanceof ViewGroup) bar = (ViewGroup) button.getParent();
            }
            if (bar instanceof LinearLayout) {
                // The platform puts the neutral button at the other side with a spacer.
                for (int i = 0; i < bar.getChildCount(); i++) {
                    if (!(bar.getChildAt(i) instanceof Button)) bar.getChildAt(i).setVisibility(View.GONE);
                }
                ((LinearLayout) bar).setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                bar.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
            }
            return shown;
        }
    }
}
