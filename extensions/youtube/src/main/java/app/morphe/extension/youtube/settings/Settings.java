package app.morphe.extension.youtube.settings;

import static java.lang.Boolean.FALSE;
import static app.morphe.extension.shared.settings.Setting.parent;
import static app.morphe.extension.shared.settings.Setting.parentNot;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.EnumSetting;
import app.morphe.extension.shared.settings.IntegerSetting;
import app.morphe.extension.shared.settings.SharedYouTubeSettings;
import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.spoof.ClientType;
import app.morphe.extension.youtube.patches.CustomSeekbarThumbPatch.ThumbScaleType;
import app.morphe.extension.youtube.patches.DisableVideoCodecsPatch;
import app.morphe.extension.youtube.patches.DisableVideoCodecsPatch.VideoCodec;
import app.morphe.extension.youtube.patches.VersionCheckPatch;
import app.morphe.extension.youtube.patches.spoof.SpoofVideoStreamsPatch.SpoofClientAv1Availability;

@SuppressWarnings("unused")
public class Settings extends SharedYouTubeSettings {
    // Ads

    // DeArrow

    // Feed

    // AiSList (Feed)

    // Channel page (Feed)

    // Daily video limit (Feed)

    // Watched video filter

    // Duration filter (Feed)

    // Explore menu (Feed)

    // Filter bar (Feed)

    // Keyword filter (Feed)

    // Mark as watched (Feed)

    // Post buttons (Feed)

    // View count filter (Feed)

    // General (Layout)

    public static final BooleanSetting RESTORE_OLD_SETTINGS_MENUS = new BooleanSetting("morphe_restore_old_settings_menus", FALSE, true);
    public static final BooleanSetting NATIVE_SNACKBAR = new BooleanSetting("morphe_native_snackbar", FALSE);

    // Custom filter (General)

    // Post history

    // Ghost mode (General)

    // Navigation buttons (General)

    // The glass navigation bar sets the spacing of its buttons.

    // Return YouTube Username (General)

    // Series tracking (General). Consent is account-bound and excluded from settings import/export.
    public static final BooleanSetting SERIES_TRACKER = new BooleanSetting("morphe_series_tracker", FALSE, true);
    public static final IntegerSetting SERIES_TRACKER_COMPLETION_PERCENT = new IntegerSetting("morphe_series_tracker_completion_percent", 92, parent(SERIES_TRACKER));
    public static final IntegerSetting SERIES_TRACKER_COMPLETION_SECONDS = new IntegerSetting("morphe_series_tracker_completion_seconds", 30, parent(SERIES_TRACKER));

    // Settings menu filter (General)

    // Snackbar (General)
    public static final BooleanSetting HIDE_SNACKBAR = new BooleanSetting("morphe_hide_snackbar", FALSE, true);

    // Toolbar (General)

    // Miscellaneous

    // Spoof video streams (Miscellaneous)
    public static final EnumSetting<ClientType> SPOOF_VIDEO_STREAMS_CLIENT_TYPE = new EnumSetting<>("morphe_spoof_video_streams_client_type", ClientType.TV_SABR, true, parent(SPOOF_VIDEO_STREAMS));
    public static final BooleanSetting SPOOF_VIDEO_STREAMS_AV1 = new BooleanSetting("morphe_spoof_video_streams_av1", FALSE, true,
            "morphe_spoof_video_streams_av1_user_dialog_message", new SpoofClientAv1Availability());

    // Player

    // Action buttons (Player)

    // Ambient mode (Player)

    // Captions (Player)

    // Retain the old key for settings backups. Its dp value cannot be mapped to a viewport percentage.

    // -1 resolves against the presence of the old key, including settings restored from backups.

    // Casting (Player)

    // Comments (Player)

    // Disable fullscreen gestures (Player)

    // Disable haptic feedback (Player)

    // Downloads (Player)

    // Hold gesture (Player)

    // Live chat (Player)

    // Live chat translation (Player)

    // Loop count (Player)

    // Miniplayer (Player)

    // Niconico comments (Player)

    // Overlay buttons (Player)

    // Picture-in-picture actions (Player)

    // Player flyout menu (Player)

    // Video description (Player)

    // Return YouTube Dislike
    // ReturnYoutubeDislike settings are declared in SharedYouTubeSettings, since they are shared with YouTube Music.

