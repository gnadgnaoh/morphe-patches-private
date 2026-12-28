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

import static app.morphe.extension.shared.StringRef.str;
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
 * Without it playback stops after about a minute.
 */
@SuppressWarnings("unused")
public class PoTokenProviderPatch {
    private enum Provider {
        /**
         * Morphe MicroG 8 or newer, which makes the tokens on the device. Does not work with YouTube Music.
         * <p>
         * MicroG also has a service that gets tokens of Morphe. It is only for the official
         * Morphe patches, so it must not be used here.
         */
        MICROG("morphe_external_potoken_provider_source_microg"),
        POT_HELPER("morphe_external_potoken_provider_source_pothelper"),
        NONE(IS_YOUTUBE_MUSIC
                ? "morphe_external_potoken_provider_source_none_music"
                : "morphe_external_potoken_provider_source_none");

        final String summaryKey;

        Provider(String summaryKey) {
            this.summaryKey = summaryKey;
        }
    }

    private static final String PO_TOKEN_SERVICE_SUFFIX = ".potokens.service.START";
    private static final String MICROG_SERVICE_ACTION = "app.morphe.microg.local" + PO_TOKEN_SERVICE_SUFFIX;
    private static final String POT_HELPER_PACKAGE_NAME = "app.morphe.pot.helper";
    private static final String POT_HELPER_SERVICE_ACTION = POT_HELPER_PACKAGE_NAME + PO_TOKEN_SERVICE_SUFFIX;
    private static final Uri POT_HELPER_CONTENT_AUTHORITIES
            = Uri.parse("content://" + POT_HELPER_PACKAGE_NAME + ".chimera");

    /**
     * Less than the minute the app plays without a token.
     */
    private static final int TOKEN_TIMEOUT_MILLISECONDS = 30_000;

    private static volatile boolean missingProviderToastShown;

    /**
     * Injection point.
     */
    public static Uri overrideAuthorities(String serviceAction, Uri uri) {
        // Called with the action that is already overridden or with the original one. MicroG answers
        // for its own service at the authority the app already uses.
        return isTokenService(serviceAction) && getProviderToUse() == Provider.POT_HELPER
                ? POT_HELPER_CONTENT_AUTHORITIES
                : uri;
    }

    /**
     * Injection point.
     */
    public static String overrideServiceAction(String serviceAction) {
        if (!isTokenService(serviceAction)) {
            return serviceAction;
        }
        return switch (getProviderToUse()) {
            case MICROG -> MICROG_SERVICE_ACTION;
            case POT_HELPER -> POT_HELPER_SERVICE_ACTION;
            case NONE -> {
                showMissingProviderToast();
                yield serviceAction;
            }
        };
    }

    /**
     * Injection point.
     * The app does not wait long enough for its first token.
     */
    public static int overrideTokenTimeout(int timeoutMilliseconds) {
        return SharedYouTubeSettings.EXTERNAL_POTOKEN_PROVIDER.get()
                ? Math.max(timeoutMilliseconds, TOKEN_TIMEOUT_MILLISECONDS)
                : timeoutMilliseconds;
    }

    private static boolean isTokenService(String serviceAction) {
        return serviceAction != null && serviceAction.endsWith(PO_TOKEN_SERVICE_SUFFIX);
    }

    private static Provider getProviderToUse() {
        return SharedYouTubeSettings.EXTERNAL_POTOKEN_PROVIDER.get() ? findProvider() : Provider.NONE;
    }

    /**
     * Not saved, because the user can install or update the providers while the app is running.
     */
    private static Provider findProvider() {
        if (IS_YOUTUBE_MUSIC) {
            return isPotHelperInstalled() ? Provider.POT_HELPER : Provider.NONE;
        }
        if (SharedYouTubeSettings.EXTERNAL_POTOKEN_PROVIDER_PREFER_POTHELPER.get() && isPotHelperInstalled()) {
            return Provider.POT_HELPER;
        }
        if (isMicroGServiceInstalled()) {
            return Provider.MICROG;
        }
        return isPotHelperInstalled() ? Provider.POT_HELPER : Provider.NONE;
    }

    private static boolean isMicroGServiceInstalled() {
        Intent intent = new Intent(MICROG_SERVICE_ACTION)
                .setPackage(GmsCoreSupportPatch.getGmsCoreVendorGroupId() + ".android.gms");
        return Utils.getContext().getPackageManager().resolveService(intent, 0) != null;
    }

    public static boolean isPotHelperInstalled() {
        try {
            Context context = Utils.getContext();
            return context.getPackageManager().getApplicationInfo(POT_HELPER_PACKAGE_NAME, 0).enabled;
        } catch (PackageManager.NameNotFoundException ex) {
            Logger.printDebug(() -> "App not installed: " + POT_HELPER_PACKAGE_NAME);
            return false;
        }
    }

    /**
     * @return Key of the string that tells which app makes the tokens.
     */
    public static String getProviderSummaryKey() {
        return findProvider().summaryKey;
    }

    private static void showMissingProviderToast() {
        if (missingProviderToastShown || !SharedYouTubeSettings.EXTERNAL_POTOKEN_PROVIDER.get()) {
            return;
        }
        missingProviderToastShown = true;
        Logger.printInfo(() -> "No PoToken provider is installed");
        Utils.showToastLong(str("morphe_external_potoken_provider_missing_toast"));
    }
}
