package app.morphe.extension.shared.xsb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Settings keys, defaults and segment categories of the Xessex SponsorBlock port.
 */
@SuppressWarnings("unused")
public final class SbConfig {
    private SbConfig() {
    }

    public static final String DEFAULT_API_URL = "https://sponsor.ajay.app";

    public static final String UNSUBMITTED = "unsubmitted";
    public static final String SKIP = "skip";
    public static final String SKIP_ONCE = "skip-once";
    public static final String MANUAL = "manual-skip";
    public static final String SEEKBAR = "seekbar-only";
    public static final String IGNORE = "ignore";

    public static final String KEY_PREFIX = "sb_";
    public static final String KEY_COMPACT = "sb_compact_button";
    public static final String KEY_AUTO_HIDE = "sb_auto_hide_button";
    public static final String KEY_BUTTON_SECONDS = "sb_button_seconds";
    public static final String KEY_UNDO_TOAST = "sb_undo_toast";
    public static final String KEY_TOAST_SECONDS = "sb_toast_seconds";
    public static final String KEY_SQUARE = "sb_square_layout";
    public static final String KEY_ERROR_TOAST = "sb_error_toast";
    public static final String KEY_MIN_SECONDS = "sb_min_seconds";
    public static final String KEY_API_URL = "sb_api_url";
    public static final String KEY_LENGTH_WITHOUT_SEGMENTS = "sb_length_without_segments";
    public static final String KEY_CREATE_SEGMENT = "sb_create_segment_button";
    public static final String KEY_ENABLED = "sb_enabled";
    public static final String KEY_USER_ID = "sb_private_user_id";
    public static final String KEY_CREATE_STEP = "sb_create_segment_step";
    public static final String KEY_VOTING_BUTTON = "sb_voting_button";
    public static final String KEY_OFFLINE_SEGMENTS = "sb_offline_segments";
    public static final String KEY_VIP = "vip";
    public static final String KEY_VIP_LAST_CHECK = "vip_last_check";
    public static final String KEY_SEEN_GUIDELINES = "sb_seen_guidelines";
    public static final String KEY_HIDE_EXPORT_WARNING = "sb_hide_export_warning";
    public static final String KEY_TRACK_SKIPS = "sb_track_skip_count";
    public static final String KEY_WHITELIST_TOAST = "sb_toast_whitelisted_channel";
    public static final String KEY_WHITELIST = "sb_channel_whitelist";
    public static final String KEY_SAVED_COUNT = "local_skipped_segments";
    public static final String KEY_SAVED_MILLIS = "local_saved_millis";
    public static final String KEY_PANEL_POSITION = "new_segment_panel_position";

    public static final boolean DEFAULT_VOTING_BUTTON = false;
    public static final boolean DEFAULT_OFFLINE_SEGMENTS = true;
    public static final int DEFAULT_CREATE_STEP = 150;
    public static final String GUIDELINES_URL = "https://wiki.sponsor.ajay.app/w/Guidelines";
    public static final boolean DEFAULT_COMPACT = false;
    public static final boolean DEFAULT_AUTO_HIDE = true;
    public static final int DEFAULT_BUTTON_SECONDS = 4;
    public static final boolean DEFAULT_UNDO_TOAST = true;
    public static final int DEFAULT_TOAST_SECONDS = 4;
    public static final boolean DEFAULT_SQUARE = false;
    public static final boolean DEFAULT_ERROR_TOAST = true;
    public static final String DEFAULT_MIN_SECONDS = "0";
    public static final boolean DEFAULT_LENGTH_WITHOUT_SEGMENTS = false;
    public static final boolean DEFAULT_CREATE_SEGMENT = false;
    public static final boolean DEFAULT_ENABLED = true;
    public static final boolean DEFAULT_TRACK_SKIPS = false;
    public static final boolean DEFAULT_WHITELIST_TOAST = false;
    public static final int USER_ID_MIN_LENGTH = 30;
    public static final long VIP_CHECK_INTERVAL = 3L * 24 * 60 * 60 * 1000;
    public static final int LOCKED_COLOR = 0xFFFFC83D;

