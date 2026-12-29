package app.morphe.extension.shared.xsb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Toast;


import app.morphe.extension.shared.Utils;

/**
 * View helpers.
 */
final class SbUi {
    private SbUi() {
    }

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
