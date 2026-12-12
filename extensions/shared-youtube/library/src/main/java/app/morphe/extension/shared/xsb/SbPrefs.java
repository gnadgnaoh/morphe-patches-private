package app.morphe.extension.shared.xsb;

import android.content.Context;
import android.content.SharedPreferences;

import app.morphe.extension.shared.Utils;

/**
 * All SponsorBlock settings, the channel whitelist and the local stats live in one file of the app.
 */
public final class SbPrefs {
    private SbPrefs() {
    }

    private static final String FILE = "xessex_sponsorblock";
    private static SharedPreferences prefs;

    public static synchronized SharedPreferences get() {
        if (prefs == null) prefs = Utils.getContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        return prefs;
    }

    public static String apiUrl(SharedPreferences prefs) {
        String url = prefs.getString(SbConfig.KEY_API_URL, SbConfig.DEFAULT_API_URL);
        if (url == null) url = SbConfig.DEFAULT_API_URL;
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    public static String userId(SharedPreferences prefs) {
        String id = prefs.getString(SbConfig.KEY_USER_ID, "");
        return id == null ? "" : id;
    }

    public static long minMillis(SharedPreferences prefs) {
        try {
            String value = prefs.getString(SbConfig.KEY_MIN_SECONDS, SbConfig.DEFAULT_MIN_SECONDS);
            return (long) (Float.parseFloat(value == null ? "0" : value) * 1000);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    public static void addSaved(long millis) {
        SharedPreferences prefs = get();
        prefs.edit()
                .putInt(SbConfig.KEY_SAVED_COUNT, prefs.getInt(SbConfig.KEY_SAVED_COUNT, 0) + 1)
                .putLong(SbConfig.KEY_SAVED_MILLIS, prefs.getLong(SbConfig.KEY_SAVED_MILLIS, 0L) + millis)
                .apply();
    }
}
