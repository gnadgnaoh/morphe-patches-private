package app.morphe.patches.youtube.misc.backgroundplayback

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string

internal object MppcFingerprint : Fingerprint(
    filters = listOf(string("MPPC"))
)

/**
 * Stops videos made for kids when the app is not visible.
 */
internal object KidsPlaybackPolicyFingerprint : Fingerprint(
    classFingerprint = MppcFingerprint,
    returnType = "V",
    custom = { method, _ ->
        val parameters = method.parameterTypes.map { it.toString() }
        parameters.size == 5 && parameters.take(4) == listOf("I", "Z", "Z", "Z")
    }
)
