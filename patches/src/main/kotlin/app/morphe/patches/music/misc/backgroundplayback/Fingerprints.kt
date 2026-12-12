package app.morphe.patches.music.misc.backgroundplayback

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall

private const val WATCH_WHILE_LAYOUT =
    "Lcom/google/android/apps/youtube/music/watchpage/ui/WatchWhileLayout;"

/**
 * Stops videos made for kids when the app is not visible.
 */
internal object MusicKidsPlaybackPolicyFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(methodCall(definingClass = WATCH_WHILE_LAYOUT)),
    custom = { method, _ ->
        val parameters = method.parameterTypes.map { it.toString() }
        parameters.size == 3 && parameters[0] == "I" && parameters[2] == "Z"
    }
)
