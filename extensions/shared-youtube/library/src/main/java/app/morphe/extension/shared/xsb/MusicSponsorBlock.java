package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * SponsorBlock for YouTube Music: skips the non-music parts and marks them on the time bar.
 */
@SuppressWarnings("unused")
public final class MusicSponsorBlock {
    private MusicSponsorBlock() {
    }

    // Bridges to obfuscated app code. The patch replaces their bodies.

    public static String videoIdOf(Object response) {
        return null;
    }

    public static long videoLengthOf(Object response) {
        return 0L;
    }

    public static Object playbackResponseOf(Object playback) {
        return null;
    }

    public static long videoTimeOf(Object controller) {
        return -1L;
    }

    public static Object currentPlaybackOf(Object controller) {
        return null;
    }

    public static boolean seekTo(Object controller, long millis) {
        return false;
    }

    public static Rect timeBarRect(Object timeBar) {
        return null;
    }

    // State.

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService network = Executors.newSingleThreadExecutor();
    private static final Set<String> offlineFetching = ConcurrentHashMap.newKeySet();
    private static SbEngine engine;
    @SuppressWarnings("FieldCanBeLocal")
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;

    private static volatile boolean enabled = SbConfig.DEFAULT_ENABLED;
    private static volatile boolean errorToast = SbConfig.DEFAULT_ERROR_TOAST;
    private static volatile boolean offline = SbConfig.DEFAULT_OFFLINE_SEGMENTS;
    private static volatile String apiUrl = SbConfig.DEFAULT_API_URL;
    private static volatile Map<String, Paint> paints = Collections.emptyMap();

    private static String videoId;
    private static long length;
    private static Object tickPlayback;
    private static String tickVideoId;
    private static long tickLength;
    private static boolean loadPending;
    private static WeakReference<Object> controller;

    private static void readSettings(SharedPreferences prefs) {
        Map<String, String> behaviours = new HashMap<>();
        Map<String, Paint> newPaints = new HashMap<>();
        for (SbConfig.Category category : SbConfig.MUSIC_CATEGORIES) {
            behaviours.put(category.key, SbConfig.effectiveMusicBehaviour(category, prefs.getString(category.prefKey(), null)));
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(prefs.getInt(category.colorKey(), SbConfig.musicColor(category)));
            paint.setStrokeCap(Paint.Cap.ROUND);
            newPaints.put(category.key, paint);
        }
        engine.behaviours = behaviours;
        paints = newPaints;
        engine.toastOnSkip = prefs.getBoolean(SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST);
        enabled = prefs.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        errorToast = prefs.getBoolean(SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST);
        offline = prefs.getBoolean(SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS);
        apiUrl = SbPrefs.apiUrl(prefs);
    }