    public static final String HIGHLIGHT = "poi_highlight";

    /**
     * Whether this is YouTube Music. The patch for YouTube Music makes this return true.
     */
    public static boolean isMusic() {
        return false;
    }

    public static final List<String> BEHAVIOURS = Collections.unmodifiableList(Arrays.asList(SKIP, SKIP_ONCE, MANUAL, SEEKBAR, IGNORE));
    private static final List<String> BEHAVIOUR_TITLES = Arrays.asList(
            "xsb_behaviour_skip", "xsb_behaviour_skip_once", "xsb_behaviour_manual", "xsb_behaviour_seekbar", "xsb_behaviour_ignore");
    private static final List<String> HIGHLIGHT_BEHAVIOURS = Collections.unmodifiableList(Arrays.asList(SKIP, MANUAL, SEEKBAR, IGNORE));
    public static final List<String> MUSIC_BEHAVIOURS = Collections.unmodifiableList(Arrays.asList(SKIP, SKIP_ONCE, IGNORE));
    private static final List<String> DESKTOP_KEYS = Arrays.asList(SKIP, SKIP_ONCE, MANUAL, SEEKBAR, IGNORE);
    private static final int[] DESKTOP_VALUES = {2, 3, 1, 0, -1};

    public static final class Category {
        public final String key;
        public final String title;
        public final String description;
        public final String defaultBehaviour;
        public final int color;
        public final String[] skipButton;
        public final String[] skipped;

        Category(String key, String title, String description, String defaultBehaviour, int color, String[] skipButton, String[] skipped) {
            this.key = key;
            this.title = title;
            this.description = description;
            this.defaultBehaviour = defaultBehaviour;
            this.color = color;
            this.skipButton = skipButton;
            this.skipped = skipped;
        }

        public String prefKey() {
            return "sb_category_" + key;
        }

        public String colorKey() {
            return "sb_category_" + key + "_color";
        }
    }

    private static String[] same(String value) {
        return new String[]{value, value, value};
    }

    private static Category category(String key, String name, String defaultBehaviour, int color, String[] skipButton, String[] skipped) {
        return new Category(key, "xsb_cat_" + name, "xsb_cat_" + name + "_desc", defaultBehaviour, color, skipButton, skipped);
    }

    public static final Category UNSUBMITTED_CATEGORY = new Category(UNSUBMITTED, "xsb_skip_button_unsubmitted", "xsb_skip_button_unsubmitted",
            SKIP, 0xFFFFFFFF, same("xsb_skip_button_unsubmitted"), same("xsb_skipped_unsubmitted"));

