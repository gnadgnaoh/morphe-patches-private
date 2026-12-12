package app.morphe.patches.music.layout.premium

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.xessex.javaClassName
import app.morphe.patches.shared.misc.xessex.parameterRegister
import app.morphe.patches.shared.misc.xessex.toMutable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS = "Lapp/morphe/extension/music/patches/HidePremiumPromotionsPatch;"

val hidePremiumPromotionsPatch = patch(
    name = "Hide Premium promotions",
    description = "Removes the Upgrade tab, the Music Premium offer of the account menu and the Music Premium " +
        "entry of Settings from the data the server sends, so the app lays its screens out as if there were " +
        "no offer. The offer shown when you tap Download and the full screen Premium offer stay.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        fun constant(name: String, value: String) =
            Fingerprint(definingClass = EXTENSION_CLASS, name = name).method.returnEarly(value)

        // The Upgrade tab.
        val tabListSource = tabListSourceField()
        val tabIconHolder = tabIconHolderField()
        val tabIcon = tabIconField()
        val iconValue = iconValueField()
        constant("tabListClass", tabListSource.definingClass.javaClassName())
        constant("tabListField", tabListSource.name)
        constant("tabClass", tabFactory().returnType.javaClassName())
        constant("tabIconHolderField", tabIconHolder.name)
        constant("tabIconClass", tabIcon.definingClass.javaClassName())
        constant("tabIconField", tabIcon.name)
        constant("iconEnumClass", IconEnumFingerprint.originalClassDef.type.javaClassName())
        constant("iconValueField", iconValue.name)

        tabListStore().toMutable().apply {
            val register = parameterRegister(0)
            addInstructions(
                0,
                "invoke-static/range { $register .. $register }, $EXTENSION_CLASS->filterTabs(Ljava/lang/Object;)V"
            )
        }

        // The Music Premium offer of the account menu and the Music Premium entry of Settings.
        val footer = accountMenuFooterField()
        val footerCase = accountMenuFooterCaseField()
        val membership = membershipField()
        constant("accountMenuDataClass", footer.definingClass.javaClassName())
        constant("footerField", footer.name)
        constant("footerCaseClass", footerCase.definingClass.javaClassName())
        constant("footerCaseField", footerCase.name)
        constant("membershipField", membership.name)

        // The account menu and Settings read the data through other methods of its class as well,
        // so the data is filtered where it is returned, while either screen is being built.
        constant("accountMenuClass", AccountMenuFingerprint.originalMethod.definingClass.javaClassName())
        constant("accountMenuMethod", AccountMenuFingerprint.originalMethod.name)
        constant("settingsHeadersClass", SettingsHeadersFingerprint.originalMethod.definingClass.javaClassName())
        constant("settingsHeadersMethod", SettingsHeadersFingerprint.originalMethod.name)

        val data = accountMenuData()
        data.toMutable().apply {
            instructions.withIndex()
                .filter { (_, instruction) -> instruction.opcode == Opcode.RETURN_OBJECT }
                .map { it.index }.reversed().forEach { index ->
                    val register = (instructions.elementAt(index) as OneRegisterInstruction).registerA
                    addInstructionsAtControlFlowLabel(
                        index,
                        """
                            invoke-static/range { v$register .. v$register }, $EXTENSION_CLASS->withoutUpsellWhileBuilding(Ljava/lang/Object;)Ljava/lang/Object;
                            move-result-object v$register
                            check-cast v$register, ${data.returnType}
                        """
                    )
                }
        }
    }
}
