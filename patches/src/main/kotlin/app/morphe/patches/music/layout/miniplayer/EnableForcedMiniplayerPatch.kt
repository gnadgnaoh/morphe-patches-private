package app.morphe.patches.music.layout.miniplayer

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.methodRef
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val WATCH_WHILE_LAYOUT =
    "Lcom/google/android/apps/youtube/music/watchpage/ui/WatchWhileLayout;"
private const val OPTIONAL = "Lj\$/util/Optional;"

val enableForcedMiniplayerPatch = patch(
    name = "Enable forced miniplayer",
    description = "Keeps the player minimized when you play another song, video or podcast while it is minimized.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PlayRequestFingerprint.method.apply {
            val options = parameterTypes[1].toString()
            val code = instructions.toList()

            // The play request combines its keep minimized option with the state of the layout.
            val layoutCall = code.indexOfFirst { instruction ->
                instruction.methodRef?.let {
                    it.definingClass == WATCH_WHILE_LAYOUT && it.returnType == "Z" && it.parameterTypes.isEmpty()
                } == true
            }
            if (layoutCall <= 0) throw PatchException("Play request reads no layout state")

            val read = code.subList(0, layoutCall).indexOfLast { instruction ->
                instruction.opcode == Opcode.IGET_OBJECT &&
                    instruction.fieldRef?.let { it.definingClass == options && it.type == OPTIONAL } == true
            }
            if (read < 0 || code.subList(read, layoutCall).none { instruction ->
                    instruction.methodRef?.let { it.definingClass == OPTIONAL && it.name == "orElse" } == true
                }
            ) {
                throw PatchException("Keep minimized option is not combined with the layout state")
            }

            // The option is always set.
            val register = (code[read] as TwoRegisterInstruction).registerA
            addInstructions(
                read + 1,
                """
                    sget-object v$register, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;
                    invoke-static/range { v$register .. v$register }, $OPTIONAL->of(Ljava/lang/Object;)$OPTIONAL
                    move-result-object v$register
                """
            )
        }
    }
}
