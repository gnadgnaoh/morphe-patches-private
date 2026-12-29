package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbMaterial.*;
import static app.morphe.extension.shared.xsb.SbText.s;
import static app.morphe.extension.shared.xsb.SbUi.column;
import static app.morphe.extension.shared.xsb.SbUi.dp;
import static app.morphe.extension.shared.xsb.SbUi.matchWrap;
import static app.morphe.extension.shared.xsb.SbUi.rounded;
import static app.morphe.extension.shared.xsb.SbUi.toast;
import static app.morphe.extension.shared.xsb.SbUi.weighted;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Patterns;
import android.util.TypedValue;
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
        body = column(context, 24);
        body.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 24));
        body.setFocusableInTouchMode(true);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(body, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout screen = column(context, 0);
        screen.setFitsSystemWindows(true);
        screen.setBackgroundColor(ground);
        screen.addView(header(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 64)));
        screen.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dialog.setContentView(screen);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(ground);
            window.setNavigationBarColor(ground);
            if (!SbUi.dark(context)) {
                screen.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }
        render();
    }

    private LinearLayout header() {
        LinearLayout header = SbUi.row(context, 4);
        header.setPadding(dp(context, 4), 0, dp(context, 4), 0);
        header.addView(backButton(context, v -> dialog.dismiss()), new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        header.addView(label(context, s("xsb_title"), 22f, 28f, text, false), weighted());
        header.addView(infoButton(context, s("xsb_about"), v -> aboutDialog()), new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        return header;
    }

    /**
     * The main switch.
     */
    private LinearLayout enabledCard() {
        boolean on = store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        LinearLayout row = SbUi.row(context, 16);
        row.setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 18));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), rounded(context, on ? hero : card, 20), rounded(context, 0xFFFFFFFF, 20)));
        LinearLayout texts = column(context, 2);
        TextView title = label(context, s("xsb_enabled_title"), 16f, 24f, on ? onHero : text, true);
        title.setLetterSpacing(0.009f);
        texts.addView(title);
        TextView summary = label(context, s("xsb_enabled_summary"), 12f, 16f, on ? alpha(onHero, 0.8f) : muted, false);
        summary.setLetterSpacing(0.033f);
        texts.addView(summary);
        row.addView(texts, weighted());
        addToggle(row, "xsb_enabled_title", SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        return row;
    }

    private LinearLayout savedTiles() {
        LinearLayout tiles = SbUi.row(context, 12);
        tiles.addView(tile(SbText.count(store.getInt(SbConfig.KEY_SAVED_COUNT, 0)), s("xsb_skipped_label")), weighted());
        tiles.addView(tile(SbText.timeSaved(store.getLong(SbConfig.KEY_SAVED_MILLIS, 0L) / 1000), s("xsb_saved_label")), weighted());
        return tiles;
    }

    private LinearLayout tile(String value, String title) {
        LinearLayout tile = column(context, 2);
        tile.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
        tile.setBackground(rounded(context, card, 20));
        TextView number = label(context, value, 24f, 32f, accent, true);
        number.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        number.setSingleLine(true);
        number.setAutoSizeTextTypeUniformWithConfiguration(12, 24, 1, TypedValue.COMPLEX_UNIT_SP);
        tile.addView(number, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 32)));
        TextView caption = label(context, title, 12f, 16f, muted, false);
        caption.setLetterSpacing(0.033f);
        tile.addView(caption);
        return tile;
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
            body.addView(enabledCard());
            body.addView(savedTiles());
            boolean enabled = store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
            boolean undoToast = store.getBoolean(SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST);

            body.addView(section("xsb_section_layout", list -> {
                list.addView(switchRow("xsb_voting_button_title", "xsb_voting_button_summary", SbConfig.KEY_VOTING_BUTTON, SbConfig.DEFAULT_VOTING_BUTTON));
                list.addView(switchRow("xsb_compact_title", "xsb_compact_summary", SbConfig.KEY_COMPACT, SbConfig.DEFAULT_COMPACT));
                list.addView(switchRow("xsb_auto_hide_title", "xsb_auto_hide_summary", SbConfig.KEY_AUTO_HIDE, SbConfig.DEFAULT_AUTO_HIDE));
                list.addView(secondsRow("xsb_button_seconds_title", "xsb_button_seconds_summary", SbConfig.KEY_BUTTON_SECONDS, SbConfig.DEFAULT_BUTTON_SECONDS));
                list.addView(switchRow("xsb_undo_toast_title", "xsb_undo_toast_summary", SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST));
                View toastSeconds = secondsRow("xsb_toast_seconds_title", "xsb_toast_seconds_summary", SbConfig.KEY_TOAST_SECONDS, SbConfig.DEFAULT_TOAST_SECONDS);
                available(toastSeconds, undoToast);
                list.addView(toastSeconds);
                list.addView(switchRow("xsb_length_without_segments_title", "xsb_length_without_segments_summary", SbConfig.KEY_LENGTH_WITHOUT_SEGMENTS, SbConfig.DEFAULT_LENGTH_WITHOUT_SEGMENTS));
                list.addView(switchRow("xsb_square_title", "xsb_square_summary", SbConfig.KEY_SQUARE, SbConfig.DEFAULT_SQUARE));
            }));

            body.addView(section("xsb_section_segments", list -> {
                for (int i = 0; i < SbConfig.CATEGORIES.size(); i++) {
                    list.addView(categoryRow(SbConfig.CATEGORIES.get(i)));
                }
            }));

            body.addView(section("xsb_section_create", list -> {
                list.addView(switchRow("xsb_create_segment_title", "xsb_create_segment_summary", SbConfig.KEY_CREATE_SEGMENT, SbConfig.DEFAULT_CREATE_SEGMENT));
                list.addView(stepRow());
                list.addView(actionRow(s("xsb_guidelines_title"), s("xsb_guidelines_summary"), this::openGuidelines));
            }));

            body.addView(section("xsb_section_general", list -> {
                list.addView(switchRow("xsb_offline_segments_title", "xsb_offline_segments_summary", SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS));
                list.addView(switchRow("xsb_error_toast_title", "xsb_error_toast_summary", SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST));
                list.addView(switchRow("xsb_track_title", "xsb_track_summary", SbConfig.KEY_TRACK_SKIPS, SbConfig.DEFAULT_TRACK_SKIPS));
                list.addView(minSecondsRow());
                list.addView(userIdRow());
                list.addView(apiUrlRow());
                list.addView(whitelistRow());
                list.addView(switchRow("xsb_whitelist_toast_title", "xsb_whitelist_toast_summary", SbConfig.KEY_WHITELIST_TOAST, SbConfig.DEFAULT_WHITELIST_TOAST));
                list.addView(importExportRow());
            }));

            body.addView(section("xsb_stats_title", this::statsInto));
            for (int i = 1; i < body.getChildCount(); i++) available(body.getChildAt(i), enabled);
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock settings render failure", ex);
        }
    }

    private void renderMusic() {
        body.addView(enabledCard());
        boolean enabled = store.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        LinearLayout toastCard = rows(context);
        toastCard.addView(switchRow("xsb_music_toast_title", "xsb_undo_toast_summary", SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST));
        shape(toastCard);
        body.addView(toastCard);
        body.addView(section("xsb_section_segments", list -> {
            for (int i = 0; i < SbConfig.MUSIC_CATEGORIES.size(); i++) {
                list.addView(categoryRow(SbConfig.MUSIC_CATEGORIES.get(i)));
            }
        }));
        body.addView(section("xsb_section_general", list -> {
            list.addView(switchRow("xsb_offline_segments_title", "xsb_offline_segments_summary", SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS));
            list.addView(switchRow("xsb_error_toast_title", "xsb_error_toast_summary", SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST));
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
        LinearLayout section = column(context, 8);
        section.addView(sectionTitle(context, s(title)));
        LinearLayout list = rows(context);
        fill.fill(list);
        shape(list);
        section.addView(list);
        return section;
    }

    private LinearLayout baseRow() {
        LinearLayout row = new Row(context);
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    private LinearLayout texts(CharSequence title, CharSequence value, CharSequence summary) {
        return texts(title, value == null ? null : label(context, value, 14f, 20f, accent, true), summary);
    }

    private LinearLayout texts(CharSequence title, TextView value, CharSequence summary) {
        LinearLayout column = column(context, 0);
        TextView first = label(context, title, 16f, 24f, text, false);
        first.setLetterSpacing(0.031f);
        column.addView(first);
        if (value != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = summary == null ? 0 : dp(context, 4);
            column.addView(value, params);
        }
        if (summary != null) {
            TextView view = label(context, summary, 14f, 20f, muted, false);
            view.setLetterSpacing(0.014f);
            column.addView(view);
        }
        return column;
    }

    private LinearLayout switchRow(String title, String summary, String key, boolean defaultValue) {
        LinearLayout row = baseRow();
        row.addView(texts(s(title), (TextView) null, s(summary)), weighted());
        addToggle(row, title, key, defaultValue);
        return row;
    }

    private void addToggle(LinearLayout row, String title, String key, boolean defaultValue) {
        Switch toggle = toggle(context);
        toggle.setChecked(store.getBoolean(key, defaultValue));
        toggle.setContentDescription(s(title));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            store.edit().putBoolean(key, checked).apply();
            if (key.equals(SbConfig.KEY_ENABLED) || key.equals(SbConfig.KEY_UNDO_TOAST)) body.post(this::render);
            if (key.equals(SbConfig.KEY_CREATE_SEGMENT) && checked) {
                if (!store.getBoolean(SbConfig.KEY_SEEN_GUIDELINES, false)) showGuidelinesPopup();
                if (ensureUserId()) body.post(this::render);
            }
            if (key.equals(SbConfig.KEY_VOTING_BUTTON) && checked && ensureUserId()) body.post(this::render);
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, 52), dp(context, 32));
        params.setMarginStart(row instanceof Row ? dp(context, 12) : 0);
        row.addView(toggle, params);
        row.setOnClickListener(v -> toggle.toggle());
    }

    private LinearLayout secondsRow(String title, String summary, String key, int defaultValue) {
        LinearLayout row = baseRow();
        int current = store.getInt(key, defaultValue);
        row.addView(texts(s(title), s("xsb_seconds", current), s(summary)), weighted());
        row.setOnClickListener(v -> {
            String[] names = new String[10];
            for (int i = 0; i < 10; i++) names[i] = s("xsb_seconds", i + 1);
            popup(context)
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
        return outlined(input);
    }

    private LinearLayout apiUrlRow() {
        LinearLayout row = baseRow();
        String current = store.getString(SbConfig.KEY_API_URL, SbConfig.DEFAULT_API_URL);
        row.addView(texts(s("xsb_api_url_title"), current, s("xsb_api_url_summary")), weighted());
        row.setOnClickListener(v -> {
            EditText input = input(current, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            popup(context)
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
            popup(context)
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
        row.addView(texts(s(category.title), chip(context, s(SbConfig.behaviourTitle(current))), s(category.description)), weighted());
        FrameLayout dotButton = new FrameLayout(context);
        dotButton.setContentDescription(s("xsb_color_dot_label"));
        dotButton.setBackground(pressable(context, 22));
        dotButton.setClickable(true);
        View separator = new View(context);
        separator.setBackgroundColor(alpha(outline, 0.2f));
        dotButton.addView(separator, new FrameLayout.LayoutParams(dp(context, 1), dp(context, 32), Gravity.START | Gravity.CENTER_VERTICAL));
        View dot = new View(context);
        dot.setBackground(rounded(context, color, 10));
        dotButton.addView(dot, new FrameLayout.LayoutParams(dp(context, 20), dp(context, 20), Gravity.CENTER));
        dotButton.setOnClickListener(v -> colorDialog(category));
        LinearLayout.LayoutParams dotButtonParams = new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44));
        dotButtonParams.setMarginStart(dp(context, 12));
        row.addView(dotButton, dotButtonParams);
        row.setOnClickListener(v -> {
            String[] names = new String[options.size()];
            for (int i = 0; i < names.length; i++) names[i] = s(SbConfig.behaviourTitle(options.get(i)));
            popup(context)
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
        EditText input = outlined(new EditText(context));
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
        LinearLayout.LayoutParams pickerParams = matchWrap();
        pickerParams.setMargins(dp(context, 24), 0, dp(context, 24), 0);
        content.addView(picker, pickerParams);
        LinearLayout inputRow = new LinearLayout(context);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(context, 20), dp(context, 20));
        dotParams.setMargins(dp(context, 24), 0, dp(context, 12), 0);
        inputRow.addView(dot, dotParams);
        LinearLayout.LayoutParams inputParams = weighted();
        inputParams.setMarginEnd(dp(context, 24));
        inputRow.addView(input, inputParams);
        content.addView(inputRow);
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content);
        AlertDialog colorDialog = popup(context)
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
        row.addView(texts(title, (TextView) null, summary), weighted());
        if (onClick == null) {
            row.setClickable(false);
        } else {
            row.setOnClickListener(v -> onClick.run());
        }
        return row;
    }

    private LinearLayout userIdRow() {
        return actionRow(s("xsb_user_id_title"), s("xsb_user_id_summary"), () -> {
            EditText input = input(SbPrefs.userId(store), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setTypeface(Typeface.MONOSPACE);
            AlertDialog idDialog = popup(context)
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
        popup(context)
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
            AlertDialog stepDialog = popup(context)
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
            EditText input = outlined(new EditText(context));
            input.setText(exported);
            input.setTypeface(Typeface.MONOSPACE);
            input.setTextSize(12f);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setMaxLines(12);
            LinearLayout container = padded(context, label(context, s("xsb_ie_note"), 14f, 20f, muted, false));
            container.addView(input, matchWrap());
            AlertDialog ieDialog = popup(context)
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
                popup(context)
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
        AlertDialog.Builder builder = popup(context)
                .setTitle(s("xsb_channel_whitelist_title"))
                .setNegativeButton(s("xsb_cancel"), null);
        if (ids.isEmpty()) {
            builder.setMessage(s("xsb_whitelist_empty"));
        } else {
            builder.setItems(names.toArray(new String[0]), (d, which) -> popup(context)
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
        row.addView(texts(SbText.html("xsb_stats_self_saved", SbText.count(count)), (TextView) null,
                SbText.html("xsb_stats_self_saved_summary", SbText.timeSaved(millis / 1000))), weighted());
        row.setOnClickListener(v -> popup(context)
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
                row.addView(texts(SbText.html("xsb_stats_username", stats.userName), (TextView) null, s("xsb_stats_username_change")), weighted());
                row.setOnClickListener(v -> usernameDialog(apiUrl, userId, stats.userName));
                list.addView(row);
            }
            LinearLayout submissions = baseRow();
            submissions.addView(texts(SbText.html("xsb_stats_submissions", SbText.count(stats.segmentCount)), (TextView) null,
                    s("xsb_stats_submissions_summary")), weighted());
            if (stats.totalSegments() > 0) {
                submissions.setOnClickListener(v -> open("https://sb.ltn.fi/userid/" + stats.publicUserId));
            } else {
                submissions.setClickable(false);
            }
            list.addView(submissions);
            if (stats.reputation != 0.0) {
                list.addView(actionRow(SbText.html("xsb_stats_reputation", stats.reputation), null, null));
            }
            LinearLayout saved = baseRow();
            boolean zero = stats.totalSegments() == 0;
            saved.addView(texts(
                    zero ? SbText.html("xsb_stats_saved_zero") : SbText.html("xsb_stats_saved", SbText.count(stats.viewCount)),
                    (TextView) null,
                    zero ? SbText.html("xsb_stats_saved_summary_zero")
                            : SbText.html("xsb_stats_saved_summary", SbText.timeSaved((long) (60 * stats.minutesSaved)))), weighted());
            saved.setOnClickListener(v -> open("https://sponsor.ajay.app/stats/"));
            list.addView(saved);
        }
        list.addView(localStatsRow());
        shape(list);
    }

    private void usernameDialog(String apiUrl, String userId, String current) {
        EditText input = outlined(new EditText(context));
        input.setText(current);
        popup(context)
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
                                popup(context).setMessage(failure).setPositiveButton(s("xsb_ok"), null).show();
                            }
                        });
                    }).start();
                })
                .setNegativeButton(s("xsb_cancel"), null)
                .show();
    }

    private void aboutDialog() {
        popup(context)
                .setTitle(s("xsb_title"))
                .setMessage(s("xsb_about_summary"))
                .setPositiveButton(s("xsb_ok"), null)
                .setNeutralButton(s("xsb_about_link"), (d, w) -> open(SbConfig.DEFAULT_API_URL))
                .show();
    }
}
