package app.morphe.patches.music.layout.miniplayer

import app.morphe.patcher.Fingerprint

/**
 * Plays a song, video or podcast, with the options of the play request.
 */
internal object PlayRequestFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("w_st"),
    custom = { method, _ -> method.parameterTypes.size == 2 }
)
