package app.morphe.extension.music.settings;

import static java.lang.Boolean.FALSE;
import static app.morphe.extension.shared.settings.Setting.parent;
import static app.morphe.extension.shared.settings.Setting.parentNot;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.EnumSetting;
import app.morphe.extension.shared.settings.IntegerSetting;
import app.morphe.extension.shared.settings.SharedYouTubeSettings;
import app.morphe.extension.shared.spoof.ClientType;

@SuppressWarnings("unused")
public class Settings extends SharedYouTubeSettings {

    // Ads

    // Feed

    // General

    // General (Layout)

    // Custom filter

    // Navigation bar

    // Toolbar

    // Playlist tags

    // Settings menu filter

    // Miscellaneous
    public static final EnumSetting<ClientType> SPOOF_VIDEO_STREAMS_CLIENT_TYPE = new EnumSetting<>("morphe_spoof_video_streams_client_type", ClientType.TV_SABR, true, parent(SPOOF_VIDEO_STREAMS));

    // Gradient effects

    // Player

    public static final BooleanSetting HIDE_REPEAT_BUTTON = new BooleanSetting("morphe_music_hide_repeat_button", FALSE, true);
    public static final BooleanSetting REMEMBER_REPEAT_STATE = new BooleanSetting("morphe_music_remember_repeat_state", FALSE, true, parentNot(HIDE_REPEAT_BUTTON));

    // Action buttons

    // Comments

    // Smart loudness control

    public static final IntegerSetting SMART_LOUDNESS_MAX_GAIN = new IntegerSetting("morphe_music_smart_loudness_max_gain", 3);
    public static final BooleanSetting SMART_LOUDNESS_AUTO_LIMIT = new BooleanSetting("morphe_music_smart_loudness_auto_limit", FALSE);
    public static final IntegerSetting SMART_LOUDNESS_SONG_BOOST = new IntegerSetting("morphe_music_smart_loudness_song_boost", 0);

    // Crossfade

    // Downloads

    // Flyout menu

    // Jam queue sharing

    // Miniplayer

    // SoundProof

    // Scrobbling

    // SponsorBlock

    // Smart downloads

    // Video

    // Migration

    static {
        if (!SPOOF_APP_VERSION_TARGET.isSetToDefault() &&
                SPOOF_APP_VERSION_TARGET.get().compareTo(SPOOF_APP_VERSION_TARGET.defaultValue) < 0) {
            Logger.printInfo(() -> "Resetting spoof app version");
            SPOOF_APP_VERSION_TARGET.resetToDefault();
        }

    }

}
