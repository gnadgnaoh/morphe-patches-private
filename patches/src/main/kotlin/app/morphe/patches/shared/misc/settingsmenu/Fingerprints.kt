/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2029
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.shared.misc.settingsmenu

import app.morphe.patcher.Fingerprint
import com.android.tools.smali.dexlib2.AccessFlags

internal const val PREFERENCE_CLASS = "Landroidx/preference/Preference;"
internal const val PREFERENCE_GROUP_CLASS = "Landroidx/preference/PreferenceGroup;"

/**
 * Preference.setTitle(CharSequence). setSummary shares the parameter type but is not final.
 */
internal object PreferenceSetTitleFingerprint : Fingerprint(
    definingClass = PREFERENCE_CLASS,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Ljava/lang/CharSequence;"),
    returnType = "V",
)

/**
 * PreferenceGroup.findPreference(CharSequence). The only method with this signature.
 */
internal object PreferenceGroupFindPreferenceFingerprint : Fingerprint(
    definingClass = PREFERENCE_GROUP_CLASS,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Ljava/lang/CharSequence;"),
    returnType = PREFERENCE_CLASS
)
