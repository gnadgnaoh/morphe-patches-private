package app.morphe.extension.shared.settings;

import static app.morphe.extension.shared.settings.Setting.ImportExport;
import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;
import static app.morphe.extension.shared.settings.Setting.parent;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.patches.BaseAppRefreshRatePatch.AppRefreshType;
import app.morphe.extension.shared.patches.BaseAppRefreshRatePatch.RefreshRateType;
import app.morphe.extension.shared.patches.DownloadMode;

/**
 * Settings shared by YouTube and YouTube Music.
 * <p>
 * To ensure this class is loaded when the UI is created, app specific setting bundles should extend
 * or reference this class.
 */
public class SharedYouTubeSettings extends BaseSettings {

    public static final BooleanSetting SETTINGS_INITIALIZED = new BooleanSetting("morphe_settings_initialized", FALSE, false, ImportExport.EXCLUDE);

    // Network proxy

    // Ads

    // Media notification controls

    // Theme

    public static final BooleanSetting THEME_LAST_USED_DARK_MODE = new BooleanSetting("morphe_theme_last_used_dark_mode", Utils.isDarkModeEnabled(), false, ImportExport.EXCLUDE);

    // Custom branding

    // Miscellaneous

    // Video quality

    // PoToken provider
    // On by default: the app gets no token that YouTube accepts without a provider.
    public static final BooleanSetting EXTERNAL_POTOKEN_PROVIDER = new BooleanSetting("morphe_external_potoken_provider", TRUE, true, "morphe_external_potoken_provider_user_dialog_message");
    // YouTube only. YouTube Music always uses PotHelper.
    public static final BooleanSetting EXTERNAL_POTOKEN_PROVIDER_PREFER_POTHELPER = new BooleanSetting("morphe_external_potoken_provider_prefer_pothelper", FALSE, true, parent(EXTERNAL_POTOKEN_PROVIDER));

    // Downloads
    public static final EnumSetting<DownloadMode> DOWNLOAD_MODE = new EnumSetting<>("morphe_download_mode", DownloadMode.IN_APP);
    // YouTube only.

    // YouTube Music only.

    // Language of the audio track in-app downloads save, such as "ru". Empty saves the default track.

    // YouTube only saves videos in the app with these download modes.
    // YouTube Music also saves songs with smart downloads, with any download mode.

    // Choices last picked in the dialog of the Export to documents download mode.
    // A quality of 0 is audio only, which YouTube Music picks at first.

    // Language of the dubbed audio track picked last, such as "es". Empty picks the original track.

    // Spoof app version
    public static final BooleanSetting SPOOF_APP_VERSION = new BooleanSetting("morphe_spoof_app_version", FALSE, true, "morphe_spoof_app_version_user_dialog_message");
    public static final StringSetting SPOOF_APP_VERSION_TARGET = new StringSetting("morphe_spoof_app_version_target", getDefaultSpoofAppVersionTarget(), true, parent(SPOOF_APP_VERSION));

    public static final StringSetting APP_REFRESH_RATE = new StringSetting("morphe_app_refresh_rate", "DEFAULT", true);
    public static final EnumSetting<AppRefreshType> APP_REFRESH_RATE_TYPE = new EnumSetting<>("morphe_app_refresh_rate_type", AppRefreshType.ALWAYS, true, new RefreshRateType());

    // Glass menus

    // Custom font

    // Return YouTube Dislike

    public static final LongSetting GMS_CORE_UPDATE_DIALOG_LAST_SHOWN = new LongSetting("morphe_gms_core_update_dialog_last_shown", 0L, false, ImportExport.EXCLUDE);
    public static final StringSetting GMS_CORE_IGNORED_CONFLICTS = new StringSetting("morphe_gms_core_conflict_dialog_ignored", "", false, ImportExport.EXCLUDE);

    // Discord Rich Presence

    // YouTube Music only.

    // Migration

    // Discord Rich Presence settings of YouTube Music, before the patch was shared.

    static {

        // TODO: Eventually remove these migrations

        // The styles of the original animation used to play the Morphe animation of an icon that has
        // one, and now always play the original animation. The Morphe styles play the Morphe animation.

    }

    @SuppressWarnings("SameReturnValue")
    private static String getDefaultSpoofAppVersionTarget() {
        return ""; // Modified during patching.
    }
}
