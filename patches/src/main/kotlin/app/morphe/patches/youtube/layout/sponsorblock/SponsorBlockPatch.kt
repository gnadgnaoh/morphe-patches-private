package app.morphe.patches.youtube.layout.sponsorblock

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.resources.addAppResources
import app.morphe.patches.all.misc.resources.addResourcesPatch
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.sponsorblock.SbPlaybackSpeedFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbSeekFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbTimeTickFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbVideoIdFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbVideoTimeCallerFingerprint
import app.morphe.patches.shared.misc.xessex.bridge
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.enumConstantField
import app.morphe.patches.shared.misc.xessex.enumHasConstants
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.invokeOf
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.methodRef
import app.morphe.patches.shared.misc.xessex.parameterRegister
import app.morphe.patches.shared.misc.xessex.singleDistinct
import app.morphe.patches.shared.misc.xessex.singleDistinctField
import app.morphe.patches.shared.misc.xessex.stringValue
import app.morphe.patches.shared.misc.xessex.toMutable
import app.morphe.patches.shared.misc.xessex.wrap
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.misc.settings.PreferenceScreen
import app.morphe.patches.youtube.misc.settings.settingsPatch
import app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE
import app.morphe.util.ResourceGroup
import app.morphe.util.copyResources
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val SB_EXTENSION_PACKAGE = "Lapp/morphe/extension/shared/xsb"
private const val EXTENSION_CLASS = "$SB_EXTENSION_PACKAGE/YouTubeSponsorBlock;"
internal const val SB_SETTINGS_PREFERENCE = "app.morphe.extension.shared.xsb.SbSettingsPreference"

internal val sponsorBlockResourcePatch = patch {
    dependsOn(addResourcesPatch)

    execute {
        addAppResources("sponsorblock")
        copyResources(
            "sponsorblock",
            ResourceGroup(
                "drawable",
                "xsb_logo.xml",
                "xsb_new_adjust.xml",
                "xsb_new_backward.xml",
                "xsb_new_compare.xml",
                "xsb_new_edit.xml",
                "xsb_new_forward.xml",
                "xsb_new_publish.xml",
                "xsb_voting.xml",
            )
        )
    }
}

private fun Fingerprint.parameter(index: Int) = originalMethod.parameterTypes[index].toString()

