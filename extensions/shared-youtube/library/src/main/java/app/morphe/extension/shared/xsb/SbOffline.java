package app.morphe.extension.shared.xsb;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Segments saved with downloaded videos, used when there is no network.
 */
public final class SbOffline {
    private SbOffline() {
    }

    private static final String DIRECTORY = "xessex_sb_offline";

    static String encode(List<Segment> segments) throws Exception {
        JSONArray array = new JSONArray();
        for (Segment segment : segments) {
            array.put(new JSONObject().put("category", segment.category).put("uuid", segment.uuid)
                    .put("start", segment.start).put("end", segment.end).put("locked", segment.locked));
        }
        return array.toString();
    }

    static List<Segment> decode(String json) throws Exception {
        JSONArray array = new JSONArray(json);
        ArrayList<Segment> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            list.add(new Segment(item.getString("category"), item.getString("uuid"), item.getLong("start"), item.getLong("end"), item.getBoolean("locked")));
        }
        return list;
    }

    public static List<Segment> usable(List<Segment> segments, Map<String, String> behaviours, long minMillis) {
        ArrayList<Segment> list = new ArrayList<>();
        for (Segment segment : segments) {
            String behaviour = behaviours.get(segment.category);
            if (behaviour == null || behaviour.equals(SbConfig.IGNORE)) continue;
            if (!segment.category.equals(SbConfig.HIGHLIGHT) && segment.end - segment.start < minMillis) continue;
            list.add(segment);
        }
        return list;
    }

    private static AtomicFile file(Context context, String videoId) {
        return new AtomicFile(new File(new File(context.getFilesDir(), DIRECTORY), videoId + ".json"));
    }

    public static boolean has(Context context, String videoId) {
        return file(context, videoId).getBaseFile().exists();
    }

    public static void save(Context context, String videoId, List<Segment> segments) throws Exception {
        AtomicFile target = file(context, videoId);
        File directory = target.getBaseFile().getParentFile();
        if (directory != null && !directory.exists() && !directory.mkdirs()) throw new IOException("cannot create " + directory);
        FileOutputStream stream = target.startWrite();
        try {
            stream.write(encode(segments).getBytes(StandardCharsets.UTF_8));
            target.finishWrite(stream);
        } catch (Exception ex) {
            target.failWrite(stream);
            throw ex;
        }
    }

    public static List<Segment> load(Context context, String videoId) throws Exception {
        return decode(new String(file(context, videoId).readFully(), StandardCharsets.UTF_8));
    }

    public static void delete(Context context, String videoId) {
        file(context, videoId).delete();
    }
}
