/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2640
 *
 * Original hard forked code:
 * https://github.com/ReVanced/revanced-patches/commit/724e6d61b2ecd868c1a9a37d465a688e83a74799
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */

package app.morphe.patches.youtube.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val YOUTUBE_MAIN_ACTIVITY_CLASS_TYPE = "Lcom/google/android/apps/youtube/app/watchwhile/MainActivity;"

internal object PlayerTypeEnumFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    filters = listOf(
        string("NONE"),
        string("HIDDEN"),
        string("WATCH_WHILE_MINIMIZED"),
        string("WATCH_WHILE_MAXIMIZED"),
        string("WATCH_WHILE_FULLSCREEN"),
        string("WATCH_WHILE_SLIDING_MAXIMIZED_FULLSCREEN"),
        string("WATCH_WHILE_SLIDING_MINIMIZED_MAXIMIZED"),
        string("WATCH_WHILE_SLIDING_MINIMIZED_DISMISSED"),
        string("INLINE_MINIMAL"),
        string("VIRTUAL_REALITY_FULLSCREEN"),
        string("WATCH_WHILE_PICTURE_IN_PICTURE"),
        opcode(Opcode.APUT_OBJECT),
    )
)

// 21.41+ YouTubePlayerOverlaysLayout is no longer a player type listener.
internal object PlayerTypeFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/apps/youtube/app/player/YouTubePlayerViewNotForReflection;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = { listOf(PlayerTypeEnumFingerprint.originalClassDef.type) }
)

internal object YouTubeActivityOnCreateFingerprint : Fingerprint(
    definingClass = YOUTUBE_MAIN_ACTIVITY_CLASS_TYPE,
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)
