/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2618
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.shared.misc.potoken

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.InstallerType
import app.morphe.patcher.patch.PatchAvailability
import app.morphe.patcher.patch.PatchDefinition
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.registersUsed
import app.morphe.patches.all.misc.clone.setOrGetFallbackPackageName
import app.morphe.patches.shared.misc.settings.preference.BasePreferenceScreen
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import java.util.logging.Logger

private const val EXTENSION_CLASS = "Lapp/morphe/extension/shared/patches/PoTokenProviderPatch;"

/**
 * @param microGMakesTokens If Morphe MicroG can make the tokens of the app. If not, only PotHelper is used.
 */
internal fun poTokenProviderPatch(
    originalAppPackageName: String,
    microGMakesTokens: Boolean,
    preferenceScreen: BasePreferenceScreen.Screen,
    block: PatchDefinition.() -> Unit,
    executeBlock: () -> Unit = {},
) = patch(
    name = "PoToken provider",
    description = "Gets the PoToken that playback needs from Morphe MicroG 8 (YouTube only) or PotHelper."
) {
    // The execute block still has to check the package name, because the CLI does not report one.
    availability { installer, _ ->
        when (installer) {
            InstallerType.MOUNT -> PatchAvailability.UNAVAILABLE
            InstallerType.STANDARD, InstallerType.SHIZUKU -> PatchAvailability.ENABLED
        }
    }

    block()

    execute {
        val isRootInstall = setOrGetFallbackPackageName(originalAppPackageName) == originalAppPackageName
        if (isRootInstall) {
            return@execute Logger.getLogger(this::class.java.name).info(
                "PoToken provider is not required for root installation. No changes applied."
            )
        }

        ServiceBindIntentUtilsFingerprint.let {
            it.method.apply {
                val serviceActionMatch = it.instructionMatches[2]
                val serviceActionIndex = serviceActionMatch.index
                val serviceActionRegister = serviceActionMatch.instruction.registersUsed[2]

                val authoritiesMatch = it.instructionMatches[3]
                val authoritiesIndex = authoritiesMatch.index
                val authoritiesRegister = authoritiesMatch.instruction.registersUsed[1]

                addInstructionsAtControlFlowLabel(
                    authoritiesIndex,
                    """
                        invoke-static { v$serviceActionRegister, v$authoritiesRegister }, $EXTENSION_CLASS->overrideAuthorities(Ljava/lang/String;Landroid/net/Uri;)Landroid/net/Uri;
                        move-result-object v$authoritiesRegister
                    """
                )

                addInstructionsAtControlFlowLabel(
                    serviceActionIndex,
                    """
                        invoke-static { v$serviceActionRegister }, $EXTENSION_CLASS->overrideServiceAction(Ljava/lang/String;)Ljava/lang/String;
                        move-result-object v$serviceActionRegister
                    """
                )
            }
        }

        // The token service is started for the first token, which can take longer than the app waits.
        // The app does not ask again, and playback then stops after a minute. Not required to patch.
        RequestPoTokenFingerprint.let {
            it.methodOrNull?.apply {
                it.instructionMatches.take(2).asReversed().forEach { timeoutMatch ->
                    val timeoutRegister = getInstruction<TwoRegisterInstruction>(timeoutMatch.index).registerA

                    addInstructions(
                        timeoutMatch.index + 1,
                        """
                            invoke-static { v$timeoutRegister }, $EXTENSION_CLASS->overrideTokenTimeout(I)I
                            move-result v$timeoutRegister
                        """
                    )
                }
            }
        }

        preferenceScreen.addPreferences(
            PreferenceScreenPreference(
                key = "morphe_potoken_provider_screen",
                sorting = PreferenceScreenPreference.Sorting.UNSORTED,
                preferences = setOfNotNull(
                    // The summary is set by the extension.
                    SwitchPreference(
                        key = "morphe_external_potoken_provider",
                        tag = "app.morphe.extension.shared.settings.preference.ExternalPoTokenProviderPreference"
                    ),
                    if (microGMakesTokens) {
                        SwitchPreference("morphe_external_potoken_provider_prefer_pothelper", summary = true)
                    } else {
                        null
                    },
                    NonInteractivePreference(
                        key = "morphe_external_potoken_provider_about",
                        tag = "app.morphe.extension.shared.settings.preference.ExternalPoTokenProviderAboutPreference",
                        selectable = true,
                    )
                )
            )
        )

        executeBlock()
    }
}