    // Seekbar

    public static final BooleanSetting CUSTOM_SEEKBAR_THUMB = new BooleanSetting("morphe_custom_seekbar_thumb", FALSE);
    public static final StringSetting CUSTOM_SEEKBAR_THUMB_FILE = new StringSetting("morphe_custom_seekbar_thumb_file", "", parent(CUSTOM_SEEKBAR_THUMB));
    public static final EnumSetting<ThumbScaleType> CUSTOM_SEEKBAR_THUMB_SCALE_TYPE = new EnumSetting<>("morphe_custom_seekbar_thumb_scale_type", ThumbScaleType.FIT_SEEKBAR, parent(CUSTOM_SEEKBAR_THUMB));

    // Shorts

    // -2.0f is YouTube's "auto" entry and disables the Shorts override.

    // Shorts player (Shorts)

    // SponsorBlock

    // Dummy setting. Category is not exposed in the UI nor does it ever change.

    // Swipe controls

    // Video

    public static final BooleanSetting DISABLE_HDR_VIDEO = new BooleanSetting("morphe_disable_hdr_video", FALSE);
    public static final BooleanSetting FORCE_HDR_VIDEO = new BooleanSetting("morphe_force_hdr_video", FALSE, true, "morphe_force_hdr_video_user_dialog_message", parentNot(DISABLE_HDR_VIDEO));
    public static final EnumSetting<VideoCodec> VIDEO_CODEC = new EnumSetting<>("morphe_video_codec", DisableVideoCodecsPatch.getDefaultVideoCodec(), true, "morphe_video_codec_user_dialog_message");

    // Playback speed (Video)

    // Video quality (Video)

    // Voice over translation (Video)
    public static final BooleanSetting VOT_ENABLED = new BooleanSetting("morphe_vot_enabled", FALSE, true);
    public static final StringSetting VOT_TTS_VOICE_TYPE = new StringSetting("morphe_vot_tts_voice_type", "auto", parent(VOT_ENABLED));

    // Migration

    // Unified SponsorBlock keys under the morphe_sb_* namespace (previously raw sb_*).

    static {

        // Each old key has its own native-width sentinel. Only migrate explicit limits.

        // The setting hid both buttons before it was split.

        // The setting hid the posts of the Home and Subscriptions feeds before it was split, and never of channels.

        // Alternative thumbnails was renamed to DeArrow.

        // SponsorBlock key namespace unification (sb_* -> morphe_sb_*).

        // Premium-style queue was a switch under the Morphe queue.

        // "Override feed flyout queue button" was a switch of the Morphe queue. Turned off,
        // the stock queue buttons kept YouTube's queue, which is now the Default queue type.

        // The positions of the Search, Watch later and Settings buttons were indexes in the list of
        // the classic navigation bar, and the buttons were added from the lowest position.

        // The position of the toolbar Settings button was its index in the toolbar buttons that are shown.
        // The ids are the ones of the toolbar of the phone layout.

        // The native queue requires 21.16+.

        // 20.37+ YT removed parts of the code for the legacy tablet miniplayer.
        // This check must remain until the Tablet type is eventually removed.

        // 21.29+ YT removed all miniplayer types, except modern_4 and what is rebuilt on top of it.

        // 21.30+ causes many problems including app crashes
        if (VersionCheckPatch.IS_21_30_OR_GREATER && !RESTORE_OLD_SETTINGS_MENUS.isSetToDefault()) {
            RESTORE_OLD_SETTINGS_MENUS.resetToDefault();
        }

        // 21.36+ has many visual glitches and problems with old thin player icons

        // The glow startup animation requires 21.39+, and Morphe Glow requires 21.30+.

        // The Android XR and visionOS AV1 clients are not selectable in the settings and are selected by spoof stream patch if needed.
        ClientType client = SPOOF_VIDEO_STREAMS_CLIENT_TYPE.get();
        if (client == ClientType.ANDROID_XR_SABR || client == ClientType.ANDROID_XR_DASH
                || client == ClientType.ANDROID_XR_EXPERIMENTAL
                || client == ClientType.VISIONOS_1_03 || client == ClientType.VISIONOS_1_06_AV1) {
            SPOOF_VIDEO_STREAMS_CLIENT_TYPE.resetToDefault();
        }

        // Must run before any code reads a SegmentCategory setting.

    }

}
