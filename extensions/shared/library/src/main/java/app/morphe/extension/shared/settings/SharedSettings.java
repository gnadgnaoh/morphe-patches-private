package app.morphe.extension.shared.settings;

import static java.lang.Boolean.TRUE;

public class SharedSettings extends BaseSettings {

    /** Use the icons declared in the preferences created during patching. If no icons or styles are declared then this setting does nothing. */
    public static final BooleanSetting SHOW_MENU_ICONS = new BooleanSetting("morphe_show_menu_icons", TRUE, true);

    /** Name shown for the Morphe settings: a preset entry value, or a name the user typed. */
    public static final StringSetting SETTINGS_NAME = new StringSetting("morphe_settings_name", "DEFAULT", true);

    /** If the GmsCore battery optimization dialogs should be shown. */
    public static final BooleanSetting GMS_CORE_BATTERY_OPTIMIZATION_DIALOG = new BooleanSetting("morphe_gms_core_battery_optimization_dialog", TRUE, true, "morphe_gms_core_battery_optimization_dialog_user_dialog_message");

    // Feature flags manager. Used by YouTube, YouTube Music and Reddit.

}
