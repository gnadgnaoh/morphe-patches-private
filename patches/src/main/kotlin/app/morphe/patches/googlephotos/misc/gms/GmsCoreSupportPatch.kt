package app.morphe.patches.googlephotos.misc.gms

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.InstallerType
import app.morphe.patcher.patch.PatchAvailability
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.replaceStrings
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.string
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.all.misc.clone.cloneAppPatch
import app.morphe.patches.all.misc.clone.setOrGetFallbackPackageName
import app.morphe.patches.all.misc.gms.gmsCorePackageQueriesPatch
import app.morphe.patches.googlephotos.misc.login.selectedAccountPatch
import app.morphe.patches.googlephotos.shared.Constants.COMPATIBILITY_GOOGLE_PHOTOS
import app.morphe.patches.googlephotos.shared.Constants.MORPHE_PHOTOS_PACKAGE_NAME
import app.morphe.patches.googlephotos.shared.Constants.PHOTOS_PACKAGE_NAME
import app.morphe.patches.googlephotos.shared.Constants.PHOTOS_PACKAGE_SIGNATURE
import app.morphe.patches.shared.misc.gms.Constants.ACTIONS
import app.morphe.patches.shared.misc.gms.Constants.AUTHORITIES
import app.morphe.patches.shared.misc.gms.Constants.PERMISSIONS
import app.morphe.patches.shared.misc.gms.GMS_CORE_VENDOR_GROUP_ID
import app.morphe.patches.shared.misc.gms.GooglePlayUtilityFingerprint
import app.morphe.patches.shared.misc.gms.ServiceCheckFingerprint

/**
 * The permissions Photos declares, renamed to the package name of the patched app,
 * so it installs next to the original app.
 */
private val appPermissionReplacements = mutableMapOf<String, String>()

/**
 * The manifest part of the GmsCore support of Morphe, without the settings and the checks
 * of the extension: Photos only needs GmsCore for the account and the backup.
 */
private val gmsCoreSupportResourcePatch = patch {
    dependsOn(cloneAppPatch, gmsCorePackageQueriesPatch)

    execute {
        val fromPackageName = PHOTOS_PACKAGE_NAME
        val toPackageName = setOrGetFallbackPackageName(MORPHE_PHOTOS_PACKAGE_NAME)

        fun clonePermissionName(name: String) = when {
            name.startsWith("$fromPackageName.") -> name.replaceFirst(fromPackageName, toPackageName)
            name.startsWith(".") -> "$toPackageName$name"
            else -> "$toPackageName.$name"
        }

        resourceXml("AndroidManifest.xml").use { manifest ->
            appPermissionReplacements.clear()
            manifest.elements("permission").forEach { permission ->
                val name = permission.attribute("android:name") ?: return@forEach
                appPermissionReplacements[name] = clonePermissionName(name)
            }

            // Replaced wherever an attribute value has them.
            val transformations = mapOf(
                "com.google.android.c2dm" to "$GMS_CORE_VENDOR_GROUP_ID.android.c2dm",
                "com.google.android.libraries.photos.api.mars" to "$GMS_CORE_VENDOR_GROUP_ID.android.apps.photos.api.mars",
            )

            manifest.elements().forEach { element ->
                element.attributeNames.forEach attributes@{ name ->
                    val value = element.attribute(name) ?: return@attributes
                    appPermissionReplacements[value]?.let {
                        element.setAttribute(name, it)
                        return@attributes
                    }
                    // The package name and the authorities are replaced where they start with it.
                    var replaced = if ((name == "package" || name == "android:authorities") &&
                        value.startsWith(fromPackageName)
                    ) {
                        toPackageName + value.removePrefix(fromPackageName)
                    } else {
                        value
                    }
                    transformations.forEach { (from, to) -> replaced = replaced.replace(from, to) }
                    if (replaced != value) element.setAttribute(name, replaced)
                }
            }

            // Without this the app cannot find MicroG 8 on Android 11+.
            val queries = manifest.elements("queries").firstOrNull() ?: manifest.root.appendChild("queries")
            queries.appendChild("package") {
                setAttribute("android:name", "$GMS_CORE_VENDOR_GROUP_ID.android.gms")
            }

            // GmsCore answers the app as the original app with the original signature.
            val application = manifest.elements("application").first()
            application.appendChild("meta-data") {
                setAttribute("android:name", "$GMS_CORE_VENDOR_GROUP_ID.android.gms.SPOOFED_PACKAGE_NAME")
                setAttribute("android:value", fromPackageName)
            }
            application.appendChild("meta-data") {
                setAttribute("android:name", "$GMS_CORE_VENDOR_GROUP_ID.android.gms.SPOOFED_PACKAGE_SIGNATURE")
                setAttribute("android:value", PHOTOS_PACKAGE_SIGNATURE)
            }
        }
    }
}

