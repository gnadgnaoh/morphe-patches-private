package app.morphe.patches.youtube.ad

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags

/**
 * Builds the device info with the name of the operating system,
 * one of Android, Android Wear, Android Automotive and ChromeOS.
 */
internal object DeviceInfoInitFingerprint : Fingerprint(
    name = "<init>",
    strings = listOf("Android Wear", "Android Automotive", "ChromeOS", "Android")
)

internal object GuideRequestFingerprint : Fingerprint(
    name = "<init>",
    filters = listOf(string("guide"))
)

internal object PlayerAdLayoutFingerprint : Fingerprint(
    filters = listOf(
        string("Bootstrapped layout construction resulted in non PlayerBytesLayout. PlayerAds count: ")
    )
)

/**
 * The ads YouTube schedules for a video.
 */
internal object PlayerAdScheduleFingerprint : Fingerprint(
    classFingerprint = PlayerAdLayoutFingerprint,
    returnType = "Lj\$/util/Optional;",
    custom = { method, _ ->
        AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            method.parameterTypes.size == 3 &&
            method.parameterTypes.last().toString() == "Ljava/lang/String;"
    }
)

/**
 * Sets up the ad slots of an ad opportunity.
 */
internal object AdOpportunityFingerprint : Fingerprint(
    filters = listOf(string("Could not find a matching slotAdapterFactory for slotType: "))
)
