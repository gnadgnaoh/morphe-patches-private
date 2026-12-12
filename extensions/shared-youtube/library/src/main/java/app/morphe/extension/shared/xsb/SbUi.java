package app.morphe.extension.shared.xsb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import app.morphe.extension.shared.Utils;

/**
 * View helpers and the palette of the settings screen.
 */
final class SbUi {
    private SbUi() {
    }

    static int ground, surface, raised, line, outline, text, soft, muted, accent, onAccent, trackOff, thumbOn, thumbOff, ripple;

    static boolean dark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * A dialog builder with a theme that matches the palette, as the theme of the host screen
     * can draw dark list items on a dark dialog.
     */
    static AlertDialog.Builder alert(Context context) {
        return new AlertDialog.Builder(context, dark(context)
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    static void loadPalette(Context context) {
        boolean night = dark(context);
        ground = pick(night, "#0E1014", "#F6F7FB");
        surface = pick(night, "#181B22", "#FFFFFF");
        raised = pick(night, "#252A35", "#E9ECF5");
        line = pick(night, "#22262F", "#E3E6EE");
        outline = pick(night, "#343A48", "#C5CAD8");
        text = pick(night, "#F2F4F8", "#14161C");
        soft = pick(night, "#D5DAE6", "#3A4050");
        muted = pick(night, "#A7AEBD", "#5B6272");
        accent = pick(night, "#A9B4FF", "#4F5BD5");
        onAccent = pick(night, "#0E1014", "#FFFFFF");
        trackOff = pick(night, "#2B303C", "#C9CEDA");
        thumbOn = pick(night, "#F2F4F8", "#FFFFFF");
        thumbOff = pick(night, "#A7AEBD", "#FFFFFF");
        ripple = night ? 0x22FFFFFF : 0x22000000;
    }

    private static int pick(boolean night, String dark, String light) {
        return Color.parseColor(night ? dark : light);
    }

    static int dp(Context context, float value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    static Activity activity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) return (Activity) current;
            current = ((ContextWrapper) current).getBaseContext();
        }
        return null;
    }

    static void toast(Context context, String message, boolean longer) {
        Toast.makeText(context, message, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    static void toast(String message) {
        Context context = Utils.getContext();
        if (context != null) toast(context, message, false);
    }

    static void errorDialog(Context context, String message) {
        SbUi.alert(context).setMessage(message).setCancelable(false).setPositiveButton(android.R.string.ok, null).show();
    }

    static void tint(Switch view) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        view.setTrackTintList(new ColorStateList(states, new int[]{accent, trackOff}));
        view.setThumbTintList(new ColorStateList(states, new int[]{thumbOn, thumbOff}));
    }

    static GradientDrawable rounded(Context context, int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    static GradientDrawable rounded(Context context, int color, float radiusDp, int strokeColor) {
        GradientDrawable drawable = rounded(context, color, radiusDp);
        drawable.setStroke(dp(context, 1), strokeColor);
        return drawable;
    }

    static Drawable pressable(Context context, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), rounded(context, Color.TRANSPARENT, radiusDp), rounded(context, Color.WHITE, radiusDp));
    }

    static Drawable pressable(Context context, float radiusDp, int base) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), rounded(context, base, radiusDp), rounded(context, Color.WHITE, radiusDp));
    }

    static Drawable pressable(Context context, float radiusDp, int base, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), rounded(context, base, radiusDp, stroke), rounded(context, Color.WHITE, radiusDp));
    }

    static TextView label(Context context, CharSequence value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        view.setIncludeFontPadding(false);
        return view;
    }

    static TextView sectionTitle(Context context, CharSequence value) {
        TextView view = label(context, value.toString().toUpperCase(Locale.getDefault()), 12.5f, accent, true);
        view.setLetterSpacing(0.06f);
        view.setPadding(dp(context, 4), 0, dp(context, 4), 0);
        return view;
    }

    static LinearLayout card(Context context) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(rounded(context, surface, 20));
        view.setClipToOutline(true);
        return view;
    }

    static View divider(Context context) {
        View view = new View(context);
        view.setBackground(new ColorDrawable(line));
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        return view;
    }

    static LinearLayout column(Context context, int gapDp) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        if (gapDp > 0) {
            view.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
            GradientDrawable gap = new GradientDrawable();
            gap.setSize(0, dp(context, gapDp));
            view.setDividerDrawable(gap);
        }
        return view;
    }

    static LinearLayout row(Context context, int gapDp) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        if (gapDp > 0) {
            view.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
            GradientDrawable gap = new GradientDrawable();
            gap.setSize(dp(context, gapDp), 0);
            view.setDividerDrawable(gap);
        }
        return view;
    }

    static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * An input field with the dialog padding around it.
     */
    static LinearLayout padded(Context context, View input) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(context, 20), dp(context, 8), dp(context, 20), 0);
        container.addView(input, matchWrap());
        return container;
    }
}
