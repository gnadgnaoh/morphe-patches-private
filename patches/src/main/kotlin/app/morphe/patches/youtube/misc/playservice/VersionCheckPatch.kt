@file:Suppress("ktlint:standard:property-naming")

package app.morphe.patches.youtube.misc.playservice

import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.patch
import kotlin.properties.Delegates

// Use notNull delegate so an exception is thrown if these fields are accessed before they are set.

var is_20_31_or_greater : Boolean by Delegates.notNull()
    private set
var is_21_30_or_greater : Boolean by Delegates.notNull()
    private set
var is_21_34_or_greater : Boolean by Delegates.notNull()
    private set
var is_21_39_or_greater : Boolean by Delegates.notNull()
    private set
var is_21_45_or_greater : Boolean by Delegates.notNull()
    private set

val versionCheckPatch = patch {
    execute {
        val versionName = packageMetadata.versionName
        fun isEqualsOrGreaterThan(version: String): Boolean {
            return versionName >= version
        }

        is_20_31_or_greater = isEqualsOrGreaterThan("20.31.00")
        is_21_30_or_greater = isEqualsOrGreaterThan("21.30.000")
        is_21_34_or_greater = isEqualsOrGreaterThan("21.34.000")
        is_21_39_or_greater = isEqualsOrGreaterThan("21.39.000")
        is_21_45_or_greater = isEqualsOrGreaterThan("21.45.00")
    }
}
