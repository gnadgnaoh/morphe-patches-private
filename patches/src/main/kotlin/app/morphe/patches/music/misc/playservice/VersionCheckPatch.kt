@file:Suppress("ktlint:standard:property-naming")

package app.morphe.patches.music.misc.playservice

import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.patch
import kotlin.properties.Delegates

// Use notNull delegate so an exception is thrown if these fields are accessed before they are set.

var is_9_30_or_greater: Boolean by Delegates.notNull()
    private set
var is_9_34_or_greater: Boolean by Delegates.notNull()
    private set
var is_9_40_or_greater: Boolean by Delegates.notNull()
    private set
var is_9_45_or_greater: Boolean by Delegates.notNull()
    private set

val versionCheckPatch = patch {
    execute {
        val versionName = packageMetadata.versionName
        fun isEqualsOrGreaterThan(version: String): Boolean {
            return versionName >= version
        }

        is_9_30_or_greater = isEqualsOrGreaterThan("9.30.00")
        is_9_34_or_greater = isEqualsOrGreaterThan("9.34.00")
        is_9_40_or_greater = isEqualsOrGreaterThan("9.40.00")
        is_9_45_or_greater = isEqualsOrGreaterThan("9.45.00")
    }
}
