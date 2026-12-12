package app.morphe.patches.shared.misc.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchDefinition
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.matchAllMethodIndicesForEach
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.methodRef
import app.morphe.patches.shared.misc.xessex.parameterRegister
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "Lapp/morphe/extension/shared/patches/SanitizeSharingLinksPatch;"

private const val CREATE_CHOOSER =
    "Landroid/content/Intent;->createChooser(Landroid/content/Intent;Ljava/lang/CharSequence;)Landroid/content/Intent;"
private const val CREATE_CHOOSER_WITH_SENDER =
    "Landroid/content/Intent;->createChooser(Landroid/content/Intent;Ljava/lang/CharSequence;Landroid/content/IntentSender;)Landroid/content/Intent;"
private const val NEW_PLAIN_TEXT =
    "Landroid/content/ClipData;->newPlainText(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Landroid/content/ClipData;"

/** Registers of the arguments of an invoke instruction, the instance first. */
private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> throw IllegalStateException("Not an invoke instruction: $opcode")
}

/** Every method of the app, but not of the extension, that the fingerprint matches. */
private fun methodsMatching(fingerprint: Fingerprint): Set<MutableMethod> {
    val methods = LinkedHashSet<MutableMethod>()
    fingerprint.matchAllMethodIndicesForEach(requireMatches = false) { _ -> methods += this }
    return methods
}

private fun MutableMethod.callIndices(matches: (MethodReference) -> Boolean) =
    instructions.withIndex().filter { (_, instruction) -> instruction.methodRef?.let(matches) == true }
        .map { it.index }

/**
 * Inserts a call with one argument of a call before every call of the method.
 */
private fun beforeCalls(smali: String, argument: Int, hook: String) {
    methodsMatching(Fingerprint(filters = listOf(methodCall(smali = smali)), custom = { _, classDef -> !classDef.type.startsWith("Lapp/morphe/extension/") })).forEach { method ->
        method.callIndices { it.descriptor() == smali }.reversed().forEach { index ->
            val register = method.instructions.elementAt(index).argumentRegisters()[argument]
            method.addInstructionsAtControlFlowLabel(
                index,
                "invoke-static/range { v$register .. v$register }, $hook"
            )
        }
    }
}

/**
 * Replaces every matching call of a static method with the same call of a method of the extension.
 */
private fun MutableMethod.replaceStaticCalls(original: String, replacement: String) {
    callIndices { it.descriptor() == original }.forEach { index ->
        val registers = instructions.elementAt(index).argumentRegisters()
        val invoke = if (registers.isEmpty() || registers.last() - registers.first() == registers.size - 1) {
            "invoke-static/range { v${registers.first()} .. v${registers.last()} }"
        } else {
            "invoke-static { ${registers.joinToString { "v$it" }} }"
        }
        replaceInstruction(index, "$invoke, $replacement")
    }
}

/**
 * Removes the tracking parameters from YouTube links that are shared or copied.
 * Patch shared by YouTube and YouTube Music.
 */
internal fun sanitizeSharingLinksPatch(
    block: PatchDefinition.() -> Unit = {},
    executeBlock: () -> Unit = {},
): Patch = patch(
    name = "Sanitize sharing links",
    description = "Removes the tracking parameters (si, is, feature, pp) from YouTube and YouTube Music links " +
        "that are shared or copied.",
) {
    block()

    execute {
        executeBlock()

        // Share sheets.
        listOf(CREATE_CHOOSER, CREATE_CHOOSER_WITH_SENDER).forEach { chooser ->
            beforeCalls(chooser, 0, "$EXTENSION_CLASS->cleanIntent(Landroid/content/Intent;)V")
        }

        // Links sent straight to another app.
        methodsMatching(
            Fingerprint(
                filters = listOf(
                    methodCall(name = "startActivity", parameters = listOf("Landroid/content/Intent;"), returnType = "V")
                ),
                custom = { _, classDef -> !classDef.type.startsWith("Lapp/morphe/extension/") }
            )
        ).forEach { method ->
            method.callIndices {
                it.name == "startActivity" && it.returnType == "V" &&
                    it.parameterTypes.map { type -> type.toString() } == listOf("Landroid/content/Intent;")
            }.reversed().forEach { index ->
                val call = method.instructions.elementAt(index)
                if (call.opcode == Opcode.INVOKE_STATIC || call.opcode == Opcode.INVOKE_STATIC_RANGE) return@forEach
                val register = call.argumentRegisters()[1]
                method.addInstructionsAtControlFlowLabel(
                    index,
                    "invoke-static/range { v$register .. v$register }, " +
                        "$EXTENSION_CLASS->cleanSendIntent(Landroid/content/Intent;)V"
                )
            }
        }

        // Copied text.
        methodsMatching(
            Fingerprint(filters = listOf(methodCall(smali = NEW_PLAIN_TEXT)), custom = { _, classDef -> !classDef.type.startsWith("Lapp/morphe/extension/") })
        ).forEach { method ->
            method.replaceStaticCalls(
                NEW_PLAIN_TEXT,
                "$EXTENSION_CLASS->newPlainText(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Landroid/content/ClipData;"
            )
        }

        // Links of the share panel the server sends.
        SharePanelReceivedFingerprint.methodOrNull?.apply {
            val register = parameterRegister(0)
            addInstructions(
                0,
                "invoke-static/range { $register .. $register }, $EXTENSION_CLASS->cleanSharePanel(Ljava/lang/Object;)V"
            )
        }

        // Copy link of the copy text command.
        CopyTextCommandFingerprint.methodOrNull?.replaceStaticCalls(
            NEW_HTML_TEXT,
            "$EXTENSION_CLASS->newHtmlText(Ljava/lang/CharSequence;Ljava/lang/CharSequence;Ljava/lang/String;)Landroid/content/ClipData;"
        )
    }
}
