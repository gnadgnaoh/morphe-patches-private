package app.morphe.extension.youtube.patches;

import app.morphe.extension.shared.Utils;

public class VersionCheckPatch {
    private static boolean isVersionOrGreater(String version) {
        return Utils.getAppVersionName().compareTo(version) >= 0;
    }

    public static final boolean IS_20_31_OR_GREATER = isVersionOrGreater("20.31.00");

    public static final boolean IS_21_36_OR_GREATER = isVersionOrGreater("21.36.00");
}
