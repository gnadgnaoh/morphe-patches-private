package app.morphe.extension.shared.xsb;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The SponsorBlock server API.
 */
public final class SbApi {
    private SbApi() {
    }

    public static final class HttpException extends IOException {
        public final int code;

        HttpException(int code) {
            super("SponsorBlock HTTP " + code);
            this.code = code;
        }
    }

    /**
     * The answer of a POST: the response code with the error body, or the exception.
     */
    public static final class Outcome {
        public final int code;
        public final String message;
        public final Exception error;

        Outcome(int code, String message, Exception error) {
            this.code = code;
            this.message = message;
            this.error = error;
        }
    }

    public static final class UserStats {
        public final String publicUserId;
        public final String userName;
        public final double reputation;
        public final int segmentCount;
        public final int ignoredSegmentCount;
        public final int viewCount;
        public final double minutesSaved;

        UserStats(String publicUserId, String userName, double reputation, int segmentCount, int ignoredSegmentCount, int viewCount, double minutesSaved) {
            this.publicUserId = publicUserId;
            this.userName = userName;
            this.reputation = reputation;
            this.segmentCount = segmentCount;
            this.ignoredSegmentCount = ignoredSegmentCount;
            this.viewCount = viewCount;
            this.minutesSaved = minutesSaved;
        }

        public int totalSegments() {
            return segmentCount + ignoredSegmentCount;
        }
    }

    @SuppressWarnings("deprecation")
    public static boolean connected(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    static String read(InputStream stream) throws IOException {
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) text.append(buffer, 0, count);
        }
        return text.toString();
    }

    private static HttpURLConnection connect(String url, String method) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        return connection;
    }

    public static List<Segment> fetchSegments(String videoId, List<String> categories, String apiUrl, long minMillis) throws Exception {
        String query = encode(new JSONArray(categories).toString());
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(videoId.getBytes(StandardCharsets.UTF_8));
        StringBuilder hash = new StringBuilder();
        for (int i = 0; i < 2; i++) hash.append(String.format(Locale.US, "%02x", digest[i]));
        HttpURLConnection connection = connect(apiUrl + "/api/skipSegments/" + hash + "?categories=" + query, "GET");
        try {
            int code = connection.getResponseCode();
            ArrayList<Segment> result = new ArrayList<>();
            if (code == 404) return result;
            if (code != 200) throw new HttpException(code);
            JSONArray videos = new JSONArray(read(connection.getInputStream()));
            JSONArray array = null;
            for (int i = 0; i < videos.length(); i++) {
                JSONObject video = videos.getJSONObject(i);
                if (video.getString("videoID").equals(videoId)) {
                    array = video.getJSONArray("segments");
                    break;
                }
            }
            if (array == null) return result;
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                JSONArray range = item.getJSONArray("segment");
                Segment segment = new Segment(item.getString("category"), item.getString("UUID"),
                        (long) (range.getDouble(0) * 1000), (long) (range.getDouble(1) * 1000), item.getInt("locked") == 1);
                if (SbConfig.categoryOf(segment.category) == null || segment.category.equals(SbConfig.UNSUBMITTED)) continue;
                if (!segment.category.equals(SbConfig.HIGHLIGHT) && segment.end - segment.start < minMillis) continue;
                result.add(segment);
            }
            return result;
        } finally {
            connection.disconnect();
        }
    }

    public static void sendViewed(String apiUrl, String uuid) throws IOException {
        HttpURLConnection connection = connect(apiUrl + "/api/viewedVideoSponsorTime?UUID=" + encode(uuid), "POST");
        try {
            connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    public static boolean checkVip(String apiUrl, String userId) throws Exception {
        HttpURLConnection connection = connect(apiUrl + "/api/isUserVIP?userID=" + encode(userId), "GET");
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new HttpException(code);
            return new JSONObject(read(connection.getInputStream())).getBoolean("vip");
        } finally {
            connection.disconnect();
        }
    }

    public static boolean vipCheckDue(long now, long lastCheck) {
        return now >= lastCheck + SbConfig.VIP_CHECK_INTERVAL;
    }

    public static Outcome post(String url) {
        HttpURLConnection connection = null;
        try {
            connection = connect(url, "POST");
            int code = connection.getResponseCode();
            String message = null;
            if (code != 200) {
                InputStream error = connection.getErrorStream();
                message = error != null ? read(error) : connection.getResponseMessage();
            }
            return new Outcome(code, message, null);
        } catch (Exception ex) {
            return new Outcome(0, null, ex);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static String qualityVoteUrl(String apiUrl, String userId, String uuid, int type) {
        return apiUrl + "/api/voteOnSponsorTime?userID=" + encode(userId) + "&UUID=" + encode(uuid) + "&type=" + type;
    }

    public static String categoryVoteUrl(String apiUrl, String userId, String uuid, String category) {
        return apiUrl + "/api/voteOnSponsorTime?userID=" + encode(userId) + "&UUID=" + encode(uuid) + "&category=" + encode(category);
    }

    private static final String STATS_VALUES = "[\"userID\",\"userName\",\"reputation\",\"segmentCount\",\"ignoredSegmentCount\",\"viewCount\",\"minutesSaved\"]";

    public static UserStats fetchStats(String apiUrl, String userId) throws Exception {
        HttpURLConnection connection = connect(apiUrl + "/api/userInfo?userID=" + encode(userId) + "&values=" + encode(STATS_VALUES), "GET");
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new HttpException(code);
            JSONObject json = new JSONObject(read(connection.getInputStream()));
            return new UserStats(json.getString("userID"), json.getString("userName"), json.getDouble("reputation"),
                    json.getInt("segmentCount"), json.optInt("ignoredSegmentCount"), json.getInt("viewCount"), json.getDouble("minutesSaved"));
        } finally {
            connection.disconnect();
        }
    }

    /**
     * @return Null if the name was changed, otherwise the error.
     */
    public static String setUsername(String apiUrl, String userId, String name) throws IOException {
        HttpURLConnection connection = connect(apiUrl + "/api/setUsername?userID=" + encode(userId) + "&username=" + encode(name), "POST");
        try {
            int code = connection.getResponseCode();
            return code == 200 ? null : "HTTP " + code + " " + connection.getResponseMessage();
        } finally {
            connection.disconnect();
        }
    }
}
