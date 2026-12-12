package app.morphe.patches.youtube.misc.backgroundplayback

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.shared.misc.backgroundplayback.BackgroundPlayableFingerprint
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.isStatic
import app.morphe.patches.shared.misc.xessex.resolveOrNull
import app.morphe.patches.shared.misc.xessex.toMutable
import app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE

private const val SETTINGS_PACKAGE = "Lcom/google/android/apps/youtube/app/settings/"

val backgroundPlaybackPatch = patch(
    name = "Remove background playback restrictions",
    description = "Every video is treated as one YouTube allows in the background, the account as one with " +
        "background playback, and videos made for kids keep playing in the miniplayer and in the background.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    execute {
        BackgroundPlayableFingerprint.method.returnEarly(true)

        // The background playback entitlement of the account. The general and the autoplay settings
        // both read it, and it asks a static method for a service by its class.
        fun invoked(fragment: String) = classDefBy("$SETTINGS_PACKAGE$fragment;").methods
            .flatMap { it.invokes() }
            .filter { it.returnType == "Z" && it.parameterTypes.isEmpty() }
            .filter { it.resolveOrNull()?.isStatic == false }
            .associateBy { it.descriptor() }
        val autoplay = invoked("AutoplayPrefsFragment")
        val entitled = invoked("GeneralPrefsFragment").filterKeys { it in autoplay }.values.filter { reference ->
            reference.resolveOrNull()?.invokes()?.any { invoked ->
                invoked.parameterTypes.lastOrNull()?.toString() == "Ljava/lang/Class;" &&
                    invoked.resolveOrNull()?.isStatic == true
            } == true
        }
        entitled.singleOrNull()?.toMutable()?.returnEarly(true)
            ?: throw PatchException("Background playback entitlement: found ${entitled.size} methods")

        KidsPlaybackPolicyFingerprint.method.returnEarly()
    }
}
