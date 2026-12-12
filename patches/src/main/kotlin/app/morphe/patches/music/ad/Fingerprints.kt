package app.morphe.patches.music.ad

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string

/**
 * Calls the method that enables the queue of video ads.
 */
internal object CpnRegenerateFingerprint : Fingerprint(
    filters = listOf(string("maybeRegenerateCpnAndStatsClient called unexpectedly, but no error."))
)