    private static boolean init() {
        if (engine != null) return true;
        if (Utils.getContext() == null) return false;
        engine = new SbEngine(host);
        SharedPreferences prefs = SbPrefs.get();
        readSettings(prefs);
        listener = (changed, key) -> {
            if (key == null || key.startsWith(SbConfig.KEY_PREFIX)) readSettings(changed);
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
        return true;
    }

    private static Object controller() {
        return controller == null ? null : controller.get();
    }

    private static long seekTarget(long end) {
        return length > 0 && end <= length + 50 && end >= length - 1000 ? length : end;
    }

    private static final SbHost host = new SbHost() {
        @Override
        public long clock() {
            return SystemClock.uptimeMillis();
        }

        @Override
        public long videoTime() {
            Object current = controller();
            return current == null ? -1L : videoTimeOf(current);
        }

        @Override
        public boolean seek(long target) {
            Object current = controller();
            return current != null && seekTo(current, seekTarget(target));
        }

        @Override
        public void post(long delay, Runnable block) {
            main.postDelayed(block, delay);
        }

        @Override
        public void toast(Segment segment, SbRange undo) {
            String message;
            if (segment == null) {
                message = s("xsb_skipped_multiple_segments");
            } else {
                SbConfig.Category category = SbConfig.categoryOf(segment.category);
                message = category == null ? "" : s(category.skipped[SbConfig.position(segment.start, length)]);
            }
            SbUi.toast(message);
        }
    };

    private static List<String> categories() {
        List<String> categories = new ArrayList<>();
        for (Map.Entry<String, String> entry : engine.behaviours.entrySet()) {
            if (!entry.getValue().equals(SbConfig.IGNORE)) categories.add(entry.getKey());
        }
        return categories;
    }

    private static void loadSegments(String id, List<Segment> segments) {
        Object current = controller();
        if (current != null && id.equals(tickVideoId) && currentPlaybackOf(current) == tickPlayback) {
            engine.load(segments, videoTimeOf(current));
        } else {
            engine.load(segments, null);
            loadPending = true;
        }
    }

    private static void fetchAndLoad(String id) {
        List<String> categories = categories();
        if (categories.isEmpty()) return;
        String url = apiUrl;
        Context context = Utils.getContext();
        if (!SbApi.connected(context)) {
            if (!offline || !SbOffline.has(context, id)) return;
            Map<String, String> behaviours = engine.behaviours;
            network.execute(() -> {
                List<Segment> segments;
                boolean failed = false;
                try {
                    segments = SbOffline.usable(SbOffline.load(context, id), behaviours, 0L);
                } catch (Exception ex) {
                    segments = Collections.emptyList();
                    failed = true;
                }
                List<Segment> loaded = segments;
                boolean error = failed;
                main.post(() -> {
                    if (!id.equals(videoId)) return;
                    if (error && errorToast) SbUi.toast(s("xsb_connection_error"));
                    loadSegments(id, loaded);
                });
            });
            return;
        }
        boolean refreshOffline = offline;
        network.execute(() -> {
            List<Segment> segments;
            Exception failure = null;
            try {
                segments = SbApi.fetchSegments(id, categories, url, 0L);
            } catch (Exception ex) {
                segments = Collections.emptyList();
                failure = ex;
            }
            if (refreshOffline && !segments.isEmpty() && SbOffline.has(context, id)) {
                try {
                    SbOffline.save(context, id, segments);
                } catch (Exception ignored) {
                }
            }
            List<Segment> loaded = segments;
            Exception error = failure;
            main.post(() -> {
                if (!id.equals(videoId)) return;
                if (error != null && errorToast) SbUi.toast(SbText.connectionError(error));
                loadSegments(id, loaded);
            });
        });
    }

    private static void startVideo(String id) {
        engine.reset();
        videoId = id;
        length = tickLength;
        loadPending = false;
        if (enabled) fetchAndLoad(id);
    }

    // Hooks.

    /**
     * Injected after the player reports the playback time.
     */
    public static void onTick(Object current, Object playback, long unused, long millis) {
        try {
            if (playback == null || !init() || currentPlaybackOf(current) != playback) return;
            if (tickPlayback != playback || tickVideoId == null) {
                tickPlayback = playback;
                Object response = playbackResponseOf(playback);
                tickVideoId = response == null ? null : videoIdOf(response);
                tickLength = response == null ? 0L : videoLengthOf(response);
            }
            String id = tickVideoId;
            if (id == null) return;
            controller = new WeakReference<>(current);
            if (!id.equals(videoId)) startVideo(id);
            if (!enabled) {
                if (!engine.segments().isEmpty()) engine.reset();
                return;
            }
            if (loadPending) {
                loadPending = false;
                engine.load(engine.segments(), millis);
                return;
            }
            engine.tick(millis);
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onTick failure", ex);
        }
    }

    /**
     * Injected at the start of the playback speed setter.
     */
    public static void setPlaybackSpeed(float speed) {
        if (engine != null) engine.speed = Math.max(0.25f, Math.min(4f, speed));
    }

    /**
     * Injected at the start of the time bar draw method.
     */
    public static void drawTimeBar(Object timeBar, Canvas canvas) {
        try {
            if (engine == null || canvas == null) return;
            List<Segment> segments = engine.segments();
            Rect rect = timeBarRect(timeBar);
            if (segments.isEmpty() || length <= 0 || rect == null || rect.width() <= rect.height()) return;
            int inset = rect.height() / 2;
            float left = rect.left + inset;
            float width = (rect.right - inset) - left;
            float centerY = (rect.top + rect.bottom) / 2f;
            float thickness = Math.max(1, rect.height());
            Map<String, Paint> currentPaints = paints;
            for (Segment segment : segments) {
                Paint paint = currentPaints.get(segment.category);
                if (paint == null) continue;
                float start = left + segment.start / (float) length * width;
                float end = Math.max(start + 2, left + segment.end / (float) length * width);
                paint.setStrokeWidth(thickness);
                canvas.drawLine(start, centerY, end, centerY, paint);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock drawTimeBar failure", ex);
        }
    }

    /**
     * Injected where a song is downloaded or downloaded again: saves its segments too.
     */
    public static void onOfflineSave(String id) {
        try {
            if (id == null || id.isEmpty() || !init() || !enabled || !offline) return;
            Context context = Utils.getContext();
            if (!SbApi.connected(context) || SbOffline.has(context, id) || !offlineFetching.add(id)) return;
            List<String> categories = categories();
            String url = apiUrl;
            network.execute(() -> {
                try {
                    if (categories.isEmpty()) return;
                    List<Segment> segments = SbApi.fetchSegments(id, categories, url, 0L);
                    if (!segments.isEmpty()) SbOffline.save(context, id, segments);
                } catch (Exception ignored) {
                } finally {
                    offlineFetching.remove(id);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onOfflineSave failure", ex);
        }
    }

    /**
     * Injected where a download is removed.
     */
    public static void onOfflineRemove(String id) {
        if (id == null) return;
        Context context = Utils.getContext();
        if (context != null) network.execute(() -> SbOffline.delete(context, id));
    }
}
