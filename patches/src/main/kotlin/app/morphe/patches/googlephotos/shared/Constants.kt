package app.morphe.patches.googlephotos.shared

import app.morphe.patcher.patch.Compatibility

internal object Constants {
    const val PHOTOS_PACKAGE_NAME = "com.google.android.apps.photos"

    // The package name De-Vanced used, so the app updates in place.
    const val MORPHE_PHOTOS_PACKAGE_NAME = "app.morphe.android.apps.photos"

    const val PHOTOS_PACKAGE_SIGNATURE = "24bb24c05e47e0aefa68a58a766179d9b613a600"

    // No targets: every version, the patches find the code by fingerprints.
    val COMPATIBILITY_GOOGLE_PHOTOS = Compatibility(
        name = "Google Photos",
        packageName = PHOTOS_PACKAGE_NAME,
        appIconColor = 0xFC3F3C,
    )
}
