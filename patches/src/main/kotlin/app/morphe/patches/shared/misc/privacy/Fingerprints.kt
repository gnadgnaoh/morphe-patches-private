package app.morphe.patches.shared.misc.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall

/**
 * Receives the share panel from the server, with the links it shares.
 */
internal object SharePanelReceivedFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("Unified share panel not returned.", "setSharePanel"),
    custom = { method, _ -> method.parameterTypes.size == 1 }
)

/**
 * The copy text command, which copies the link of a video.
 */
internal object CopyTextCommandFingerprint : Fingerprint(
    name = "run",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(methodCall(smali = NEW_HTML_TEXT))
)

internal const val NEW_HTML_TEXT =
    "Landroid/content/ClipData;->newHtmlText(Ljava/lang/CharSequence;Ljava/lang/CharSequence;Ljava/lang/String;)Landroid/content/ClipData;"
