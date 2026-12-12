package app.morphe.patches.music.misc.backgroundplayback

import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.backgroundplayback.BackgroundPlayableFingerprint

val backgroundPlaybackPatch = patch(
    name = "Remove background playback restrictions",
    description = "Every song and video is treated as one YouTube Music allows in the background, " +
        "and videos made for kids keep playing in the background.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        BackgroundPlayableFingerprint.method.returnEarly(true)
        MusicKidsPlaybackPolicyFingerprint.method.returnEarly()
    }
}
