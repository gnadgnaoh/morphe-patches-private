package app.morphe.patches.music.layout.premium

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string
import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.util.matchAllMethodIndicesForEach
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.isStatic
import app.morphe.patches.shared.misc.xessex.resolveOrNull
import app.morphe.patches.shared.misc.xessex.singleDistinct
import app.morphe.patches.shared.misc.xessex.singleDistinctField
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val PREMIUM_TAB_ICON = "TAB_MUSIC_PREMIUM"

internal const val ACCOUNT_MENU_UPSELL_CASE = 104347096

private const val PIVOT_BAR_CONTROLLER = "com/google/android/apps/youtube/music/navigation/DefaultPivotBarController"

private val PRIMITIVES = setOf("V", "Z", "B", "C", "S", "I", "J", "F", "D")

private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN,
    Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
    Opcode.SGET, Opcode.SGET_WIDE, Opcode.SGET_OBJECT, Opcode.SGET_BOOLEAN,
    Opcode.SGET_BYTE, Opcode.SGET_CHAR, Opcode.SGET_SHORT,
)

private val FIELD_WRITES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN,
    Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
    Opcode.SPUT, Opcode.SPUT_WIDE, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN,
    Opcode.SPUT_BYTE, Opcode.SPUT_CHAR, Opcode.SPUT_SHORT,
)

/** A field the method reads or writes, in the order of its instructions. */
internal class FieldUse(val field: FieldReference, val write: Boolean)

internal fun Method.fieldUses(): List<FieldUse> = instructionsOrNull?.mapNotNull { instruction ->
    val field = instruction.fieldRef ?: return@mapNotNull null
    when (instruction.opcode) {
        in FIELD_READS -> FieldUse(field, false)
        in FIELD_WRITES -> FieldUse(field, true)
        else -> null
    }
} ?: emptyList()

internal fun Method.fieldReads() = fieldUses().filter { !it.write }.map { it.field }

/**
 * Builds the account menu, with the Music Premium offer.
 */
internal object AccountMenuFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(),
    strings = listOf("FEmusic_offline", "FEmusic_history"),
    filters = listOf(literal(ACCOUNT_MENU_UPSELL_CASE.toLong()))
)

/**
 * Builds the headers of Settings, with the Music Premium entry.
 */
internal object SettingsHeadersFingerprint : Fingerprint(
    strings = listOf("settings_header_paid_memberships")
)

/**
 * The data of the account menu, read by the account menu at least four times.
 */
internal fun accountMenuData(): MethodReference = run {
    AccountMenuFingerprint.originalMethod.invokes().filter {
        val returnType = it.returnType
        it.parameterTypes.size == 1 && returnType !in PRIMITIVES &&
            !returnType.startsWith("Ljava/") && !returnType.startsWith("Lj$/") &&
            it.resolveOrNull()?.let { method -> !method.isStatic && method.name != "<init>" } == true
    }.groupBy { it.descriptor() }.values.filter { it.size >= 4 }.singleOrNull()?.first()
        ?: throw PatchException("Account menu data not found")
}

/** Enum of the icons of the tabs, with the Music Premium tab icon. */
internal object IconEnumFingerprint : Fingerprint(
    strings = listOf(PREMIUM_TAB_ICON),
    custom = { _, classDef -> classDef.superclass == "Ljava/lang/Enum;" }
)

/**
 * Creates a tab of the navigation bar, with its title, its browse id and its icon.
 */
internal fun tabFactory(): Method = run {
    val icon = IconEnumFingerprint.originalClassDef.type
    val classes = LinkedHashSet<String>()
    Fingerprint(filters = listOf(string(PIVOT_BAR_CONTROLLER)))
        .matchAllMethodIndicesForEach(requireMatches = false) { _ -> classes += definingClass }
    classes.flatMap { classDefBy(it).methods }.filter {
        // Static before 9.50, an instance method since.
        it.parameterTypes.map { type -> type.toString() } ==
            listOf("Ljava/lang/String;", "Ljava/lang/String;", icon)
    }.singleOrNull() ?: throw PatchException("Tab factory not found")
}

/** The int value of an icon. */
internal fun iconValueField(): FieldReference = run {
    val icon = IconEnumFingerprint.originalClassDef.type
    tabFactory().fieldReads().filter { it.definingClass == icon && it.type == "I" }.singleDistinctField("Icon value")
}

/** The icon of a tab. */
internal fun tabIconField(): FieldReference = run {
    val uses = tabFactory().fieldUses()
    val read = uses.indexOfFirst { !it.write && it.field.descriptor() == iconValueField().descriptor() }
    uses.drop(read + 1).firstOrNull { it.write && it.field.type == "I" }?.field
        ?: throw PatchException("Tab icon not found")
}

/** The object that holds the icon of a tab. */
internal fun tabIconHolderField(): FieldReference = run {
    classDefBy(tabFactory().returnType).fields.singleOrNull {
        it.type == "Ljava/lang/Object;" && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("Tab icon holder not found")
}

/**
 * Stores the tabs of the navigation bar.
 */
internal fun tabListStore(): Method = run {
    val controller = tabFactory().definingClass
    val list = classDefBy(controller).fields.single { it.type == "Ljava/util/List;" }
    Fingerprint(
        parameters = listOf("Ljava/lang/Object;"),
        filters = listOf(fieldAccess(opcode = Opcode.IPUT_OBJECT, smali = list.descriptor())),
        custom = { method, _ -> method.name != "<init>" && method.name != "<clinit>" }
    ).originalMethod
}

/** The tabs of the result the tab list store gets. */
internal fun tabListSourceField(): FieldReference = run {
    val controller = tabFactory().definingClass
    val uses = tabListStore().fieldUses()
    val write = uses.indexOfFirst {
        it.write && it.field.definingClass == controller && it.field.type == "Ljava/util/List;"
    }
    if (write <= 0) throw PatchException("Tab list store writes no list")
    uses.take(write).lastOrNull {
        !it.write && it.field.definingClass != controller && it.field.type == "Ljava/lang/Object;"
    }?.field ?: throw PatchException("Tab list source not found")
}

/** The footer of the account menu, with the Music Premium offer. */
internal fun accountMenuFooterField(): FieldReference = run {
    val data = accountMenuData().returnType
    val reads = AccountMenuFingerprint.originalMethod.fieldReads()
    val intOwners = reads.filter { it.type == "I" }.map { it.definingClass }.toSet()
    reads.filter { it.definingClass == data && it.type in intOwners }.singleDistinctField("Account menu footer")
}

/** Which footer the account menu has. */
internal fun accountMenuFooterCaseField(): FieldReference = run {
    val footer = accountMenuFooterField().type
    AccountMenuFingerprint.originalMethod.fieldReads()
        .filter { it.definingClass == footer && it.type == "I" }
        .singleDistinctField("Account menu footer case")
}

/** The Music Premium membership of the account menu data. */
internal fun membershipField(): FieldReference = run {
    val owner = accountMenuData().definingClass
    val data = accountMenuData().returnType
    val title = SettingsHeadersFingerprint.originalMethod.invokes().filter {
        it.definingClass == owner && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/CharSequence;"
    }.singleDistinct("Membership title")
    (title.resolveOrNull() ?: throw PatchException("Membership title not in the app"))
        .fieldReads().filter { it.definingClass == data }.singleDistinctField("Membership")
}