@Suppress("unused")
val sponsorBlockPatch = patch(
    name = "SponsorBlock",
    description = "Skips sponsored and other unwanted segments of videos with SponsorBlock, marks them on the seek bar, " +
            "shows a skip button and an undo toast, and lets you create and vote on segments.",
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        sponsorBlockResourcePatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE)

    execute {
        PreferenceScreen.SPONSORBLOCK.addPreferences(
            NonInteractivePreference(
                key = "xsb_settings",
                titleKey = "xsb_title",
                summaryKey = "xsb_settings_open",
                tag = SB_SETTINGS_PREFERENCE,
                selectable = true,
            )
        )

        // Player controller, playback and response.
        val tick = SbTimeTickFingerprint.originalMethod
        val controller = tick.definingClass
        val playback = SbTimeTickFingerprint.parameter(0)
        val videoTime = SbVideoTimeCallerFingerprint.originalMethod.invokes().filter {
            it.definingClass == controller && it.returnType == "J" && it.parameterTypes.isEmpty()
        }.singleDistinct("SponsorBlock video time")
        val currentPlayback = videoTime.toMutable().invokes().filter {
            it.definingClass == controller && it.parameterTypes.isEmpty() && it.returnType == playback
        }.singleDistinct("SponsorBlock current playback")
        val seek = SbSeekFingerprint.originalMethod
        val seekSource = seek.parameterTypes[1].toString()
        val seekSourceUnknown = enumConstantField(seekSource, "SEEK_SOURCE_UNKNOWN")
        val response = SbVideoIdFingerprint.parameter(0)
        val videoIdGetter = SbVideoIdFingerprint.originalMethod.invokes().filter {
            it.definingClass == response && it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty()
        }.singleDistinct("SponsorBlock video id getter")
        val playbackResponse = classDefBy(playback).methods.singleOrNull {
            it.returnType == response && it.parameterTypes.isEmpty()
        } ?: throw PatchException("SponsorBlock playback response getter not found")

        // Channel of the video.
        val channelIdGetter = SbChannelIdCallerFingerprint.originalMethod.let { method ->
            val instructions = method.instructionsOrNull?.toList().orEmpty().toList()
            val stringIndex = instructions.indexOfFirst {
                it.stringValue() == "com.google.android.apps.youtube.mdx.watch.LAST_MEALBAR_PROMOTED_LIVE_FEED_CHANNELS"
            }
            instructions.subList(maxOf(0, stringIndex - 20), maxOf(0, stringIndex)).mapNotNull { it.methodRef }.lastOrNull {
                it.definingClass == response && it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty()
            } ?: throw PatchException("SponsorBlock channel id getter not found")
        }
        val channelNameGetter = Fingerprint(
            strings = listOf("Person"),
            custom = { method, _ -> personNameGetter(method, response) != null }
        ).originalMethod.let { personNameGetter(it, response)!! }

        val ext = EXTENSION_CLASS
        val obj = "Ljava/lang/Object;"
        fun call(method: MethodReference) = "${invokeOf(method)} {p0}, ${method.descriptor()}"

        bridge(ext, "videoIdOf", listOf(obj), "Ljava/lang/String;", response, """
            check-cast p0, $response
            ${call(videoIdGetter)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "channelIdOf", listOf(obj), "Ljava/lang/String;", response, """
            check-cast p0, $response
            ${call(channelIdGetter)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "channelNameOf", listOf(obj), "Ljava/lang/String;", response, """
            check-cast p0, $response
            ${call(channelNameGetter)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "playbackResponseOf", listOf(obj), obj, playback, """
            check-cast p0, $playback
            ${call(playbackResponse)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "videoTimeOf", listOf(obj), "J", controller, """
            const/4 v1, 0x0
            check-cast p0, $controller
            ${call(videoTime)}
            move-result-wide v0
            return-wide v0
        """)
        bridge(ext, "currentPlaybackOf", listOf(obj), obj, controller, """
            check-cast p0, $controller
            ${call(currentPlayback)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "seekTo", listOf(obj, "J"), "Z", controller, """
            check-cast p0, $controller
            sget-object v0, $seekSourceUnknown
            ${invokeOf(seek)} {p0, p1, p2, v0}, ${seek.descriptor()}
            move-result v0
            return v0
        """)

        // Seek bar.
        val seekbarDraw = SbSeekbarDrawFingerprint.method
        val seekbar = seekbarDraw.definingClass
        val barField = SbSeekbarDrawFingerprint.instructionMatches.first().fieldReference
        val thumbY = SbSeekbarDrawFingerprint.originalMethod.invokes().filter {
            it.definingClass == seekbar && it.returnType == "F" && it.parameterTypes.isEmpty() &&
                    classDefBy(seekbar).methods.any { m ->
                        m.name == it.name && m.parameterTypes.isEmpty() && AccessFlags.PRIVATE.isSet(m.accessFlags)
                    }
        }.singleDistinct("SponsorBlock seek bar thumb")
        val lengthField = classDefBy(seekbar).methods.filter { method ->
            method.returnType == "V" && method.parameterTypes.isEmpty() &&
                    method.invokes().any { it.descriptor() == "Landroid/graphics/Rect;->set(Landroid/graphics/Rect;)V" }
        }.flatMap { method ->
            method.instructionsOrNull?.toList().orEmpty().filter { it.opcode == Opcode.IPUT_WIDE }.mapNotNull { it.fieldRef }
                .filter { it.type == "J" && it.definingClass != seekbar }
        }.singleDistinctField("SponsorBlock video length")
        val lengthHolder = classDefBy(seekbar).fields.singleOrNull { it.type == lengthField.definingClass }
            ?: throw PatchException("SponsorBlock video length holder not found")

        bridge(ext, "seekbarLength", listOf(obj), "J", seekbar, """
            const/4 v1, 0x0
            check-cast p0, $seekbar
            iget-object p0, p0, $seekbar->${lengthHolder.name}:${lengthHolder.type}
            iget-wide v0, p0, ${lengthField.descriptor()}
            return-wide v0
        """)
        bridge(ext, "seekbarBar", listOf(obj), "Landroid/graphics/Rect;", seekbar, """
            check-cast p0, $seekbar
            iget-object p0, p0, ${barField.descriptor()}
            return-object p0
        """)

        // Hooks.
        SbTimeTickFingerprint.method.wrap(
            after = "invoke-static/range {p0 .. p5}, $ext->onTick(${obj}${obj}JJ)V"
        )

        SbPlaybackSpeedFingerprint.method.addInstructions(
            0,
            "invoke-static {p1}, $ext->setPlaybackSpeed(F)V"
        )

        SbVideoIdFingerprint.method.apply {
            val register = parameterRegister(0)
            addInstructions(0, "invoke-static/range {$register .. $register}, $ext->onVideoResponse($obj)V")
        }

        seekbarDraw.wrap(
            before = "invoke-static {p0, p1}, $ext->seekbarDrawStart(${obj}Landroid/graphics/Canvas;)V",
            after = "invoke-static {}, $ext->seekbarDrawEnd()V"
        )
        thumbY.toMutable().wrap(
            after = "invoke-static {p0, v0}, $ext->onThumbY(${obj}F)V"
        )

        val playerTypeEnum = SbPlayerTypeEnumFingerprint.originalClassDef.type
        classDefBy(PLAYER_VIEW_CLASS).methods.singleOrNull {
            it.returnType == "V" && it.parameterTypes.size == 1 && it.parameterTypes.first().toString() == playerTypeEnum
        }?.let { mutableMethodOf(it) }?.wrap(
            before = "invoke-static {p0, p1}, $ext->onPlayerType(Landroid/view/View;$obj)V",
            after = "invoke-static {}, $ext->afterPlayerType()V"
        ) ?: throw PatchException("SponsorBlock player type setter not found")

        val controlsField = SbControlsInflateFingerprint.instructionMatches.last().fieldReference
        SbControlsInflateFingerprint.method.wrap(
            after = """
                iget-object v0, p0, ${controlsField.descriptor()}
                invoke-static {v0}, $ext->onControlsInflated(Landroid/view/View;)V
            """
        )

        SbTotalTimeFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p3}, $ext->totalTime(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;
                move-result-object p3
            """
        )

        // Downloads.
        val offlineAction = SbOfflineActionFingerprint.method
        val idIndex = offlineAction.parameterTypes.indexOfFirst { it.toString() == "Ljava/lang/String;" }
        val actionIndex = offlineAction.parameterTypes.indices.singleOrNull {
            enumHasConstants(offlineAction.parameterTypes[it].toString(), "ACTION_ADD", "ACTION_REMOVE")
        } ?: throw PatchException("SponsorBlock offline action parameter not found")
        offlineAction.apply {
            val id = parameterRegister(idIndex)
            val action = parameterRegister(actionIndex)
            addInstructions(
                0,
                """
                    invoke-static/range {$id .. $id}, $ext->setOfflineActionId(Ljava/lang/String;)V
                    invoke-static/range {$action .. $action}, $ext->onOfflineAction($obj)V
                """
            )
        }

        val save = SbOfflineGateFingerprint.originalMethod.invokes().filter {
            it.returnType == "V" && it.parameterTypes.size >= 5 && it.parameterTypes.first().toString() == "Ljava/lang/String;"
        }.singleDistinct("SponsorBlock offline save")
        val queue = classDefBy(save.definingClass).methods.singleOrNull { method ->
            method.returnType == "V" && method.parameterTypes.firstOrNull()?.toString() == "Ljava/lang/String;" &&
                    method.parameterTypes.any { it.toString() == "[B" }
        } ?: throw PatchException("SponsorBlock offline queue not found")
        mutableMethodOf(queue).apply {
            val id = parameterRegister(0)
            addInstructions(0, "invoke-static/range {$id .. $id}, $ext->onOfflineQueue(Ljava/lang/String;)V")
        }
    }
}

private fun mutableMethodOf(method: com.android.tools.smali.dexlib2.iface.Method) =
    app.morphe.patcher.patch.mutableClassDefBy(method.definingClass).methods.first {
        com.android.tools.smali.dexlib2.util.MethodUtil.methodSignaturesMatch(it, method)
    }

/** The getter of the response called within 5 instructions after the string "Person", if any. */
private fun personNameGetter(method: com.android.tools.smali.dexlib2.iface.Method, response: String): MethodReference? {
    val instructions = method.implementation?.instructions?.toList() ?: return null
    instructions.forEachIndexed { index, instruction ->
        if (instruction.stringValue() == "Person") {
            instructions.subList(index + 1, minOf(instructions.size, index + 6)).mapNotNull { it.methodRef }.lastOrNull {
                it.definingClass == response && it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty()
            }?.let { return it }
        }
    }
    return null
}
