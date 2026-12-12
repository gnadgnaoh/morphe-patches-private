package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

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
 * SponsorBlock for YouTube. The patch calls the hooks below and fills in the bridge methods.
 */
@SuppressWarnings("unused")
public final class YouTubeSponsorBlock {
    private YouTubeSponsorBlock() {
    }

    // Bridges to obfuscated app code. The patch replaces their bodies.

    public static String videoIdOf(Object response) {
        return null;
    }

    public static Object playbackResponseOf(Object playback) {
        return null;
    }

    public static String channelIdOf(Object response) {
        return null;
    }

    public static String channelNameOf(Object response) {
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

    public static long seekbarLength(Object seekbar) {
        return 0L;
    }

    public static Rect seekbarBar(Object seekbar) {
        return null;
    }

    // State.

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService network = Executors.newSingleThreadExecutor();
    private static final Set<String> offlineFetching = ConcurrentHashMap.newKeySet();
    private static SbEngine engine;
    private static SharedPreferences prefs;
    @SuppressWarnings("FieldCanBeLocal")
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;

    private static volatile boolean compact = SbConfig.DEFAULT_COMPACT;
    private static volatile int toastSeconds = SbConfig.DEFAULT_TOAST_SECONDS;
    private static volatile boolean square = SbConfig.DEFAULT_SQUARE;
    private static volatile boolean errorToast = SbConfig.DEFAULT_ERROR_TOAST;
    private static volatile long minMillis;
    private static volatile String apiUrl = SbConfig.DEFAULT_API_URL;
    private static volatile String playerType;
    private static volatile boolean ignored = true;
    private static volatile Map<String, Paint> paints = Collections.emptyMap();
    private static volatile boolean lengthWithoutSegments = SbConfig.DEFAULT_LENGTH_WITHOUT_SEGMENTS;
    private static List<Segment> lengthSegments;
    private static long lengthValue;
    private static String lengthSuffix;
    private static volatile boolean createSegment = SbConfig.DEFAULT_CREATE_SEGMENT;
    private static volatile int step = SbConfig.DEFAULT_CREATE_STEP;
    private static volatile String userId = "";
    private static volatile boolean enabled = SbConfig.DEFAULT_ENABLED;
    private static volatile boolean trackSkips = SbConfig.DEFAULT_TRACK_SKIPS;
    private static volatile boolean whitelistToast = SbConfig.DEFAULT_WHITELIST_TOAST;
    private static volatile boolean votingButton = SbConfig.DEFAULT_VOTING_BUTTON;
    private static volatile boolean offline = SbConfig.DEFAULT_OFFLINE_SEGMENTS;

    private static Object tickResponse;
    private static String channelId;
    private static String channelName;
    private static String videoId;
    private static Object tickPlayback;
    private static String tickVideoId;
    private static boolean loadPending;
    private static Segment highlight;
    private static WeakReference<Object> controller;
    private static Canvas drawCanvas;
    private static Object drawSeekbar;
    private static WeakReference<Object> seekbar;
    private static float highlightWidth;

    private static SbControlButton createButton;
    private static SbControlButton voteButton;

    private static final class TextCache {
        Segment segment;
        boolean compact;
        int position = -1;
        String text = "";
    }

    private static final TextCache[] textCaches = {new TextCache(), new TextCache()};

    private static void readSettings(SharedPreferences prefs) {
        Map<String, String> behaviours = new HashMap<>();
        Map<String, Paint> newPaints = new HashMap<>();
        for (SbConfig.Category category : SbConfig.CATEGORIES) {
            behaviours.put(category.key, SbConfig.effectiveBehaviour(category, prefs.getString(category.prefKey(), null)));
            Paint paint = new Paint();
            paint.setColor(prefs.getInt(category.colorKey(), category.color));
            newPaints.put(category.key, paint);
        }
        Paint unsubmitted = new Paint();
        unsubmitted.setColor(SbConfig.UNSUBMITTED_CATEGORY.color);
        newPaints.put(SbConfig.UNSUBMITTED, unsubmitted);
        engine.behaviours = behaviours;
        paints = newPaints;
        engine.autoHide = prefs.getBoolean(SbConfig.KEY_AUTO_HIDE, SbConfig.DEFAULT_AUTO_HIDE);
        engine.autoHideMillis = prefs.getInt(SbConfig.KEY_BUTTON_SECONDS, SbConfig.DEFAULT_BUTTON_SECONDS) * 1000L;
        engine.toastOnSkip = prefs.getBoolean(SbConfig.KEY_UNDO_TOAST, SbConfig.DEFAULT_UNDO_TOAST);
        compact = prefs.getBoolean(SbConfig.KEY_COMPACT, SbConfig.DEFAULT_COMPACT);
        createSegment = prefs.getBoolean(SbConfig.KEY_CREATE_SEGMENT, SbConfig.DEFAULT_CREATE_SEGMENT);
        enabled = prefs.getBoolean(SbConfig.KEY_ENABLED, SbConfig.DEFAULT_ENABLED);
        trackSkips = prefs.getBoolean(SbConfig.KEY_TRACK_SKIPS, SbConfig.DEFAULT_TRACK_SKIPS);
        whitelistToast = prefs.getBoolean(SbConfig.KEY_WHITELIST_TOAST, SbConfig.DEFAULT_WHITELIST_TOAST);
        lengthWithoutSegments = prefs.getBoolean(SbConfig.KEY_LENGTH_WITHOUT_SEGMENTS, SbConfig.DEFAULT_LENGTH_WITHOUT_SEGMENTS);
        toastSeconds = prefs.getInt(SbConfig.KEY_TOAST_SECONDS, SbConfig.DEFAULT_TOAST_SECONDS);
        square = prefs.getBoolean(SbConfig.KEY_SQUARE, SbConfig.DEFAULT_SQUARE);
        errorToast = prefs.getBoolean(SbConfig.KEY_ERROR_TOAST, SbConfig.DEFAULT_ERROR_TOAST);
        minMillis = SbPrefs.minMillis(prefs);
        apiUrl = SbPrefs.apiUrl(prefs);
        step = prefs.getInt(SbConfig.KEY_CREATE_STEP, SbConfig.DEFAULT_CREATE_STEP);
        userId = SbPrefs.userId(prefs);
        votingButton = prefs.getBoolean(SbConfig.KEY_VOTING_BUTTON, SbConfig.DEFAULT_VOTING_BUTTON);
        offline = prefs.getBoolean(SbConfig.KEY_OFFLINE_SEGMENTS, SbConfig.DEFAULT_OFFLINE_SEGMENTS);
    }

    private static boolean init() {
        if (engine != null) return true;
        if (Utils.getContext() == null) return false;
        engine = new SbEngine(host);
        prefs = SbPrefs.get();
        readSettings(prefs);
        listener = (changed, key) -> {
            if (key == null || key.startsWith(SbConfig.KEY_PREFIX)) {
                readSettings(changed);
                if (!enabled || !createSegment) main.post(SbPanel::hide);
            }
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
        highlightWidth = 7 * Resources.getSystem().getDisplayMetrics().density;
        SbOverlay.onClick = segment -> engine.click(segment);
        SbPanel.host = createHost;
        SbPanel.network = network;
        SbPanel.onVisibilityChanged = YouTubeSponsorBlock::refreshViews;
        createButton = new SbControlButton("xsb_logo",
                () -> enabled && createSegment && !ignored,
                view -> SbPanel.toggle(canShowViews(), square),
                view -> SbWhitelistDialog.show(view.getContext(), channelId, channelName));
        voteButton = new SbControlButton("xsb_voting",
                () -> enabled && votingButton && !ignored && hasSubmittedSegments(),
                view -> SbVoteFlow.open(view.getContext()),
                null);
        return true;
    }

    private static boolean hasSubmittedSegments() {
        for (Segment segment : engine.segments()) if (!segment.category.equals(SbConfig.UNSUBMITTED)) return true;
        return false;
    }

    private static Object controller() {
        return controller == null ? null : controller.get();
    }

    private static long videoLength() {
        Object view = seekbar == null ? null : seekbar.get();
        return view == null ? 0L : seekbarLength(view);
    }

    private static String buttonText(Segment segment) {
        boolean isHighlight = segment.category.equals(SbConfig.HIGHLIGHT);
        boolean compactNow = compact;
        int position = compactNow ? 0 : SbConfig.position(segment.start, videoLength());
        TextCache cache = textCaches[isHighlight ? 1 : 0];
        if (cache.segment == segment && cache.compact == compactNow && cache.position == position && !cache.text.isEmpty()) return cache.text;
        String result;
        if (compactNow) {
            result = s(isHighlight ? "xsb_skip_button_compact_highlight" : "xsb_skip_button_compact");
        } else {
            SbConfig.Category category = SbConfig.categoryOf(segment.category);
            result = category == null ? "" : s(category.skipButton[position]);
        }
        cache.segment = segment;
        cache.compact = compactNow;
        cache.position = position;
        cache.text = result;
        return result;
    }

    private static String skippedText(Segment segment) {
        SbConfig.Category category = SbConfig.categoryOf(segment.category);
        return category == null ? "" : s(category.skipped[SbConfig.position(segment.start, videoLength())]);
    }

    private static boolean canShowViews() {
        String type = playerType;
        return "WATCH_WHILE_MAXIMIZED".equals(type) || "WATCH_WHILE_FULLSCREEN".equals(type);
    }

    private static long seekTarget(long end) {
        long length = videoLength();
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
        public void showButton(Segment segment) {
            if (canShowViews()) SbOverlay.show(false, segment, buttonText(segment), square);
            else SbOverlay.setText(false, segment, buttonText(segment));
        }

        @Override
        public void setButtonSegment(Segment segment) {
            SbOverlay.setText(false, segment, buttonText(segment));
        }

        @Override
        public void hideButton() {
            SbOverlay.hide(false);
        }

        @Override
        public void showHighlight(Segment segment) {
            highlight = segment;
            if (canShowViews() && !SbPanel.visible) SbOverlay.show(true, segment, buttonText(segment), square);
            else SbOverlay.hide(true);
        }

        @Override
        public void hideHighlight() {
            highlight = null;
            SbOverlay.hide(true);
        }

        @Override
        public void recordSkip(Segment segment) {
            SbPrefs.addSaved(segment.length());
            if (!trackSkips) return;
            String url = apiUrl;
            String uuid = segment.uuid;
            network.execute(() -> {
                try {
                    SbApi.sendViewed(url, uuid);
                } catch (Exception ignored) {
                }
            });
        }

        @Override
        public void previewed() {
            SbPanel.draft.previewed = true;
        }

        @Override
        public void toast(Segment segment, SbRange undo) {
            String type = playerType;
            if ("WATCH_WHILE_PICTURE_IN_PICTURE".equals(type) || "INLINE_MINIMAL".equals(type) || ignored) return;
            String message = segment != null ? skippedText(segment) : s("xsb_skipped_multiple_segments");
            SbOverlay.showToast(message, toastSeconds, () -> engine.undoSkip(undo));
        }
    };

    private static final SbCreateHost createHost = new SbCreateHost() {
        @Override
        public long time() {
            return host.videoTime();
        }

        @Override
        public long length() {
            return videoLength();
        }

        @Override
        public void seekTo(long target) {
            Object current = controller();
            if (current != null) YouTubeSponsorBlock.seekTo(current, Math.max(0L, target));
        }

        @Override
        public String videoId() {
            return videoId;
        }

        @Override
        public void preview(long start, long end) {
            engine.addUnsubmitted(start, end);
        }

        @Override
        public void clearPreview() {
            engine.removeUnsubmitted();
        }

        @Override
        public void reload(String id) {
            if (id.equals(videoId) && enabled && !SbWhitelist.contains(channelId)) fetchAndLoad(id);
        }

        @Override
        public String apiUrl() {
            return apiUrl;
        }

        @Override
        public String userId() {
            return userId;
        }

        @Override
        public int step() {
            return step;
        }

        @Override
        public List<Segment> votableSegments() {
            return engine.segments();
        }

        @Override
        public boolean isVip() {
            return prefs.getBoolean(SbConfig.KEY_VIP, false);
        }

        @Override
        public String behaviour(String category) {
            return engine.behaviours.get(category);
        }

        @Override
        public int color(String category) {
            Paint paint = paints.get(category);
            return paint == null ? 0 : paint.getColor();
        }
    };

    private static void refreshViews() {
        SbOverlay.fullscreen = "WATCH_WHILE_FULLSCREEN".equals(playerType);
        SbPanel.square = square;
        SbPanel.sync(canShowViews(), square);
        if (!canShowViews()) {
            SbOverlay.hide(false);
            SbOverlay.hide(true);
            return;
        }
        Segment segment = engine.forceShowSegment();
        if (segment != null) SbOverlay.show(false, segment, buttonText(segment), square);
        else SbOverlay.hide(false);
        Segment target = highlight;
        if (target != null && !SbPanel.visible) SbOverlay.show(true, target, buttonText(target), square);
        else SbOverlay.hide(true);
        SbOverlay.placeAll();
    }

    private static void vipCheck() {
        String id = userId;
        if (!votingButton || id.length() < SbConfig.USER_ID_MIN_LENGTH) return;
        if (!SbApi.vipCheckDue(System.currentTimeMillis(), prefs.getLong(SbConfig.KEY_VIP_LAST_CHECK, 0L))) return;
        prefs.edit().putLong(SbConfig.KEY_VIP_LAST_CHECK, System.currentTimeMillis()).apply();
        String url = apiUrl;
        network.execute(() -> {
            Boolean vip;
            try {
                vip = SbApi.checkVip(url, id);
            } catch (Exception ex) {
                vip = null;
            }
            Boolean result = vip;
            main.post(() -> {
                if (result == null) prefs.edit().remove(SbConfig.KEY_VIP_LAST_CHECK).apply();
                else prefs.edit().putBoolean(SbConfig.KEY_VIP, result).apply();
            });
        });
    }

    private static void loadSegments(String id, List<Segment> segments) {
        Object current = controller();
        if (current != null && !ignored && id.equals(tickVideoId) && currentPlaybackOf(current) == tickPlayback) {
            engine.load(segments, videoTimeOf(current));
        } else {
            engine.load(segments, null);
            loadPending = true;
        }
    }

    private static List<String> categories() {
        List<String> categories = new ArrayList<>();
        for (Map.Entry<String, String> entry : engine.behaviours.entrySet()) {
            if (!entry.getValue().equals(SbConfig.IGNORE)) categories.add(entry.getKey());
        }
        return categories;
    }

    private static void errorToast(String message) {
        Context context = SbOverlay.context();
        if (context != null) SbUi.toast(context, message, false);
    }

    private static void fetchAndLoad(String id) {
        List<String> categories = categories();
        if (categories.isEmpty()) return;
        String url = apiUrl;
        long min = minMillis;
        Context context = Utils.getContext();
        if (!SbApi.connected(context)) {
            if (!offline || !SbOffline.has(context, id)) return;
            Map<String, String> behaviours = engine.behaviours;
            network.execute(() -> {
                List<Segment> segments;
                boolean failed = false;
                try {
                    segments = SbOffline.usable(SbOffline.load(context, id), behaviours, min);
                } catch (Exception ex) {
                    segments = Collections.emptyList();
                    failed = true;
                }
                List<Segment> loaded = segments;
                boolean error = failed;
                main.post(() -> {
                    if (!id.equals(videoId) || SbWhitelist.contains(channelId)) return;
                    if (error && errorToast) errorToast(s("xsb_connection_error"));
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
                segments = SbApi.fetchSegments(id, categories, url, min);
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
                if (!id.equals(videoId) || SbWhitelist.contains(channelId)) return;
                if (error != null && errorToast) errorToast(SbText.connectionError(error));
                loadSegments(id, loaded);
            });
        });
        vipCheck();
    }

    private static void startVideo(String id, Object response) {
        engine.reset();
        SbPanel.draft.clear();
        SbPanel.hide();
        SbOverlay.hideToast();
        videoId = id;
        loadPending = false;
        channelId = response == null ? null : channelIdOf(response);
        channelName = response == null ? null : channelNameOf(response);
        if (!enabled) return;
        if (SbWhitelist.contains(channelId)) {
            if (whitelistToast) errorToast(s("xsb_whitelisted_toast"));
            return;
        }
        fetchAndLoad(id);
    }

    private static void onTime(Object current, Object playback, long millis) {
        if (tickPlayback != playback || tickVideoId == null) {
            tickPlayback = playback;
            tickResponse = playbackResponseOf(playback);
            tickVideoId = tickResponse == null ? null : videoIdOf(tickResponse);
        }
        String id = tickVideoId;
        if (id == null) return;
        controller = new WeakReference<>(current);
        if (!id.equals(videoId)) startVideo(id, tickResponse);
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
    }

    // Hooks.

    /**
     * Injected after the player reports the playback time.
     */
    public static void onTick(Object current, Object playback, long unused, long millis) {
        try {
            if (!init() || ignored || playback == null || currentPlaybackOf(current) != playback) return;
            onTime(current, playback, millis);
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
     * Injected when a new video starts loading.
     */
    public static void onVideoResponse(Object response) {
        try {
            if (response == null || !init()) return;
            String id = videoIdOf(response);
            if (id == null) return;
            main.post(() -> {
                if (id.equals(videoId) || ignored) return;
                startVideo(id, response);
            });
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onVideoResponse failure", ex);
        }
    }

    /**
     * Injected at the start of the seek bar draw method.
     */
    public static void seekbarDrawStart(Object view, Canvas canvas) {
        if (ignored || engine == null) {
            drawCanvas = null;
            drawSeekbar = null;
            return;
        }
        drawCanvas = canvas;
        drawSeekbar = view;
    }

    /**
     * Injected at the end of the seek bar draw method.
     */
    public static void seekbarDrawEnd() {
        drawCanvas = null;
        drawSeekbar = null;
    }

    /**
     * Injected after the seek bar computed the vertical center of its thumb, which it does while drawing.
     */
    public static void onThumbY(Object view, float centerY) {
        try {
            if (engine == null) return;
            if (view != null && !ignored && (seekbar == null || seekbar.get() != view)) seekbar = new WeakReference<>(view);
            Canvas canvas = drawCanvas;
            if (canvas == null || view == null || view != drawSeekbar) return;
            drawCanvas = null;
            drawSegments(canvas, view, centerY);
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onThumbY failure", ex);
        }
    }

    private static void drawSegments(Canvas canvas, Object view, float centerY) {
        List<Segment> segments = engine.segments();
        if (segments.isEmpty()) return;
        long length = seekbarLength(view);
        if (length <= 0) return;
        Rect bar = seekbarBar(view);
        if (bar == null) return;
        int thickness = bar.height();
        float top = centerY - (thickness - thickness / 2);
        float bottom = centerY + thickness / 2f;
        float scale = (bar.right - bar.left) / (float) length;
        Map<String, Paint> currentPaints = paints;
        for (Segment segment : segments) {
            Paint paint = currentPaints.get(segment.category);
            if (paint == null) continue;
            float left = bar.left + segment.start * scale;
            float right = segment.category.equals(SbConfig.HIGHLIGHT) ? left + highlightWidth : bar.left + segment.end * scale;
            canvas.drawRect(left, top, right, bottom, paint);
        }
    }

    /**
     * Injected at the start of the player type setter of the player view.
     */
    public static void onPlayerType(View view, Object type) {
        try {
            if (!init()) return;
            String name = type instanceof Enum ? ((Enum<?>) type).name() : null;
            ignored = name == null || name.equals("NONE") || name.equals("HIDDEN") || name.equals("WATCH_WHILE_SLIDING_MINIMIZED_DISMISSED");
            playerType = name;
            if (view != null) SbOverlay.setPlayer(view);
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onPlayerType failure", ex);
        }
    }

    /**
     * Injected at the end of the player type setter.
     */
    public static void afterPlayerType() {
        try {
            if (engine != null) refreshViews();
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock afterPlayerType failure", ex);
        }
    }

    /**
     * Injected after the player controls are inflated.
     */
    public static void onControlsInflated(View controls) {
        try {
            if (controls == null || !init()) return;
            int deeplink = SbControlButton.id(controls.getContext(), "id", "music_app_deeplink_button");
            if (createButton.attach(controls, deeplink)) voteButton.attach(controls, createButton.buttonId());
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onControlsInflated failure", ex);
        }
    }

    /**
     * Injected at the start of the method that shows the video length.
     */
    public static CharSequence totalTime(CharSequence total) {
        try {
            if (!lengthWithoutSegments || ignored || engine == null || total == null || total.length() == 0) return total;
            List<Segment> segments = engine.segments();
            long length = videoLength();
            if (lengthSegments != segments || lengthValue != length) {
                lengthSegments = segments;
                lengthValue = length;
                lengthSuffix = SbText.lengthWithoutSegments(segments, length);
            }
            String suffix = lengthSuffix;
            return suffix == null ? total : "‭" + total + suffix;
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock totalTime failure", ex);
            return total;
        }
    }

    private static String offlineActionId;

    /**
     * Injected at the start of the download action handler, before {@link #onOfflineAction(Object)}.
     */
    public static void setOfflineActionId(String id) {
        offlineActionId = id;
    }

    /**
     * Deletes the saved segments when a download is removed.
     */
    public static void onOfflineAction(Object action) {
        String id = offlineActionId;
        offlineActionId = null;
        if (id == null || !(action instanceof Enum) || !((Enum<?>) action).name().equals("ACTION_REMOVE")) return;
        Context context = Utils.getContext();
        network.execute(() -> SbOffline.delete(context, id));
    }

    /**
     * Injected where a video is queued for download: saves its segments too.
     */
    public static void onOfflineQueue(String id) {
        try {
            if (id == null || !init() || !enabled || !offline) return;
            Context context = Utils.getContext();
            if (!SbApi.connected(context) || SbOffline.has(context, id) || !offlineFetching.add(id)) return;
            List<String> categories = categories();
            String url = apiUrl;
            long min = minMillis;
            network.execute(() -> {
                try {
                    if (categories.isEmpty()) return;
                    List<Segment> segments = SbApi.fetchSegments(id, categories, url, min);
                    if (!segments.isEmpty()) SbOffline.save(context, id, segments);
                } catch (Exception ignored) {
                } finally {
                    offlineFetching.remove(id);
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "SponsorBlock onOfflineQueue failure", ex);
        }
    }
}
