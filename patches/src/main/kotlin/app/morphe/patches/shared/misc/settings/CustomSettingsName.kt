/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2691
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.shared.misc.settings


/**
 * Key of the Morphe entry added to the app settings screen. The entry declares its name in XML,
 * so renaming it is only possible after it is inflated, by looking it up with this key.
 */
internal const val SETTINGS_NAME_PREFERENCE_KEY = "morphe_settings_root"
