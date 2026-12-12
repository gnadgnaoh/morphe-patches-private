package app.morphe.patches.music.ad

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.parameterRegister
import app.morphe.patches.shared.misc.xessex.singleDistinct
import app.morphe.patches.shared.misc.xessex.toMutable

val hideAdsPatch = patch(
    name = "Hide ads",
    description = "Video ads that YouTube Music has queued are never played.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        val adQueueEnabled = CpnRegenerateFingerprint.method.invokes().filter {
            it.returnType == "V" && it.parameterTypes.map { type -> type.toString() } == listOf("Z")
        }.singleDistinct("Ad queue enabled").toMutable()

        // The ad queue is always disabled.
        adQueueEnabled.addInstructions(0, "const/16 ${adQueueEnabled.parameterRegister(0)}, 0x0")
    }
}
