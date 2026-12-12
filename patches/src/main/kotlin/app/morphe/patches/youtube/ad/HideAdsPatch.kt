package app.morphe.patches.youtube.ad

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.parameterRegister
import app.morphe.patches.shared.misc.xessex.singleDistinctField
import app.morphe.patches.shared.misc.xessex.toMutable
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val EXTENSION_CLASS = "Lapp/morphe/extension/youtube/patches/ads/HideAdsPatch;"

private const val CLIENT_INFO =
    $$"Lcom/google/protos/youtube/api/innertube/InnertubeContext$ClientInfo;"
private const val INNERTUBE_CONTEXT =
    $$"Lcom/google/protos/youtube/api/innertube/InnertubeContext$InnerTubeContext;"

val hideAdsPatch = patch(
    name = "Hide ads",
    description = "Requests YouTube as Android Automotive, which YouTube serves without ads, and answers every " +
        "ad opportunity with no ad slots, so the ads YouTube still sends are never set up. " +
        "The guide menu keeps the real device name.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(COMPATIBILITY_YOUTUBE)

    execute {
        // Ad opportunities get no ad slots.
        AdOpportunityFingerprint.method.apply {
            val slots = parameterTypes.indexOfFirst { it.toString() == "Ljava/util/function/Supplier;" }
            if (slots < 0) throw PatchException("Ad opportunity has no slot supplier")
            val register = parameterRegister(slots)
            addInstructions(
                0,
                """
                    invoke-static {}, $EXTENSION_CLASS->noAdSlots()Ljava/util/function/Supplier;
                    move-result-object $register
                """
            )
        }

        // No ads are scheduled for a video.
        PlayerAdScheduleFingerprint.method.addInstructions(
            0,
            """
                invoke-static {}, Lj${'$'}/util/Optional;->empty()Lj${'$'}/util/Optional;
                move-result-object v0
                return-object v0
            """
        )

        // The operating system name of the device info, copied into the client info of every request.
        val deviceOsNameField = DeviceInfoInitFingerprint.method.instructions.toList().let { code ->
            val at = code.indices.singleOrNull { index ->
                val instruction = code[index]
                instruction.opcode == Opcode.CONST_STRING &&
                    ((instruction as ReferenceInstruction).reference as StringReference).string == "Android"
            } ?: throw PatchException("Device info sets no Android name")
            val write = code[at + 1]
            if (write.opcode != Opcode.IPUT_OBJECT) throw PatchException("Android name is not stored")
            write.fieldRef!!
        }

        val deviceInfoClass = DeviceInfoInitFingerprint.originalClassDef
        val clientInfoBuild = deviceInfoClass.methods.filter { method ->
            method.implementation?.instructions?.any {
                it.opcode == Opcode.IGET_OBJECT && it.fieldRef?.descriptor() == deviceOsNameField.descriptor()
            } == true
        }.singleOrNull() ?: throw PatchException("Client info build not found")

        val clientInfoBuildMethod = clientInfoBuild.toMutable()

        val osNameField = clientInfoBuildMethod.instructions.toList().let { code ->
            val at = code.indices.singleOrNull { index ->
                code[index].opcode == Opcode.IGET_OBJECT &&
                    code[index].fieldRef?.descriptor() == deviceOsNameField.descriptor()
            } ?: throw PatchException("Client info build reads no operating system name")
            val write = code[at + 1]
            if (write.opcode != Opcode.IPUT_OBJECT) throw PatchException("Operating system name is not copied")
            val field = write.fieldRef!!
            if (field.definingClass != CLIENT_INFO || field.type != "Ljava/lang/String;") {
                throw PatchException("Operating system name is copied to ${field.descriptor()}")
            }
            val register = (code[at] as TwoRegisterInstruction).registerA
            clientInfoBuildMethod.addInstructions(
                at + 1,
                """
                    invoke-static/range { v$register .. v$register }, $EXTENSION_CLASS->spoofOsName(Ljava/lang/String;)Ljava/lang/String;
                    move-result-object v$register
                """
            )
            field
        }

        // The guide request keeps the real name, so the guide menu lists what the device supports.
        val guideRequestType = GuideRequestFingerprint.originalClassDef.type
        val requestContexts = mutableListOf<Method>()
        var type: String? = guideRequestType
        while (type != null) {
            val classDef = classDefByOrNull(type) ?: break
            requestContexts += classDef.methods.filter { method ->
                method.returnType == "V" && method.parameterTypes.size == 1 &&
                    method.invokes().any { it.definingClass == CLIENT_INFO && it.name == "getDefaultInstance" }
            }
            type = classDef.superclass
        }
        val requestContext = requestContexts.singleOrNull()?.toMutable()
            ?: throw PatchException("Request context: found ${requestContexts.size} methods")

        val contextWrites = requestContext.instructions.withIndex().filter { (_, instruction) ->
            instruction.opcode == Opcode.IPUT_OBJECT && instruction.fieldRef?.let {
                it.definingClass == INNERTUBE_CONTEXT && it.type == CLIENT_INFO
            } == true
        }
        contextWrites.map { it.value.fieldRef!! }.singleDistinctField("Context client info")
        contextWrites.reversed().forEach { (index, instruction) ->
            val register = (instruction as TwoRegisterInstruction).registerA
            requestContext.addInstructions(
                index,
                "invoke-static/range { v$register .. v$register }, " +
                    "$EXTENSION_CLASS->setContextClientInfo(Ljava/lang/Object;)V"
            )
        }
        requestContext.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setRequest(Ljava/lang/Object;)V"
        )

        Fingerprint(definingClass = EXTENSION_CLASS, name = "guideRequestClass")
            .method.returnEarly(guideRequestType.removePrefix("L").removeSuffix(";").replace('/', '.'))
        Fingerprint(definingClass = EXTENSION_CLASS, name = "osNameField")
            .method.returnEarly(osNameField.name)
    }
}
