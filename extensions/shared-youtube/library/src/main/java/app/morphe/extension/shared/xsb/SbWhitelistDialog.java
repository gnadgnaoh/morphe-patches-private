package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

/**
 * Bottom sheet to whitelist the channel of the current video, opened by a long press on the create segment button.
 */
final class SbWhitelistDialog {
    private SbWhitelistDialog() {
    }

    private static int foreground(Context context) {
        return SbUi.dark(context) ? Color.WHITE : Color.BLACK;
    }

    static void show(Context context, String channelId, String channelName) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        boolean dark = SbUi.dark(context);
        LinearLayout main = new LinearLayout(context);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(SbUi.dp(context, 16), 0, SbUi.dp(context, 16), SbUi.dp(context, 16));
        main.setBackground(SbUi.rounded(context, dark ? 0xFF0F0F0F : Color.WHITE, 12));
        LinearLayout handleRow = new LinearLayout(context);
        handleRow.setGravity(Gravity.CENTER_HORIZONTAL);
        View handle = new View(context);
        handle.setBackground(SbUi.rounded(context, dark ? 0xFF3A3A3A : 0xFFD0D0D0, 4));
        handleRow.addView(handle, new LinearLayout.LayoutParams(SbUi.dp(context, 40), SbUi.dp(context, 4)));
        LinearLayout.LayoutParams handleParams = SbUi.matchWrap();
        handleParams.topMargin = SbUi.dp(context, 8);
        main.addView(handleRow, handleParams);
        TextView title = label(context, s("xsb_whitelist_title"), 18f, 1f, SbUi.dp(context, 8), SbUi.dp(context, 16));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        main.addView(title);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        main.addView(content);
        build(context, channelId, channelName, content);
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        View outside = new View(context);
        outside.setOnClickListener(v -> dialog.cancel());
        wrapper.addView(outside, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SbUi.dp(context, 40)));
        LinearLayout.LayoutParams mainParams = SbUi.matchWrap();
        mainParams.setMargins(SbUi.dp(context, 8), 0, SbUi.dp(context, 8), SbUi.dp(context, 8));
        wrapper.addView(main, mainParams);
        dialog.setContentView(wrapper);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setWindowAnimations(0);
        }
        dialog.show();
        wrapper.setTranslationY(context.getResources().getDisplayMetrics().heightPixels);
        wrapper.animate().translationY(0f).setDuration(300).start();
    }

    private static void build(Context context, String channelId, String channelName, LinearLayout container) {
        container.removeAllViews();
        Runnable rebuild = () -> build(context, channelId, channelName, container);
        if (channelId != null && !channelId.isEmpty()) {
            container.addView(label(context, s("xsb_whitelist_current"), 13f, 0.7f, 0, SbUi.dp(context, 4)));
            boolean listed = SbWhitelist.contains(channelId);
            LinearLayout row = row(context, channelName == null || channelName.isEmpty() ? channelId : channelName,
                    s(listed ? "xsb_whitelist_remove" : "xsb_whitelist_add"), !listed, () -> {
                        boolean ok;
                        String done;
                        if (SbWhitelist.contains(channelId)) {
                            ok = SbWhitelist.remove(channelId);
                            done = "xsb_whitelist_removed";
                        } else {
                            ok = SbWhitelist.add(channelId, channelName);
                            done = "xsb_whitelist_added";
                        }
                        SbUi.toast(context, s(ok ? done : "xsb_whitelist_save_failed"), false);
                        rebuild.run();
                    });
            ((LinearLayout.LayoutParams) row.getLayoutParams()).bottomMargin = SbUi.dp(context, 12);
            container.addView(row);
            View line = new View(context);
            line.setBackgroundColor(SbUi.dark(context) ? 0x26FFFFFF : 0x26000000);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SbUi.dp(context, 1));
            lineParams.bottomMargin = SbUi.dp(context, 12);
            container.addView(line, lineParams);
        }
        container.addView(label(context, s("xsb_whitelist_header"), 13f, 0.7f, 0, SbUi.dp(context, 8)));
        Map<String, String> channels = SbWhitelist.channels();
        if (channels.isEmpty()) {
            TextView empty = label(context, s("xsb_whitelist_empty"), 14f, 0.5f, SbUi.dp(context, 8), SbUi.dp(context, 8));
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            container.addView(empty);
            return;
        }
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        for (Map.Entry<String, String> entry : channels.entrySet()) {
            String id = entry.getKey();
            list.addView(row(context, entry.getValue().isEmpty() ? id : entry.getValue(), s("xsb_whitelist_remove"), false, () -> {
                SbUi.toast(context, s(SbWhitelist.remove(id) ? "xsb_whitelist_removed" : "xsb_whitelist_save_failed"), false);
                rebuild.run();
            }));
        }
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(list);
        container.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min((int) (context.getResources().getDisplayMetrics().heightPixels * 0.4f), channels.size() * SbUi.dp(context, 44))));
    }

    private static LinearLayout row(Context context, String name, String buttonText, boolean primary, Runnable onClick) {
        int fg = foreground(context);
        boolean dark = SbUi.dark(context);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = SbUi.matchWrap();
        params.bottomMargin = SbUi.dp(context, 8);
        row.setLayoutParams(params);
        TextView text = new TextView(context);
        text.setText(name);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        text.setTextColor(fg);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setSingleLine(true);
        row.addView(text, SbUi.weighted());
        Button button = new Button(context, null, 0);
        button.setText(buttonText);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setGravity(Gravity.CENTER);
        button.setPadding(SbUi.dp(context, 8), 0, SbUi.dp(context, 8), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(SbUi.dp(context, 20));
        background.setColor(primary ? (dark ? Color.WHITE : Color.BLACK) : (dark ? 0xFF272727 : 0xFFE5E5E5));
        button.setBackground(background);
        button.setTextColor(primary ? (dark ? Color.BLACK : Color.WHITE) : fg);
        button.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, SbUi.dp(context, 36));
        buttonParams.leftMargin = SbUi.dp(context, 8);
        row.addView(button, buttonParams);
        return row;
    }

    private static TextView label(Context context, String value, float size, float alpha, int top, int bottom) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(foreground(context));
        view.setAlpha(alpha);
        LinearLayout.LayoutParams params = SbUi.matchWrap();
        params.topMargin = top;
        params.bottomMargin = bottom;
        view.setLayoutParams(params);
        return view;
    }
}