    public static final List<Category> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            category("sponsor", "sponsor", SKIP_ONCE, 0xCC00D400, same("xsb_skip_button_sponsor"), same("xsb_skipped_sponsor")),
            category("selfpromo", "selfpromo", MANUAL, 0xCCFFFF00, same("xsb_skip_button_selfpromo"), same("xsb_skipped_selfpromo")),
            category("interaction", "interaction", MANUAL, 0xCCCC00FF, same("xsb_skip_button_interaction"), same("xsb_skipped_interaction")),
            category(HIGHLIGHT, "highlight", MANUAL, 0xCCFF1684, same("xsb_skip_button_highlight"), same("xsb_skipped_highlight")),
            category("intro", "intro", MANUAL, 0xCC00FFFF,
                    new String[]{"xsb_skip_button_intro_beginning", "xsb_skip_button_intro_middle", "xsb_skip_button_intro_end"},
                    new String[]{"xsb_skipped_intro_beginning", "xsb_skipped_intro_middle", "xsb_skipped_intro_end"}),
            category("outro", "outro", MANUAL, 0xCC0202ED, same("xsb_skip_button_outro"), same("xsb_skipped_outro")),
            category("preview", "preview", IGNORE, 0xCC008FD6,
                    new String[]{"xsb_skip_button_preview_beginning", "xsb_skip_button_preview_middle", "xsb_skip_button_preview_end"},
                    new String[]{"xsb_skipped_preview_beginning", "xsb_skipped_preview_middle", "xsb_skipped_preview_end"}),
            category("hook", "hook", IGNORE, 0xCC395699, same("xsb_skip_button_hook"), same("xsb_skipped_hook")),
            category("filler", "filler", IGNORE, 0xCC7300FF, same("xsb_skip_button_filler"), same("xsb_skipped_filler")),
            category("music_offtopic", "music_offtopic", MANUAL, 0xCCFF9900, same("xsb_skip_button_nomusic"), same("xsb_skipped_nomusic"))
    ));

    public static final List<Category> MUSIC_CATEGORIES;

    static {
        List<Category> music = new ArrayList<>();
        for (Category category : CATEGORIES) if (!category.key.equals(HIGHLIGHT)) music.add(category);
        MUSIC_CATEGORIES = Collections.unmodifiableList(music);
    }

    public static Category categoryOf(String key) {
        if (UNSUBMITTED.equals(key)) return UNSUBMITTED_CATEGORY;
        for (Category category : CATEGORIES) if (category.key.equals(key)) return category;
        return null;
    }

    public static int desktopValue(String behaviour) {
        return DESKTOP_VALUES[DESKTOP_KEYS.indexOf(behaviour)];
    }

    public static String behaviourOfDesktop(int value) {
        for (int i = 0; i < DESKTOP_VALUES.length; i++) if (DESKTOP_VALUES[i] == value) return DESKTOP_KEYS.get(i);
        return null;
    }

    public static String newUserId() {
        StringBuilder id = new StringBuilder();
        for (int i = 0; i < 3; i++) id.append(UUID.randomUUID().toString());
        return id.toString().replace("-", "");
    }

    public static List<String> behavioursFor(Category category) {
        return category.key.equals(HIGHLIGHT) ? HIGHLIGHT_BEHAVIOURS : BEHAVIOURS;
    }

    public static String behaviourTitle(String behaviour) {
        return BEHAVIOUR_TITLES.get(BEHAVIOURS.indexOf(behaviour));
    }

    public static String effectiveBehaviour(Category category, String stored) {
        String value = stored != null ? stored : category.defaultBehaviour;
        return category.key.equals(HIGHLIGHT) && value.equals(SKIP_ONCE) ? SKIP : value;
    }

    public static String musicDefault(Category category) {
        String key = category.key;
        return key.equals("preview") || key.equals("hook") || key.equals("filler") ? IGNORE : SKIP;
    }

    public static String effectiveMusicBehaviour(Category category, String stored) {
        return stored != null && MUSIC_BEHAVIOURS.contains(stored) ? stored : musicDefault(category);
    }

    public static int musicColor(Category category) {
        return category.color | 0xFF000000;
    }

    public static String colorString(int color) {
        return String.format(Locale.US, "#%08X", color);
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    public static String cleanColor(String text) {
        StringBuilder result = new StringBuilder("#");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isHex(c)) result.append(Character.toUpperCase(c));
        }
        return result.length() > 9 ? result.substring(0, 9) : result.toString();
    }

    public static Integer parseColor(String text) {
        if (text.length() != 9 || text.charAt(0) != '#') return null;
        for (int i = 1; i < 9; i++) if (!isHex(text.charAt(i))) return null;
        return (int) Long.parseLong(text.substring(1), 16);
    }

    public static int position(long start, long length) {
        if (length == 0L) return 0;
        float position = start / (float) length;
        return position < 0.25f ? 0 : position < 0.75f ? 1 : 2;
    }
}
