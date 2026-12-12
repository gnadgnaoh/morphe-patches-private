package app.morphe.patches.shared.misc.sponsorblock

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.morphe.patcher.StringComparisonType
import app.morphe.patches.shared.misc.xessex.isStatic

/**
 * The player controller method that reports the playback time.
 * Parameters: the playback, then the time values.
 */
internal object SbTimeTickFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "J", "J", "J", "J", "Z", "I", "I"),
    filters = listOf(
        methodCall(name = "<init>", parameters = listOf("J", "J", "J", "J", "J", "J", "J", "Z", "Ljava/lang/String;")),
        // Ends with ": %s" in newer versions.
        string("Media progress reported outside media playback: ", StringComparisonType.STARTS_WITH)
    )
)

/** Method of the controller that reads the current video time, among others. */
internal object SbVideoTimeCallerFingerprint : Fingerprint(
    classFingerprint = SbTimeTickFingerprint,
    returnType = "V",
    parameters = listOf(),
    filters = listOf(literal(69))
)

/** Seeks the controller to a time: (time, seek source). */
internal object SbSeekFingerprint : Fingerprint(
    classFingerprint = SbTimeTickFingerprint,
    returnType = "Z",
    parameters = listOf("J", "L"),
    strings = listOf("currentPositionMs.")
)

/** Sets the playback speed. */
internal object SbPlaybackSpeedFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        literal(0.25f.toRawBits().toLong()),
        literal(4.0f.toRawBits().toLong()),
    ),
    custom = { method, _ ->
        !method.isStatic && method.parameterTypes.firstOrNull()?.toString() == "F"
    }
)

/** Loads a new video; its first parameter is the player response. */
internal object SbVideoIdFingerprint : Fingerprint(
    strings = listOf("Null initialPlayabilityStatus")
)
