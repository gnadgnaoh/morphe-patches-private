package app.morphe.patches.googlephotos.misc.features

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.googlephotos.misc.extension.sharedExtensionPatch
import app.morphe.patches.googlephotos.shared.Constants.COMPATIBILITY_GOOGLE_PHOTOS
import app.morphe.patches.googlephotos.shared.Constants.PHOTOS_PACKAGE_NAME
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "Lapp/morphe/extension/googlephotos/patches/SpoofFeaturesPatch;"

private fun Int.has(flag: AccessFlags) = this and flag.value != 0

/**
 * Reads the Application class from the manifest, to spoof the device before any code of the app runs.
 */
private var applicationClassType: String? = null

private val applicationClassPatch = patch {
    execute {
        resourceXml("AndroidManifest.xml").use { manifest ->
            val name = manifest.elements("application").first().attribute("android:name")
                ?: throw PatchException("The manifest has no Application class")
            // Classes keep the original package name, whatever the package name of the app is.
            val className = if (name.startsWith(".")) PHOTOS_PACKAGE_NAME + name else name
            applicationClassType = "L${className.replace('.', '/')};"
        }
    }
}

/**
 * Ported from the Xessex module: the device is a 2016 Pixel (Pixel XL), and the device tier
 * of the app is the first Pixel tier (NEXUS_PRELOAD), which has unlimited storage.
 */
@Suppress("unused")
val spoofFeaturesPatch = patch(
    name = "Spoof features",
    description = "Makes Google Photos treat the phone as a 2016 Pixel, which unlocks Pixel features " +
            "including unlimited storage.",
) {
    compatibleWith(COMPATIBILITY_GOOGLE_PHOTOS)

    dependsOn(applicationClassPatch, sharedExtensionPatch)

    execute {
        // The device: set before the app reads it, in the constructor of the Application.
        val applicationType = applicationClassType!!
        val application = classDefBy(applicationType)
        val constructor = application.methods.firstOrNull { it.name == "<init>" && it.parameterTypes.isEmpty() }
            ?: throw PatchException("The Application class $applicationType has no constructor")
        mutableClassDefBy(application).methods.first {
            it.name == constructor.name && it.parameterTypes.isEmpty()
        }.addInstruction(0, "invoke-static { }, $EXTENSION_CLASS->spoofBuild()V")

        // The device tier.
        val tierType = DeviceTierEnumFingerprint.classDef.type

        // The only instance method that returns the tier: its class holds the supplier of the tier.
        val getter = Fingerprint(
            returnType = tierType,
            parameters = listOf(),
            custom = { method, _ ->
                !method.accessFlags.has(AccessFlags.STATIC) && !method.accessFlags.has(AccessFlags.ABSTRACT)
            },
        ).matchAll(1..1).single().method
        val ownerType = getter.definingClass

        // The supplier is the only class the constructor of the owner creates.
        val supplierType = classDefBy(ownerType).methods.filter { it.name == "<init>" }
            .flatMap { ctor ->
                ctor.implementation?.instructions?.mapNotNull { instruction ->
                    if (instruction.opcode != Opcode.INVOKE_DIRECT) return@mapNotNull null
                    instruction.getReference<MethodReference>()?.takeIf {
                        it.name == "<init>" && it.definingClass != "Ljava/lang/Object;" &&
                                it.definingClass != ownerType
                    }?.definingClass
                } ?: emptyList()
            }.distinct().singleOrNull()
            ?: throw PatchException("Could not find the supplier of the device tier of $ownerType")

        // The supplier computes the tier in its only instance method without parameters that returns an object.
        val supplier = classDefBy(supplierType)
        val compute = supplier.methods.filter {
            it.name != "<init>" && !it.accessFlags.has(AccessFlags.STATIC) &&
                    it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/Object;"
        }.singleOrNull() ?: throw PatchException("Could not find the computation of the device tier in $supplierType")

        mutableClassDefBy(supplier).methods.first {
            it.name == compute.name && it.parameterTypes.isEmpty() && it.returnType == compute.returnType
        }.apply {
            addInstructions(
                0,
                """
                    const-class t0, $ownerType
                    const-class t1, $tierType
                    invoke-static { p0, t0, t1 }, $EXTENSION_CLASS->getDeviceTier(Ljava/lang/Object;Ljava/lang/Class;Ljava/lang/Class;)Ljava/lang/Object;
                    move-result-object t0
                    if-eqz t0, :original
                    return-object t0
                """,
                ExternalLabel("original", getInstruction(0))
            )
        }
    }
}
