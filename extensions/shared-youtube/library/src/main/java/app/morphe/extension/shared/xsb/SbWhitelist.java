package app.morphe.extension.shared.xsb;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Channels whose videos are not skipped. Stored as JSON: [{"id": ..., "name": ...}].
 */
public final class SbWhitelist {
    private SbWhitelist() {
    }

    private static String cachedJson;
    private static Map<String, String> cached = new LinkedHashMap<>();

    public static synchronized Map<String, String> channels() {
        String json = SbPrefs.get().getString(SbConfig.KEY_WHITELIST, "");
        if (json == null) json = "";
        if (!json.equals(cachedJson)) {
            cachedJson = json;
            cached = parse(json);
        }
        return cached;
    }

    public static boolean contains(String channelId) {
        return channelId != null && !channelId.isEmpty() && channels().containsKey(channelId);
    }

    static Map<String, String> parse(String json) {
        LinkedHashMap<String, String> channels = new LinkedHashMap<>();
        if (json.isEmpty()) return channels;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject entry = array.optJSONObject(i);
                if (entry == null) continue;
                String id = entry.optString("id");
                if (!id.isEmpty()) channels.put(id, entry.optString("name"));
            }
        } catch (Exception ignored) {
        }
        return channels;
    }

    private static boolean save(Map<String, String> channels) {
        try {
            JSONArray array = new JSONArray();
            for (Map.Entry<String, String> entry : channels.entrySet()) {
                array.put(new JSONObject().put("id", entry.getKey()).put("name", entry.getValue()));
            }
            SharedPreferences prefs = SbPrefs.get();
            return prefs.edit().putString(SbConfig.KEY_WHITELIST, array.toString()).commit();
        } catch (Exception ex) {
            return false;
        }
    }

    public static synchronized boolean add(String channelId, String channelName) {
        LinkedHashMap<String, String> channels = new LinkedHashMap<>(channels());
        channels.put(channelId, channelName == null ? "" : channelName);
        return save(channels);
    }

    public static synchronized boolean remove(String channelId) {
        LinkedHashMap<String, String> channels = new LinkedHashMap<>(channels());
        channels.remove(channelId);
        return save(channels);
    }
}
