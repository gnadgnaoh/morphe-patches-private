package app.morphe.patches.youtube.layout.sponsorblock

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val PLAYER_VIEW_CLASS = "Lcom/google/android/apps/youtube/app/player/YouTubePlayerViewNotForReflection;"

/** The enum of the player types, such as WATCH_WHILE_MAXIMIZED. */
internal object SbPlayerTypeEnumFingerprint : Fingerprint(
    strings = listOf("WATCH_WHILE_MINIMIZED", "WATCH_WHILE_PICTURE_IN_PICTURE", "INLINE_MINIMAL")
)

/** The seek bar draw method. */
internal object SbSeekbarDrawFingerprint : Fingerprint(
    name = "onDraw",
    returnType = "V",
    parameters = listOf("Landroid/graphics/Canvas;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/graphics/Rect;"),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/graphics/Rect;", location = MatchAfterImmediately()),
        methodCall(smali = "Landroid/graphics/Rect;->set(IIII)V", location = MatchAfterWithin(6)),
        methodCall(smali = "Landroid/graphics/Canvas;->drawCircle(FFFLandroid/graphics/Paint;)V"),
        methodCall(smali = "Landroid/graphics/Canvas;->drawBitmap(Landroid/graphics/Bitmap;Landroid/graphics/Rect;Landroid/graphics/Rect;Landroid/graphics/Paint;)V"),
    )
)

/** Shows the video length; the third parameter is the total time. */
internal object SbTotalTimeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Ljava/lang/CharSequence;", "Ljava/lang/CharSequence;", "Ljava/lang/CharSequence;"),
    filters = listOf(
        resourceLiteral(ResourceType.STRING, "total_time"),
        methodCall(smali = "Landroid/content/res/Resources;->getString(I[Ljava/lang/Object;)Ljava/lang/String;"),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately())
    )
)

/** Inflates the player controls and keeps the view in a field. */
internal object SbControlsInflateFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        resourceLiteral(ResourceType.ID, "controls_layout_stub"),
        methodCall(smali = "Landroid/view/ViewStub;->inflate()Landroid/view/View;"),
        fieldAccess(opcode = Opcode.IPUT_OBJECT, type = "Landroid/view/View;", location = MatchAfterWithin(2)),
    )
)

/** Handles an action on a downloaded video. */
internal object SbOfflineActionFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/util/Map;", "L", "Ljava/lang/String;", "L"),
    strings = listOf("Unsupported Offline Video Action: %s")
)

internal object SbOfflineGateFingerprint : Fingerprint(
    strings = listOf("Offline Video Endpoint: offlineability is not null; show upsell or other dialog")
)

internal object SbChannelIdCallerFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    strings = listOf("com.google.android.apps.youtube.mdx.watch.LAST_MEALBAR_PROMOTED_LIVE_FEED_CHANNELS")
)
