package app.morphe.patches.shared.misc.xessex

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags

/*
 * Bytecode counterparts of the Xposed hooks of the Xessex module.
 */

private fun registerSize(type: String) = if (type == "J" || type == "D") 2 else 1

private fun moveResult(returnType: String, register: String) = when (returnType.first()) {
    'V' -> ""
    'J', 'D' -> "move-result-wide $register"
    'L', '[' -> "move-result-object $register"
    else -> "move-result $register"
}

private fun returnOf(returnType: String, register: String) = when (returnType.first()) {
    'V' -> "return-void"
    'J', 'D' -> "return-wide $register"
    'L', '[' -> "return-object $register"
    else -> "return $register"
}

private fun range(first: Int, count: Int) = if (count == 0) "{}" else "{p$first .. p${first + count - 1}}"

private fun flagsOf(accessFlags: Int) = AccessFlags.getAccessFlagsForMethod(accessFlags).toList()

/**
 * Runs [before] and [after] around the original code of this method, like an Xposed hook that calls proceed.
 * The original method is kept under another name and the method is replaced by one that calls it.
 * In [after], v0 (and v1 for wide values) holds the result. The parameters are p0 and up, as in the original.
 */
internal fun MutableMethod.wrap(before: String = "", after: String = "") {
    if (name == "<init>" || name == "<clinit>") throw PatchException("Cannot wrap a constructor: $this")
    val classDef = mutableClassDefBy(definingClass)
    val originalName = name
    val flags = accessFlags
    val parameters = parameterTypes.map { it.toString() }
    val static = AccessFlags.STATIC.isSet(flags)
    val renamed = "$originalName\$xsb"

    classDef.methods.remove(this)
    name = renamed
    classDef.methods.add(this)

    val invoke = when {
        static -> "invoke-static/range"
        AccessFlags.PRIVATE.isSet(flags) -> "invoke-direct/range"
        else -> "invoke-virtual/range"
    }
    val count = parameters.sumOf(::registerSize) + if (static) 0 else 1
    val call = "$invoke ${range(0, count)}, $definingClass->$renamed(${parameters.joinToString("")})$returnType"

    classDef.addMethod(
        name = originalName,
        accessFlags = flagsOf(flags and (AccessFlags.SYNTHETIC.value or AccessFlags.BRIDGE.value).inv()),
        parameters = parameters,
        returnType = returnType,
        smali = """
            $before
            $call
            ${moveResult(returnType, "v0")}
            $after
            ${returnOf(returnType, "v0")}
        """
    )
}

/**
 * Gives a stub method of an extension class the body [smali], run in the class [ownerType] of the app,
 * which can use the private members of that class. The stub keeps its signature, so the parameters are p0 and up.
 */
internal fun bridge(
    extensionClass: String,
    name: String,
    parameters: List<String>,
    returnType: String,
    ownerType: String,
    smali: String,
) {
    val owner = mutableClassDefBy(ownerType)
    owner.accessFlags = (owner.accessFlags or AccessFlags.PUBLIC.value) and
            (AccessFlags.PRIVATE.value or AccessFlags.PROTECTED.value).inv()
    val helper = "xsb\$$name"
    owner.addMethod(
        name = helper,
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        parameters = parameters,
        returnType = returnType,
        smali = smali,
    )

    val extension = mutableClassDefBy(extensionClass)
    val stub = extension.methods.firstOrNull { it.name == name && it.parameterTypes.size == parameters.size }
        ?: throw PatchException("Extension method not found: $extensionClass->$name")
    extension.methods.remove(stub)
    val signature = "(${parameters.joinToString("")})$returnType"
    extension.addMethod(
        name = name,
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        parameters = parameters,
        returnType = returnType,
        smali = """
            ${if (registerSize(returnType) == 2) "const/4 v1, 0x0" else ""}
            invoke-static/range ${range(0, parameters.sumOf(::registerSize))}, $ownerType->$helper$signature
            ${moveResult(returnType, "v0")}
            ${returnOf(returnType, "v0")}
        """
    )
}

/** The invoke opcode for a call to [method] from another class. */
internal fun invokeOf(method: com.android.tools.smali.dexlib2.iface.reference.MethodReference): String {
    val resolved = method.resolveOrNull()
    val classDef = app.morphe.patcher.patch.classDefByOrNull(method.definingClass)
    return when {
        resolved != null && resolved.isStatic -> "invoke-static"
        classDef != null && AccessFlags.INTERFACE.isSet(classDef.accessFlags) -> "invoke-interface"
        resolved != null && AccessFlags.PRIVATE.isSet(resolved.accessFlags) -> "invoke-direct"
        else -> "invoke-virtual"
    }
}

/** The static field of an enum class that holds the constant named [constant]. */
internal fun enumConstantField(enumType: String, constant: String): String {
    val classDef = app.morphe.patcher.patch.classDefBy(enumType)
    val init = classDef.methods.first { it.name == "<clinit>" }
    val instructions = init.instructionsOrNull?.toList() ?: throw PatchException("No enum initializer: $enumType")
    val start = instructions.indexOfFirst {
        val reference = (it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference
        reference is com.android.tools.smali.dexlib2.iface.reference.StringReference && reference.string == constant
    }
    if (start < 0) throw PatchException("Enum constant $constant not found in $enumType")
    val field = instructions.drop(start).firstOrNull {
        it.opcode == com.android.tools.smali.dexlib2.Opcode.SPUT_OBJECT && it.fieldRef?.type == enumType
    }?.fieldRef ?: throw PatchException("Enum field of $constant not found in $enumType")
    return field.descriptor()
}

/** Whether an enum class defines all the given constant names. */
internal fun enumHasConstants(enumType: String, vararg constants: String): Boolean {
    val classDef = app.morphe.patcher.patch.classDefByOrNull(enumType) ?: return false
    val strings = classDef.methods.firstOrNull { it.name == "<clinit>" }?.instructionsOrNull?.mapNotNull {
        ((it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference
                as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string
    }?.toSet() ?: return false
    return constants.all { it in strings }
}

/** The string of a const-string instruction, or null. */
internal fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.stringValue(): String? =
    ((this as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference
            as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string
