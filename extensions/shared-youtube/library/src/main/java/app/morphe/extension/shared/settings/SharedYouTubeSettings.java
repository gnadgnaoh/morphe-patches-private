package app.morphe.extension.shared.settings;

import static app.morphe.extension.shared.settings.Setting.ImportExport;
import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;
import static app.morphe.extension.shared.settings.Setting.parent;

import app.morphe.extension.shared.Utils;

/**
 * Settings shared by YouTube and YouTube Music.
 * <p>
 * To ensure this class is loaded when the UI is created, app specific setting bundles should extend
 * or reference this class.
 */
public class SharedYouTubeSettings extends BaseSettings {

    public static final BooleanSetting SETTINGS_INITIALIZED = new BooleanSetting("morphe_settings_initialized", FALSE, false, ImportExport.EXCLUDE);

    public static final BooleanSetting THEME_LAST_USED_DARK_MODE = new BooleanSetting("morphe_theme_last_used_dark_mode", Utils.isDarkModeEnabled(), false, ImportExport.EXCLUDE);

    // PoToken provider
    // On by default: the app gets no token that YouTube accepts without a provider.
    public static final BooleanSetting EXTERNAL_POTOKEN_PROVIDER = new BooleanSetting("morphe_external_potoken_provider", TRUE, true, "morphe_external_potoken_provider_user_dialog_message");
    // YouTube only. YouTube Music always uses PotHelper.
    public static final BooleanSetting EXTERNAL_POTOKEN_PROVIDER_PREFER_POTHELPER = new BooleanSetting("morphe_external_potoken_provider_prefer_pothelper", FALSE, true, parent(EXTERNAL_POTOKEN_PROVIDER));

    public static final LongSetting GMS_CORE_UPDATE_DIALOG_LAST_SHOWN = new LongSetting("morphe_gms_core_update_dialog_last_shown", 0L, false, ImportExport.EXCLUDE);
    public static final StringSetting GMS_CORE_IGNORED_CONFLICTS = new StringSetting("morphe_gms_core_conflict_dialog_ignored", "", false, ImportExport.EXCLUDE);
}
