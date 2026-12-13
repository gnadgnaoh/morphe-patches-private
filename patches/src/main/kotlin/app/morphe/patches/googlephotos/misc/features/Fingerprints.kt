package app.morphe.patches.googlephotos.misc.features

import app.morphe.patcher.Fingerprint

internal const val NEXUS_PRELOAD = "com.google.android.apps.photos.NEXUS_PRELOAD"

/**
 * The static initializer of the enum of the device tiers. The first Pixel tier is named NEXUS_PRELOAD.
 */
internal object DeviceTierEnumFingerprint : Fingerprint(
    name = "<clinit>",
    strings = listOf(NEXUS_PRELOAD),
)
