package app.morphe.patches.music.misc.privacy

import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.privacy.sanitizeSharingLinksPatch

val sanitizeSharingLinksPatch = sanitizeSharingLinksPatch(
    block = {
        dependsOn(sharedExtensionPatch)

        compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)
    }
)
