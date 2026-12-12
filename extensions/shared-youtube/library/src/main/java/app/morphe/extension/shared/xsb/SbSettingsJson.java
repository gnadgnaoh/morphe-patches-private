package app.morphe.extension.shared.xsb;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Import and export in the format of the SponsorBlock browser extension.
 */
final class SbSettingsJson {
    private SbSettingsJson() {
    }

    static String export(SharedPreferences prefs) throws Exception {
        JSONObject bars = new JSONObject();
        JSONArray selections = new JSONArray();
        for (SbConfig.Category category : SbConfig.CATEGORIES) {
            int color = prefs.getInt(category.colorKey(), category.color);
            bars.put(category.key, new JSONObject()
                    .put("color", String.format(Locale.US, "#%06X", color & 0xFFFFFF))
                    .put("opacity", ((color >>> 24) & 0xFF) / 255.0));
            String behaviour = SbConfig.effectiveBehaviour(category, prefs.getString(category.prefKey(), null));
            if (!behaviour.equals(SbConfig.IGNORE)) {
                selections.put(new JSONObject().put("name", category.key).put("option", SbConfig.desktopValue(behaviour)));
            }
        }
        JSONObject json = new JSONObject();
        String userId = SbPrefs.userId(prefs);
        if (!userId.isEmpty()) json.put("userID", userId);
        json.put("isVip", false);
        json.put("serverAddress", prefs.getString(SbConfig.KEY_API_URL, SbConfig.DEFAULT_API_URL));
        json.put("dontShowNotice", !prefs.getBoolean(SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST));
        json.put("showTimeWithSkips", prefs.getBoolean(SbConfig.KEY_LENGTH_WITHOUT_SEGMENTS, SbConfig.DEFAULT_LENGTH_WITHOUT_SEGMENTS));
        json.put("minDuration", SbPrefs.minMillis(prefs) / 1000.0);
        json.put("trackViewCount", prefs.getBoolean(SbConfig.KEY_TRACK_SKIPS, SbConfig.DEFAULT_TRACK_SKIPS));
        json.put("categorySelections", selections);
        json.put("barTypes", bars);
        return json.toString(2);
    }

    static void importJson(SharedPreferences prefs, String text) throws Exception {
        JSONObject json = new JSONObject(text);
        JSONObject bars = json.getJSONObject("barTypes");
        JSONArray selections = json.getJSONArray("categorySelections");
        SharedPreferences.Editor editor = prefs.edit();
        Map<String, String> behaviours = new HashMap<>();
        for (SbConfig.Category category : SbConfig.CATEGORIES) {
            behaviours.put(category.key, SbConfig.IGNORE);
            if (bars.has(category.key)) {
                JSONObject bar = bars.getJSONObject(category.key);
                if (bar.has("color") && bar.has("opacity")) {
                    String hex = bar.getString("color");
                    if (hex.startsWith("#")) hex = hex.substring(1);
                    Integer rgb = SbConfig.parseColor("#FF" + hex.toUpperCase(Locale.US));
                    if (rgb == null) throw new IllegalArgumentException("invalid color for " + category.key);
                    int alpha = Math.max(0, Math.min(255, (int) (bar.getDouble("opacity") * 255)));
                    editor.putInt(category.colorKey(), (rgb & 0xFFFFFF) | (alpha << 24));
                }
            }
        }
        for (int i = 0; i < selections.length(); i++) {
            JSONObject selection = selections.getJSONObject(i);
            SbConfig.Category category = SbConfig.categoryOf(selection.getString("name"));
            if (category == null || category == SbConfig.UNSUBMITTED_CATEGORY) continue;
            String behaviour = SbConfig.behaviourOfDesktop(selection.getInt("option"));
            if (behaviour == null) {
                throw new IllegalArgumentException(category.key + " unknown behavior key: " + selection.getInt("option"));
            }
            behaviours.put(category.key, SbConfig.effectiveBehaviour(category, behaviour));
        }
        for (Map.Entry<String, String> entry : behaviours.entrySet()) {
            SbConfig.Category category = SbConfig.categoryOf(entry.getKey());
            if (category != null) editor.putString(category.prefKey(), entry.getValue());
        }
        if (json.has("userID")) {
            String userId = json.getString("userID");
            if (userId.length() >= SbConfig.USER_ID_MIN_LENGTH) editor.putString(SbConfig.KEY_USER_ID, userId);
        }
        editor.putBoolean(SbConfig.KEY_UNDO_TOAST, !json.getBoolean("dontShowNotice"));
        editor.putBoolean(SbConfig.KEY_TRACK_SKIPS, json.getBoolean("trackViewCount"));
        editor.putBoolean(SbConfig.KEY_LENGTH_WITHOUT_SEGMENTS, json.getBoolean("showTimeWithSkips"));
        String server = json.getString("serverAddress");
        int lastDot = server.lastIndexOf('.');
        if (server.startsWith("http") && !server.substring(lastDot + 1).contains("/")) editor.putString(SbConfig.KEY_API_URL, server);
        double minDuration = json.getDouble("minDuration");
        if (minDuration < 0) throw new IllegalArgumentException("invalid minDuration: " + minDuration);
        editor.putString(SbConfig.KEY_MIN_SECONDS, String.valueOf(minDuration));
        if (!editor.commit()) throw new IllegalStateException("commit failed");
    }
}
