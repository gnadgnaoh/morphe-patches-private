package app.morphe.patches.shared.misc.xessex

import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.util.MethodUtil

/*
 * Structural queries used by the Xessex patches. They follow the DexKit queries of the
 * Xposed module: methods are found by what they invoke and which fields they use.
 */

internal val Method.isStatic get() = AccessFlags.STATIC.isSet(accessFlags)

internal val Method.isPublic get() = AccessFlags.PUBLIC.isSet(accessFlags)

internal val Instruction.methodRef: MethodReference?
    get() = (this as? ReferenceInstruction)?.reference as? MethodReference

internal val Instruction.fieldRef: FieldReference?
    get() = (this as? ReferenceInstruction)?.reference as? FieldReference

/** Methods invoked by this method, in order, with duplicates. */
internal fun Method.invokes(): List<MethodReference> =
    instructionsOrNull?.mapNotNull { it.methodRef } ?: emptyList()

/** The method that a reference resolves to, if its class is in the app. */
internal fun MethodReference.resolveOrNull(): Method? =
    classDefByOrNull(definingClass)?.methods?.firstOrNull { MethodUtil.methodSignaturesMatch(it, this) }

/** The mutable method of a method or method reference, to change its code. */
internal fun MethodReference.toMutable(): MutableMethod =
    mutableClassDefBy(definingClass).methods.firstOrNull { MethodUtil.methodSignaturesMatch(it, this) }
        ?: throw PatchException("Method not in the app: $this")

internal fun MethodReference.descriptor() =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

internal fun FieldReference.descriptor() = "$definingClass->$name:$type"

/** Distinct references by descriptor, which must be exactly one. */
internal fun List<MethodReference>.singleDistinct(what: String): MethodReference =
    distinctBy { it.descriptor() }.singleOrNull()
        ?: throw PatchException("$what: expected one method, found ${distinctBy { it.descriptor() }.size}")

internal fun List<FieldReference>.singleDistinctField(what: String): FieldReference =
    distinctBy { it.descriptor() }.singleOrNull()
        ?: throw PatchException("$what: expected one field, found ${distinctBy { it.descriptor() }.size}")

/** The register of a parameter, by its index in the parameter list, without the 'this' parameter. */
internal fun Method.parameterRegister(parameterIndex: Int): String {
    var register = if (isStatic) 0 else 1
    parameterTypes.take(parameterIndex).forEach { type ->
        register += if (type == "J" || type == "D") 2 else 1
    }
    return "p$register"
}

/** Java class name of a type descriptor, such as `com.example.Foo$Bar`. */
internal fun String.javaClassName() = removePrefix("L").removeSuffix(";").replace('/', '.')
