package app.morphe.patches.shared.misc.backgroundplayback

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.literal
import com.android.tools.smali.dexlib2.AccessFlags

/**
 * Case of the playability status that allows background playback.
 */
private const val BACKGROUND_PLAYABILITY_CASE = 64657230L

/**
 * Whether a video can be played in the background. Same in YouTube and YouTube Music.
 */
internal object BackgroundPlayableFingerprint : Fingerprint(
    returnType = "Z",
    filters = listOf(literal(BACKGROUND_PLAYABILITY_CASE)),
    custom = { method, _ ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1
    }
)
