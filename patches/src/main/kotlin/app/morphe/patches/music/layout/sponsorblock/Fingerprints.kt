package app.morphe.patches.music.layout.sponsorblock

import app.morphe.patcher.Fingerprint

internal const val MUSIC_TIME_BAR_CLASS = "Lcom/google/android/apps/youtube/music/watchpage/MusicPlaybackControlsTimeBar;"

internal object MusicSbTimeBarDrawFingerprint : Fingerprint(
    definingClass = MUSIC_TIME_BAR_CLASS,
    name = "draw",
    returnType = "V",
    parameters = listOf("Landroid/graphics/Canvas;"),
)

internal object MusicSbTimeBarMeasureFingerprint : Fingerprint(
    definingClass = MUSIC_TIME_BAR_CLASS,
    name = "onMeasure",
)

internal object MusicSbOfflineSaveFingerprint : Fingerprint(
    strings = listOf("Couldn't save single track through orchestration: %s")
)

internal object MusicSbOfflineRedownloadFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/lang/String;"),
    strings = listOf("Couldn't delete single track through orchestration: %s")
)

internal object MusicSbOfflineRemoveFingerprint : Fingerprint(
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;"),
    strings = listOf("Couldn't delete single track through orchestration: %s")
)