@Suppress("unused")
val gmsCoreSupportPatch = patch(
    name = "GmsCore support",
    description = "Allows Google Photos to work without root by using a different package name " +
            "and GmsCore instead of Google Play Services, to sign in and back up.",
) {
    compatibleWith(COMPATIBILITY_GOOGLE_PHOTOS)

    availability { installer, _ ->
        when (installer) {
            InstallerType.MOUNT -> PatchAvailability.UNAVAILABLE
            InstallerType.STANDARD, InstallerType.SHIZUKU -> PatchAvailability.REQUIRED
        }
    }

    dependsOn(gmsCoreSupportResourcePatch, selectedAccountPatch)

    execute {
        val toPackageName = setOrGetFallbackPackageName(MORPHE_PHOTOS_PACKAGE_NAME)

        // Names of Play services and of the permissions of the app.
        val exactReplacements = listOf(
            "com.google" to GMS_CORE_VENDOR_GROUP_ID,
            "com.google.android.gms" to "$GMS_CORE_VENDOR_GROUP_ID.android.gms",
            "subscribedfeeds" to "$GMS_CORE_VENDOR_GROUP_ID.subscribedfeeds",
            "$PHOTOS_PACKAGE_NAME.SuggestionProvider" to "$toPackageName.SuggestionProvider",
            "$PHOTOS_PACKAGE_NAME.fileprovider" to "$toPackageName.fileprovider",
        ) + (PERMISSIONS + ACTIONS + AUTHORITIES).map { fromString ->
            fromString to fromString.replace("com.google", GMS_CORE_VENDOR_GROUP_ID)
        } + appPermissionReplacements.toList()

        replaceStrings(exactReplacements.map { (fromString, toString) -> string(fromString) to toString })

        // Content URIs of the authorities of Play services.
        replaceStrings(string("content://", StringComparisonType.STARTS_WITH)) { _, _, string ->
            AUTHORITIES.firstOrNull { string.startsWith("content://$it") }?.let { authority ->
                string.replace(
                    "content://$authority",
                    "content://${authority.replace("com.google", GMS_CORE_VENDOR_GROUP_ID)}"
                )
            } ?: if (string.startsWith("content://subscribedfeeds")) {
                string.replace("content://subscribedfeeds", "content://$GMS_CORE_VENDOR_GROUP_ID.subscribedfeeds")
            } else {
                null
            }
        }

        GooglePlayUtilityFingerprint.methodOrNull?.returnEarly(0)
        ServiceCheckFingerprint.method.returnEarly()

        // The availability check of Play services bundled in Photos rejects the signature of GmsCore.
        // SUCCESS keeps the account and the backup working.
        IsGooglePlayServicesAvailableFingerprint.methodOrNull?.returnEarly(0)

        // GmsCore answering "not compliant" closes the app and opens UncertifiedDeviceActivity.
        // A disabled or failed check already returns a future of false, so do the same.
        IpProtectionCheckFingerprint.let {
            val immediateFutureReference = it.instructionMatches.last().getMethodCalled()
            it.method.addInstructions(
                0,
                """
                    sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
                    invoke-static { v0 }, $immediateFutureReference
                    move-result-object v0
                    return-object v0
                """
            )
        }
    }
}
