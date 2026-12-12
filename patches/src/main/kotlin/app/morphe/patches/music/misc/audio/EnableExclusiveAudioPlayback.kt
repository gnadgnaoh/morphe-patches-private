package app.morphe.patches.music.misc.audio

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.methodRef
import app.morphe.patches.shared.misc.xessex.resolveOrNull
import app.morphe.patches.shared.misc.xessex.singleDistinct
import app.morphe.patches.shared.misc.xessex.singleDistinctField
import app.morphe.patches.shared.misc.xessex.isStatic
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

val enableExclusiveAudioPlaybackPatch = patch(
    name = "Enable exclusive audio playback",
    description = "Enables the option to play audio without video.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        AudioOnlyRightFingerprint.method.returnEarly(true)

        // The playback response of the video.
        val response = VideoIdFingerprint.originalMethod.let { load ->
            val type = load.parameterTypes.first().toString()
            load.invokes().filter {
                it.definingClass == type && it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty()
            }.singleDistinct("Video id getter").definingClass
        }

        val externalSkip = ExternalSkipFingerprint.method
        fun isAudioOnlyBlockedCheck(reference: com.android.tools.smali.dexlib2.iface.reference.MethodReference) =
            reference.returnType == "Z" && reference.parameterTypes.map { it.toString() } == listOf(response) &&
                reference.resolveOrNull()?.isStatic == true

        val audioOnlyBlocked = externalSkip.invokes().filter(::isAudioOnlyBlockedCheck)
            .singleDistinct("Audio only blocked check")
        val stageResponse = externalSkip.instructions.filter {
            it.opcode == Opcode.IGET_OBJECT && it.fieldRef?.type == response
        }.map { it.fieldRef!! }.singleDistinctField("Stage event response")

        // The response of the stage event is never blocked from playing audio only,
        // so an external controller such as Android Auto can start playback.
        val code = externalSkip.instructions.toList()
        var changed = 0
        code.forEachIndexed { index, instruction ->
            if (instruction.methodRef?.descriptor() != audioOnlyBlocked.descriptor()) return@forEachIndexed
            val argument = when (instruction) {
                is RegisterRangeInstruction -> instruction.startRegister
                is FiveRegisterInstruction -> instruction.registerC
                else -> return@forEachIndexed
            }

            // The argument must be the response just read from the stage event.
            var fromStage = false
            for (previous in index - 1 downTo 0) {
                val earlier = code[previous]
                val written = (earlier as? OneRegisterInstruction)?.registerA
                    ?: (earlier as? TwoRegisterInstruction)?.registerA
                if (!earlier.opcode.setsRegister() || written != argument) continue
                fromStage = earlier.opcode == Opcode.IGET_OBJECT &&
                    earlier.fieldRef?.descriptor() == stageResponse.descriptor()
                break
            }
            if (!fromStage) return@forEachIndexed

            val moveResult = code.getOrNull(index + 1)
            if (moveResult?.opcode != Opcode.MOVE_RESULT) return@forEachIndexed
            val result = (moveResult as OneRegisterInstruction).registerA
            externalSkip.replaceInstruction(index + 1, "const/16 v$result, 0x0")
            changed++
        }
        if (changed == 0) throw PatchException("Audio only check of the stage event not found")
    }
}
