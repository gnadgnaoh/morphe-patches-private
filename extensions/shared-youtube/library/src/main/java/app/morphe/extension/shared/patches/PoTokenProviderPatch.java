/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2618
 *
 * Modified for this repository: tokens of Morphe MicroG 8 made on the device,
 * and no 'Spoof video streams' patch.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.patches;

import static app.morphe.extension.shared.patches.AppCheckPatch.IS_YOUTUBE_MUSIC;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.SharedYouTubeSettings;

/**
 * Makes the app get its PoToken from an app that can make one YouTube accepts.
 * YouTube can stop playing after about a minute without it. If the setting is off, the app asks
 * for its token like it does without this patch.
 */
@SuppressWarnings("unused")
public class PoTokenProviderPatch {
    private static final String PO_TOKEN_SERVICE_SUFFIX = ".potokens.service.START";

    /**
     * Morphe MicroG 8 or newer, which makes the tokens on the device. Morphe says that these
     * tokens only work in YouTube. YouTube Music uses them too, unless PotHelper is installed.
     * <p>
     * MicroG also has a service that gets tokens of Morphe. It is only for the official
     * Morphe patches, so it must not be used here.
     */
    private static final String MICROG_SERVICE_ACTION = "app.morphe.microg.local" + PO_TOKEN_SERVICE_SUFFIX;

    /**
     * Only for YouTube Music, and used instead of MicroG if it is installed.
     */
    private static final String POT_HELPER_PACKAGE_NAME = "app.morphe.pot.helper";
    private static final String POT_HELPER_SERVICE_ACTION = POT_HELPER_PACKAGE_NAME + PO_TOKEN_SERVICE_SUFFIX;
    private static final Uri POT_HELPER_CONTENT_AUTHORITIES
            = Uri.parse("content://" + POT_HELPER_PACKAGE_NAME + ".chimera");

    /**
     * Less than the minute the app plays without a token.
     */
    private static final int TOKEN_TIMEOUT_MILLISECONDS = 30_000;

    /**
     * Injection point.
     */
    public static Uri overrideAuthorities(String serviceAction, Uri uri) {
        // Called with the action that is already overridden or with the original one. MicroG answers
        // for its own service at the authority the app already uses.
        return isEnabled() && IS_YOUTUBE_MUSIC && isTokenService(serviceAction) && isPotHelperInstalled()
                ? POT_HELPER_CONTENT_AUTHORITIES
                : uri;
    }

    /**
     * Injection point.
     */
    public static String overrideServiceAction(String serviceAction) {
        if (!isEnabled() || !isTokenService(serviceAction)) {
            return serviceAction;
        }
        if (IS_YOUTUBE_MUSIC && isPotHelperInstalled()) {
            return POT_HELPER_SERVICE_ACTION;
        }
        return isMicroGServiceInstalled() ? MICROG_SERVICE_ACTION : serviceAction;
    }

    /**
     * Injection point.
     * The app does not wait long enough for its first token.
     */
    public static int overrideTokenTimeout(int timeoutMilliseconds) {
        return isEnabled()
                ? Math.max(timeoutMilliseconds, TOKEN_TIMEOUT_MILLISECONDS)
                : timeoutMilliseconds;
    }

    private static boolean isEnabled() {
        return SharedYouTubeSettings.EXTERNAL_POTOKEN_PROVIDER.get();
    }

    private static boolean isTokenService(String serviceAction) {
        return serviceAction != null && serviceAction.endsWith(PO_TOKEN_SERVICE_SUFFIX);
    }

    // Not saved, because the user can install or update these apps while this app is running.

    private static boolean isMicroGServiceInstalled() {
        Intent intent = new Intent(MICROG_SERVICE_ACTION)
                .setPackage(GmsCoreSupportPatch.getGmsCoreVendorGroupId() + ".android.gms");
        final boolean installed = Utils.getContext().getPackageManager().resolveService(intent, 0) != null;
        if (!installed) {
            Logger.printInfo(() -> "MicroG has no PoToken service");
        }
        return installed;
    }

    private static boolean isPotHelperInstalled() {
        try {
            Context context = Utils.getContext();
            return context.getPackageManager().getApplicationInfo(POT_HELPER_PACKAGE_NAME, 0).enabled;
        } catch (PackageManager.NameNotFoundException ex) {
            Logger.printDebug(() -> "App not installed: " + POT_HELPER_PACKAGE_NAME);
            return false;
        }
    }
}
