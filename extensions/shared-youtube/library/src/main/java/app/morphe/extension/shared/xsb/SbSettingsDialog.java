package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;
import static app.morphe.extension.shared.xsb.SbUi.*;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.Logger;

/**
 * The SponsorBlock settings screen, shown full screen over the app's settings.
 */
final class SbSettingsDialog {
    private final Context context;
    private final Dialog dialog;
    private final SharedPreferences store = SbPrefs.get();
    private final boolean music = SbConfig.isMusic();
    private final LinearLayout body;
    private boolean statsLoading;
    private SbApi.UserStats statsResult;
    private boolean statsFailed;
    private String statsKey;

    static void show(Context context) {
        new SbSettingsDialog(context).dialog.show();
    }

    private SbSettingsDialog(Context context) {
        this.context = context;
        loadPalette(context);
        dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content = column(context, 18);
        content.setPadding(dp(context, 20), dp(context, 20), dp(context, 20), dp(context, 24));
        content.setFocusableInTouchMode(true);
        ScrollView scroll = new ScrollView(context);
        scroll.setFitsSystemWindows(true);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ground);
        scroll.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(ground);
            window.setNavigationBarColor(ground);
        }
        content.addView(header());
        body = column(context, 18);
        content.addView(body);
        render();
    }

    private LinearLayout header() {
        LinearLayout header = row(context, 8);
        TextView back = label(context, "‹", 30f, text, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(pressable(context, 22));
        back.setClickable(true);
        back.setOnClickListener(v -> dialog.dismiss());
        header.addView(back, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        header.addView(label(context, s("xsb_title"), 21f, text, true), weighted());
        TextView about = label(context, "ⓘ", 22f, text, false);
        about.setGravity(Gravity.CENTER);
        about.setContentDescription(s("xsb_about"));
        about.setBackground(pressable(context, 22));
        about.setClickable(true);
        about.setOnClickListener(v -> aboutDialog());
        header.addView(about, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        return header;
    }

    private interface Fill {
        void fill(LinearLayout list);
    }

    private void render() {
        try {
            body.removeAllViews();
            if (music) {
                renderMusic();
                return;
            }
            ensureUserId();
            LinearLayout enabledCard = card(context);
            enabledCard.addView(switchRow("xsb_enabled_title", "xsb_enabled_summary", SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED));
            body.addView(enabledCard);
            boolean enabled = store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
            boolean undoToast = store.getBoolean(SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST);

            body.addView(section("xsb_section_layout", list -> {
                list.addView(switchRow("xsb_voting_button_title", "xsb_voting_button_summary", SbConfig.KEY_VOTING_BUTTON, SbConfig.DEFAULT_VOTING_BUTTON));
                list.addView(divider(context));
                list.addView(switchRow("xsb_compact_title", "xsb_compact_summary", SbConfig.KEY_COMPACT, SbConfig.DEFAULT_COMPACT));
                list.addView(divider(context));
                list.addView(switchRow("xsb_auto_hide_title", "xsb_auto_hide_summary", SbConfig.KEY_AUTO_HIDE, SbConfig.DEFAULT_AUTO_HIDE));
                list.addView(divider(context));
                list.addView(secondsRow("xsb_button_seconds_title", "xsb_button_seconds_summary", SbConfig.KEY_BUTTON_SECONDS, SbConfig.DEFAULT_BUTTON_SECONDS));
                list.addView(divider(context));
                list.addView(switchRow("xsb_undo_toast_title", "xsb_undo_toast_summary", SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST));
                list.addView(divider(context));
                View toastSeconds = secondsRow("xsb_toast_seconds_title", "xsb_toast_seconds_summary", SbConfig.KEY_TOAST_SECONDS, SbConfig.DEFAULT_TOAST_SECONDS);
                available(toastSeconds, undoToast);
                list.addView(toastSeconds);
                list.addView(divider(context));
                list.addView(switchRow("xsb_length_without_segments_title", "xsb_length_without_segments_summary", SbConfig.KEY_LENGTH_WITHOUT_SEGMENTS, SbConfig.DEFAULT_LENGTH_WITHOUT_SEGMENTS));
                list.addView(divider(context));
                list.addView(switchRow("xsb_square_title", "xsb_square_summary", SbConfig.KEY_SQUARE, SbConfig.DEFAULT_SQUARE));
            }));

            body.addView(section("xsb_section_segments", list -> {
                for (int i = 0; i < SbConfig.CATEGORIES.size(); i++) {
                    if (i > 0) list.addView(divider(context));
                    list.addView(categoryRow(SbConfig.CATEGORIES.get(i)));
                }
            }));

            body.addView(section("xsb_section_create", list -> {
                list.addView(switchRow("xsb_create_segment_title", "xsb_create_segment_summary", SbConfig.KEY_CREATE_SEGMENT, SbConfig.DEFAULT_CREATE_SEGMENT));
                list.addView(divider(context));
                list.addView(stepRow());
                list.addView(divider(context));
                list.addView(actionRow(s("xsb_guidelines_title"), s("xsb_guidelines_summary"), this::openGuidelines));
            }));

            body.addView(section("xsb_section_general", list -> {
                list.addView(switchRow("xsb_offline_segments_title", "xsb_offline_segments_summary", SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS));
                list.addView(divider(context));
                list.addView(switchRow("xsb_error_toast_title", "xsb_error_toast_summary", SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST));
                list.addView(divider(context));
                list.addView(switchRow("xsb_track_title", "xsb_track_summary", SbConfig.KEY_TRACK_SKIPS, SbConfig.DEFAULT_TRACK_SKIPS));
                list.addView(divider(context));
                list.addView(minSecondsRow());
                list.addView(divider(context));
                list.addView(userIdRow());
                list.addView(divider(context));
                list.addView(apiUrlRow());
                list.addView(divider(context));
                list.addView(whitelistRow());
                list.addView(divider(context));
                list.addView(switchRow("xsb_whitelist_toast_title", "xsb_whitelist_toast_summary", SbConfig.KEY_WHITELIST_TOAST, SbConfig.DEFAULT_WHITELIST_TOAST));
                list.addView(divider(context));
                list.addView(importExportRow());
            }));

            body.addView(section("xsb_stats_title", this::statsInto));
            for (int i = 1; i < body.getChildCount(); i++) available(body.getChildAt(i), enabled);
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock settings render failure", ex);
        }
    }

    private void renderMusic() {
        LinearLayout enabledCard = card(context);
        enabledCard.addView(switchRow("xsb_enabled_title", "xsb_enabled_summary", SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED));
        body.addView(enabledCard);
        boolean enabled = store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        LinearLayout toastCard = card(context);
        toastCard.addView(switchRow("xsb_music_toast_title", "xsb_undo_toast_summary", SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST));
        body.addView(toastCard);
        body.addView(section("xsb_section_segments", list -> {
            for (int i = 0; i < SbConfig.MUSIC_CATEGORIES.size(); i++) {
                if (i > 0) list.addView(divider(context));
                list.addView(categoryRow(SbConfig.MUSIC_CATEGORIES.get(i)));
            }
        }));
        body.addView(section("xsb_section_general", list -> {
            list.addView(switchRow("xsb_offline_segments_title", "xsb_offline_segments_summary", SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS));
            list.addView(divider(context));
            list.addView(switchRow("xsb_error_toast_title", "xsb_error_toast_summary", SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST));
            list.addView(divider(context));
            list.addView(apiUrlRow());
        }));
        for (int i = 1; i < body.getChildCount(); i++) available(body.getChildAt(i), enabled);
    }

    private String behaviourOf(SbConfig.Category category) {
        String stored = store.getString(category.prefKey(), null);
        return music ? SbConfig.effectiveMusicBehaviour(category, stored) : SbConfig.effectiveBehaviour(category, stored);
    }

    private int defaultColor(SbConfig.Category category) {
        return music ? SbConfig.musicColor(category) : category.color;
    }

    private static void available(View view, boolean on) {
        if (on) return;
        view.setAlpha(0.45f);
        disable(view);
    }

    private static void disable(View view) {
        view.setEnabled(false);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) disable(group.getChildAt(i));
        }
    }

    private LinearLayout section(String title, Fill fill) {
        LinearLayout section = column(context, 10);
        section.addView(sectionTitle(context, s(title)));
        LinearLayout list = card(context);
        fill.fill(list);
        section.addView(list);
        return section;
    }

    private LinearLayout baseRow() {
        LinearLayout row = row(context, 14);
        row.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        row.setMinimumHeight(dp(context, 56));
        row.setBackground(pressable(context, 0));
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    private LinearLayout texts(CharSequence title, CharSequence value, CharSequence summary) {
        LinearLayout column = column(context, 4);
        column.addView(label(context, title, 15f, text, true));
        if (value != null) column.addView(label(context, value, 13f, accent, true));
        if (summary != null) {
            TextView view = label(context, summary, 12.5f, muted, false);
            view.setLineSpacing(dp(context, 3), 1f);
            column.addView(view);
        }
        return column;
    }

    private LinearLayout switchRow(String title, String summary, String key, boolean defaultValue) {
        LinearLayout row = baseRow();
        Switch toggle = new Switch(context);
        toggle.setChecked(store.getBoolean(key, defaultValue));
        toggle.setContentDescription(s(title));
        tint(toggle);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            store.edit().putBoolean(key, checked).apply();
            if (key.equals(SbConfig.KEY_ENABLED) || key.equals(SbConfig.KEY_UNDO_TOAST)) body.post(this::render);
            if (key.equals(SbConfig.KEY_CREATE_SEGMENT) && checked) {
                if (!store.getBoolean(SbConfig.KEY_SEEN_GUIDELINES, false)) showGuidelinesPopup();
                if (ensureUserId()) body.post(this::render);
            }
            if (key.equals(SbConfig.KEY_VOTING_BUTTON) && checked && ensureUserId()) body.post(this::render);
        });
        row.addView(texts(s(title), null, s(summary)), weighted());
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        return row;
    }

    private LinearLayout secondsRow(String title, String summary, String key, int defaultValue) {
        LinearLayout row = baseRow();
        int current = store.getInt(key, defaultValue);
        row.addView(texts(s(title), s("xsb_seconds", current), s(summary)), weighted());
        row.setOnClickListener(v -> {
            String[] names = new String[10];
            for (int i = 0; i < 10; i++) names[i] = s("xsb_seconds", i + 1);
            SbUi.alert(context)
                    .setTitle(s(title))
                    .setSingleChoiceItems(names, current - 1, (d, which) -> {
                        store.edit().putInt(key, which + 1).apply();
                        d.dismiss();
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
        });
        return row;
    }

    private EditText input(String value, int type) {
        EditText input = new EditText(context);
        input.setText(value);
        input.setInputType(type);
        input.setSelection(input.getText().length());
        return input;
    }

    private LinearLayout apiUrlRow() {
        LinearLayout row = baseRow();
        String current = store.getString(SbConfig.KEY_API_URL, SbConfig.DEFAULT_API_URL);
        row.addView(texts(s("xsb_api_url_title"), current, s("xsb_api_url_summary")), weighted());
        row.setOnClickListener(v -> {
            EditText input = input(current, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            SbUi.alert(context)
                    .setTitle(s("xsb_api_url_title"))
                    .setView(padded(context, input))
                    .setPositiveButton(s("xsb_ok"), (d, w) -> {
                        String address = input.getText().toString();
                        if (!validServerAddress(address)) {
                            toast(context, s("xsb_api_url_invalid"), true);
                        } else if (!address.equals(current)) {
                            store.edit().putString(SbConfig.KEY_API_URL, address).apply();
                            toast(context, s("xsb_api_url_changed"), true);
                            render();
                        }
                    })
                    .setNeutralButton(s("xsb_reset"), (d, w) -> {
                        store.edit().remove(SbConfig.KEY_API_URL).apply();
                        toast(context, s("xsb_api_url_reset"), true);
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
        });
        return row;
    }

    private static boolean validServerAddress(String address) {
        if (!Patterns.WEB_URL.matcher(address).matches()) return false;
        int lastDot = address.lastIndexOf('.');
        return lastDot > 0 && !address.substring(lastDot).contains("/");
    }

    private LinearLayout minSecondsRow() {
        LinearLayout row = baseRow();
        String current = store.getString(SbConfig.KEY_MIN_SECONDS, SbConfig.DEFAULT_MIN_SECONDS);
        row.addView(texts(s("xsb_min_seconds_title"), current, s("xsb_min_seconds_summary")), weighted());
        row.setOnClickListener(v -> {
            EditText input = input(current, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            SbUi.alert(context)
                    .setTitle(s("xsb_min_seconds_title"))
                    .setView(padded(context, input))
                    .setPositiveButton(s("xsb_ok"), (d, w) -> {
                        float seconds;
                        try {
                            seconds = Float.parseFloat(input.getText().toString().trim());
                        } catch (NumberFormatException ex) {
                            seconds = -1f;
                        }
                        if (seconds < 0f || Float.isNaN(seconds) || Float.isInfinite(seconds)) {
                            toast(context, s("xsb_min_seconds_invalid"), false);
                        } else {
                            store.edit().putString(SbConfig.KEY_MIN_SECONDS, String.valueOf(seconds)).apply();
                            render();
                        }
                    })
                    .setNeutralButton(s("xsb_reset"), (d, w) -> {
                        store.edit().remove(SbConfig.KEY_MIN_SECONDS).apply();
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
        });
        return row;
    }

    private LinearLayout categoryRow(SbConfig.Category category) {
        LinearLayout row = baseRow();
        String current = behaviourOf(category);
        List<String> options = music ? SbConfig.MUSIC_BEHAVIOURS : SbConfig.behavioursFor(category);
        int color = store.getInt(category.colorKey(), defaultColor(category));
        LinearLayout texts = texts(s(category.title), s(SbConfig.behaviourTitle(current)), s(category.description));
        if (current.equals(SbConfig.IGNORE)) ((TextView) texts.getChildAt(1)).setTextColor(muted);
        row.addView(texts, weighted());
        FrameLayout dotButton = new FrameLayout(context);
        dotButton.setContentDescription(s("xsb_color_dot_label"));
        dotButton.setBackground(pressable(context, 22));
        dotButton.setClickable(true);
        View separator = new View(context);
        separator.setBackgroundColor((text & 0x00FFFFFF) | 0x33000000);
        dotButton.addView(separator, new FrameLayout.LayoutParams(dp(context, 1), dp(context, 32), Gravity.START | Gravity.CENTER_VERTICAL));
        View dot = new View(context);
        dot.setBackground(rounded(context, color, 10));
        dotButton.addView(dot, new FrameLayout.LayoutParams(dp(context, 20), dp(context, 20), Gravity.CENTER));
        dotButton.setOnClickListener(v -> colorDialog(category));
        row.addView(dotButton, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        row.setOnClickListener(v -> {
            String[] names = new String[options.size()];
            for (int i = 0; i < names.length; i++) names[i] = s(SbConfig.behaviourTitle(options.get(i)));
            SbUi.alert(context)
                    .setTitle(s(category.title))
                    .setSingleChoiceItems(names, options.indexOf(current), (d, which) -> {
                        store.edit().putString(category.prefKey(), options.get(which)).apply();
                        d.dismiss();
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
        });
        return row;
    }

    private void colorDialog(SbConfig.Category category) {
        SbColorPickerView picker = new SbColorPickerView(context);
        View dot = new View(context);
        EditText input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTypeface(Typeface.MONOSPACE);
        boolean[] updating = {false};
        picker.listener = color -> {
            dot.setBackground(rounded(context, color, 10));
            String value = SbConfig.colorString(color);
            if (!input.getText().toString().equals(value)) {
                updating[0] = true;
                input.setText(value);
                input.setSelection(value.length());
                updating[0] = false;
            }
        };
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable edit) {
                if (updating[0]) return;
                String value = edit.toString();
                String clean = SbConfig.cleanColor(value);
                if (!clean.equals(value)) {
                    edit.replace(0, value.length(), clean);
                    return;
                }
                Integer color = SbConfig.parseColor(clean);
                if (color != null && color != picker.color()) picker.select(color);
            }
        });
        picker.select(store.getInt(category.colorKey(), defaultColor(category)));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(picker, matchWrap());
        LinearLayout inputRow = new LinearLayout(context);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(context, 20), dp(context, 20));
        dotParams.setMargins(dp(context, 16), 0, dp(context, 10), 0);
        inputRow.addView(dot, dotParams);
        inputRow.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        inputRow.addView(new View(context), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        content.addView(inputRow);
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content);
        AlertDialog colorDialog = SbUi.alert(context)
                .setTitle(s(category.title))
                .setView(scroll)
                .setPositiveButton(s("xsb_ok"), null)
                .setNegativeButton(s("xsb_cancel"), null)
                .setNeutralButton(s("xsb_reset_color"), null)
                .show();
        colorDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> picker.select(defaultColor(category)));
        colorDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Integer color = SbConfig.parseColor(input.getText().toString());
            if (color == null) {
                toast(context, s("xsb_color_invalid"), false);
                return;
            }
            store.edit().putInt(category.colorKey(), color).apply();
            colorDialog.dismiss();
            render();
        });
    }

    private LinearLayout actionRow(CharSequence title, CharSequence summary, Runnable onClick) {
        LinearLayout row = baseRow();
        row.addView(texts(title, null, summary), weighted());
        if (onClick == null) {
            row.setClickable(false);
            row.setBackground(null);
        } else {
            row.setOnClickListener(v -> onClick.run());
        }
        return row;
    }

    private LinearLayout userIdRow() {
        return actionRow(s("xsb_user_id_title"), s("xsb_user_id_summary"), () -> {
            EditText input = input(SbPrefs.userId(store), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setTypeface(Typeface.MONOSPACE);
            AlertDialog idDialog = SbUi.alert(context)
                    .setTitle(s("xsb_user_id_title"))
                    .setView(padded(context, input))
                    .setPositiveButton(s("xsb_ok"), null)
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
            idDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText().toString().trim();
                if (value.length() < SbConfig.USER_ID_MIN_LENGTH) {
                    toast(context, s("xsb_user_id_invalid"), false);
                    return;
                }
                if (!saveUserId(value)) return;
                idDialog.dismiss();
                render();
            });
        });
    }

    private void open(String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ex) {
            Logger.printException(() -> "Cannot open " + url, ex);
        }
    }

    private void openGuidelines() {
        open(SbConfig.GUIDELINES_URL);
    }

    private void showGuidelinesPopup() {
        SbUi.alert(context)
                .setTitle(s("xsb_guidelines_popup_title"))
                .setMessage(s("xsb_guidelines_popup_content"))
                .setCancelable(false)
                .setPositiveButton(s("xsb_guidelines_popup_open"), (d, w) -> openGuidelines())
                .setNegativeButton(s("xsb_guidelines_popup_already_read"), null)
                .setOnDismissListener(d -> store.edit().putBoolean(SbConfig.KEY_SEEN_GUIDELINES, true).apply())
                .show();
    }

    private LinearLayout stepRow() {
        LinearLayout row = baseRow();
        int current = store.getInt(SbConfig.KEY_CREATE_STEP, SbConfig.DEFAULT_CREATE_STEP);
        row.addView(texts(s("xsb_create_new_segment_step_title"), String.valueOf(current), s("xsb_create_new_segment_step_summary")), weighted());
        row.setOnClickListener(v -> {
            EditText input = input(String.valueOf(current), InputType.TYPE_CLASS_NUMBER);
            AlertDialog stepDialog = SbUi.alert(context)
                    .setTitle(s("xsb_create_new_segment_step_title"))
                    .setView(padded(context, input))
                    .setPositiveButton(s("xsb_ok"), null)
                    .setNeutralButton(s("xsb_reset"), (d, w) -> {
                        store.edit().remove(SbConfig.KEY_CREATE_STEP).apply();
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
            stepDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
                int value;
                try {
                    value = Integer.parseInt(input.getText().toString().trim());
                } catch (NumberFormatException ex) {
                    value = 0;
                }
                if (value <= 0) {
                    toast(context, s("xsb_create_new_segment_step_invalid"), false);
                    return;
                }
                store.edit().putInt(SbConfig.KEY_CREATE_STEP, value).apply();
                stepDialog.dismiss();
                render();
            });
        });
        return row;
    }

    private boolean ensureUserId() {
        if (!SbPrefs.userId(store).isEmpty()) return false;
        if (!store.getBoolean(SbConfig.KEY_CREATE_SEGMENT, SbConfig.DEFAULT_CREATE_SEGMENT)
                && !store.getBoolean(SbConfig.KEY_VOTING_BUTTON, SbConfig.DEFAULT_VOTING_BUTTON)) return false;
        return saveUserId(SbConfig.newUserId());
    }

    private boolean saveUserId(String value) {
        boolean saved = store.edit().putString(SbConfig.KEY_USER_ID, value).commit() && value.equals(SbPrefs.userId(store));
        if (!saved) toast(context, s("xsb_user_id_save_failed"), true);
        return saved;
    }

    private LinearLayout importExportRow() {
        boolean hasUserId = !SbPrefs.userId(store).isEmpty();
        return actionRow(s("xsb_ie_title"), s(hasUserId ? "xsb_ie_summary_warning" : "xsb_ie_summary"), () -> {
            String exported;
            try {
                exported = SbSettingsJson.export(store);
            } catch (Exception ex) {
                Logger.printException(() -> "SponsorBlock export failure", ex);
                return;
            }
            EditText input = new EditText(context);
            input.setText(exported);
            input.setTypeface(Typeface.MONOSPACE);
            input.setTextSize(12f);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setMaxLines(12);
            LinearLayout container = padded(context, label(context, s("xsb_ie_note"), 12.5f, muted, false));
            container.addView(input, matchWrap());
            AlertDialog ieDialog = SbUi.alert(context)
                    .setTitle(s("xsb_ie_title"))
                    .setView(container)
                    .setPositiveButton(s("xsb_ie_import"), null)
                    .setNeutralButton(s("xsb_ie_copy"), (d, w) -> {
                        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
                        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("SponsorBlock", exported));
                        toast(context, s("xsb_ie_copied"), false);
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show();
            ieDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    SbSettingsJson.importJson(store, input.getText().toString());
                } catch (Exception ex) {
                    toast(context, s("xsb_import_failed", String.valueOf(ex.getMessage())), true);
                    return;
                }
                toast(context, s("xsb_import_ok"), false);
                ieDialog.dismiss();
                render();
            });
            if (hasUserId && !store.getBoolean(SbConfig.KEY_HIDE_EXPORT_WARNING, false)) {
                SbUi.alert(context)
                        .setMessage(s("xsb_export_warning"))
                        .setPositiveButton(s("xsb_ok"), null)
                        .setNeutralButton(s("xsb_export_warning_dismiss"), (d, w) ->
                                store.edit().putBoolean(SbConfig.KEY_HIDE_EXPORT_WARNING, true).apply())
                        .show();
            }
        });
    }

    private LinearLayout whitelistRow() {
        LinearLayout row = baseRow();
        Map<String, String> channels = SbWhitelist.channels();
        row.addView(texts(s("xsb_channel_whitelist_title"), String.valueOf(channels.size()), s("xsb_channel_whitelist_summary")), weighted());
        row.setOnClickListener(v -> showWhitelist(channels));
        return row;
    }

    private void showWhitelist(Map<String, String> channels) {
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, String> entry : channels.entrySet()) {
            ids.add(entry.getKey());
            names.add(entry.getValue().isEmpty() ? entry.getKey() : entry.getValue());
        }
        AlertDialog.Builder builder = SbUi.alert(context)
                .setTitle(s("xsb_channel_whitelist_title"))
                .setNegativeButton(s("xsb_cancel"), null);
        if (ids.isEmpty()) {
            builder.setMessage(s("xsb_whitelist_empty"));
        } else {
            builder.setItems(names.toArray(new String[0]), (d, which) -> SbUi.alert(context)
                    .setTitle(names.get(which))
                    .setPositiveButton(s("xsb_whitelist_remove"), (d2, w) -> {
                        if (!SbWhitelist.remove(ids.get(which))) toast(context, s("xsb_save_failed"), false);
                        render();
                    })
                    .setNegativeButton(s("xsb_cancel"), null)
                    .show());
        }
        builder.show();
    }

    private LinearLayout localStatsRow() {
        LinearLayout row = baseRow();
        int count = store.getInt(SbConfig.KEY_SAVED_COUNT, 0);
        long millis = store.getLong(SbConfig.KEY_SAVED_MILLIS, 0L);
        LinearLayout texts = texts("", null, SbText.html("xsb_stats_self_saved_summary", SbText.timeSaved(millis / 1000)));
        ((TextView) texts.getChildAt(0)).setText(SbText.html("xsb_stats_self_saved", SbText.count(count)));
        row.addView(texts, weighted());
        row.setOnClickListener(v -> SbUi.alert(context)
                .setTitle(s("xsb_stats_self_saved_reset_title"))
                .setPositiveButton(s("xsb_ok"), (d, w) -> {
                    store.edit().remove(SbConfig.KEY_SAVED_COUNT).remove(SbConfig.KEY_SAVED_MILLIS).apply();
                    render();
                })
                .setNegativeButton(s("xsb_cancel"), null)
                .show());
        return row;
    }

    private void statsInto(LinearLayout list) {
        String userId = SbPrefs.userId(store);
        if (!userId.isEmpty() && !store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED)) {
            list.addView(actionRow(s("xsb_stats_disabled"), null, null));
            return;
        }
        String apiUrl = SbPrefs.apiUrl(store);
        if (userId.isEmpty()) {
            list.addView(localStatsRow());
            return;
        }
        if ((statsResult != null || statsFailed) && (apiUrl + userId).equals(statsKey)) {
            showStats(list, apiUrl, userId, statsResult);
            return;
        }
        list.addView(actionRow(s("xsb_stats_loading"), null, null));
        if (statsLoading) return;
        statsLoading = true;
        new Thread(() -> {
            SbApi.UserStats result;
            try {
                result = SbApi.fetchStats(apiUrl, userId);
            } catch (Exception ex) {
                result = null;
            }
            SbApi.UserStats loaded = result;
            body.post(() -> {
                statsLoading = false;
                statsResult = loaded;
                statsFailed = loaded == null;
                statsKey = apiUrl + userId;
                if (list.getParent() == null) {
                    if (dialog.isShowing()) render();
                    return;
                }
                showStats(list, apiUrl, userId, loaded);
            });
        }).start();
    }

    private void showStats(LinearLayout list, String apiUrl, String userId, SbApi.UserStats stats) {
        list.removeAllViews();
        if (stats == null) {
            list.addView(actionRow(s("xsb_stats_failure"), null, null));
        } else {
            if (stats.totalSegments() > 0) {
                LinearLayout row = baseRow();
                LinearLayout texts = texts("", null, s("xsb_stats_username_change"));
                ((TextView) texts.getChildAt(0)).setText(SbText.html("xsb_stats_username", stats.userName));
                row.addView(texts, weighted());
                row.setOnClickListener(v -> usernameDialog(apiUrl, userId, stats.userName));
                list.addView(row);
                list.addView(divider(context));
            }
            LinearLayout submissions = baseRow();
            LinearLayout submissionTexts = texts("", null, s("xsb_stats_submissions_summary"));
            ((TextView) submissionTexts.getChildAt(0)).setText(SbText.html("xsb_stats_submissions", SbText.count(stats.segmentCount)));
            submissions.addView(submissionTexts, weighted());
            if (stats.totalSegments() > 0) {
                submissions.setOnClickListener(v -> open("https://sb.ltn.fi/userid/" + stats.publicUserId));
            } else {
                submissions.setClickable(false);
                submissions.setBackground(null);
            }
            list.addView(submissions);
            if (stats.reputation != 0.0) {
                list.addView(divider(context));
                LinearLayout reputation = actionRow("", null, null);
                ((TextView) ((LinearLayout) reputation.getChildAt(0)).getChildAt(0)).setText(SbText.html("xsb_stats_reputation", stats.reputation));
                list.addView(reputation);
            }
            list.addView(divider(context));
            LinearLayout saved = baseRow();
            boolean zero = stats.totalSegments() == 0;
            LinearLayout savedTexts = texts("", null, "");
            ((TextView) savedTexts.getChildAt(0)).setText(zero ? SbText.html("xsb_stats_saved_zero") : SbText.html("xsb_stats_saved", SbText.count(stats.viewCount)));
            ((TextView) savedTexts.getChildAt(1)).setText(zero ? SbText.html("xsb_stats_saved_summary_zero")
                    : SbText.html("xsb_stats_saved_summary", SbText.timeSaved((long) (60 * stats.minutesSaved))));
            saved.addView(savedTexts, weighted());
            saved.setOnClickListener(v -> open("https://sponsor.ajay.app/stats/"));
            list.addView(saved);
        }
        list.addView(divider(context));
        list.addView(localStatsRow());
    }

    private void usernameDialog(String apiUrl, String userId, String current) {
        EditText input = new EditText(context);
        input.setText(current);
        SbUi.alert(context)
                .setTitle(s("xsb_stats_username_change"))
                .setView(padded(context, input))
                .setPositiveButton(s("xsb_ok"), (d, w) -> {
                    String name = input.getText().toString().trim();
                    new Thread(() -> {
                        String error;
                        try {
                            error = SbApi.setUsername(apiUrl, userId, name);
                        } catch (Exception ex) {
                            error = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                        }
                        String failure = error;
                        body.post(() -> {
                            if (failure == null) {
                                toast(context, s("xsb_stats_username_changed"), false);
                                statsResult = null;
                                statsFailed = false;
                                statsKey = null;
                                render();
                            } else {
                                SbUi.alert(context).setMessage(failure).setPositiveButton(s("xsb_ok"), null).show();
                            }
                        });
                    }).start();
                })
                .setNegativeButton(s("xsb_cancel"), null)
                .show();
    }

    private void aboutDialog() {
        SbUi.alert(context)
                .setTitle(s("xsb_title"))
                .setMessage(s("xsb_about_summary"))
                .setPositiveButton(s("xsb_ok"), null)
                .setNeutralButton(s("xsb_about_link"), (d, w) -> open(SbConfig.DEFAULT_API_URL))
                .show();
    }
}
