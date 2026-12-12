package app.morphe.patches.music.layout.sponsorblock

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.sponsorblock.SbPlaybackSpeedFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbSeekFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbTimeTickFingerprint
import app.morphe.patches.shared.misc.sponsorblock.SbVideoIdFingerprint
import app.morphe.patches.shared.misc.xessex.bridge
import app.morphe.patches.shared.misc.xessex.descriptor
import app.morphe.patches.shared.misc.xessex.enumConstantField
import app.morphe.patches.shared.misc.xessex.fieldRef
import app.morphe.patches.shared.misc.xessex.invokeOf
import app.morphe.patches.shared.misc.xessex.invokes
import app.morphe.patches.shared.misc.xessex.isPublic
import app.morphe.patches.shared.misc.xessex.isStatic
import app.morphe.patches.shared.misc.xessex.parameterRegister
import app.morphe.patches.shared.misc.xessex.singleDistinct
import app.morphe.patches.shared.misc.xessex.singleDistinctField
import app.morphe.patches.shared.misc.xessex.wrap
import app.morphe.patches.youtube.layout.sponsorblock.SB_EXTENSION_PACKAGE
import app.morphe.patches.youtube.layout.sponsorblock.SB_SETTINGS_PREFERENCE
import app.morphe.patches.youtube.layout.sponsorblock.sponsorBlockResourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "$SB_EXTENSION_PACKAGE/MusicSponsorBlock;"
private const val CONFIG_CLASS = "$SB_EXTENSION_PACKAGE/SbConfig;"

@Suppress("unused")
val musicSponsorBlockPatch = patch(
    name = "SponsorBlock",
    description = "Skips the non-music parts of songs and videos with SponsorBlock and marks them on the seek bar.",
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        sponsorBlockResourcePatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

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
        mutableClassDefBy(CONFIG_CLASS).methods.first { it.name == "isMusic" }.returnEarly(true)

        // Player controller, playback and response.
        val tick = SbTimeTickFingerprint.originalMethod
        val controller = tick.definingClass
        val playback = tick.parameterTypes.first().toString()
        val controllerClass = classDefBy(controller)
        fun publicNoArgs(method: MethodReference, returnType: String) =
            method.definingClass == controller && method.parameterTypes.isEmpty() && method.returnType == returnType &&
                    controllerClass.methods.any { it.name == method.name && it.parameterTypes.isEmpty() && it.isPublic }
        val videoTime = controllerClass.methods.filter { method ->
            method.returnType == "J" && method.parameterTypes.isEmpty() && method.isPublic &&
                    method.invokes().any { publicNoArgs(it, playback) }
        }.singleOrNull() ?: throw PatchException("SponsorBlock video time not found")
        val currentPlayback = videoTime.invokes().filter { publicNoArgs(it, playback) }
            .singleDistinct("SponsorBlock current playback")
        val seek = SbSeekFingerprint.originalMethod
        val seekSourceUnknown = enumConstantField(seek.parameterTypes[1].toString(), "SEEK_SOURCE_UNKNOWN")
        val response = SbVideoIdFingerprint.originalMethod.parameterTypes.first().toString()
        val videoIdGetter = SbVideoIdFingerprint.originalMethod.invokes().filter {
            it.definingClass == response && it.returnType == "Ljava/lang/String;" && it.parameterTypes.isEmpty()
        }.singleDistinct("SponsorBlock video id getter")
        val playbackResponse = classDefBy(playback).methods.singleOrNull {
            it.returnType == response && it.parameterTypes.isEmpty()
        } ?: throw PatchException("SponsorBlock playback response getter not found")
        // The length of the response, found by its implementation that converts to milliseconds.
        val lengthImplementation = Fingerprint(
            returnType = "J",
            parameters = listOf(),
            custom = { method, classDef ->
                classDef.interfaces.contains(response) &&
                        method.invokes().any { it.definingClass == "Ljava/util/concurrent/TimeUnit;" && it.name == "toMillis" }
            }
        ).originalMethod
        val videoLength = classDefBy(response).methods.singleOrNull {
            it.name == lengthImplementation.name && it.returnType == "J" && it.parameterTypes.isEmpty()
        } ?: throw PatchException("SponsorBlock video length getter not found")

        val ext = EXTENSION_CLASS
        val obj = "Ljava/lang/Object;"
        fun call(method: MethodReference) = "${invokeOf(method)} {p0}, ${method.descriptor()}"

        bridge(ext, "videoIdOf", listOf(obj), "Ljava/lang/String;", response, """
            check-cast p0, $response
            ${call(videoIdGetter)}
            move-result-object p0
            return-object p0
        """)
        bridge(ext, "videoLengthOf", listOf(obj), "J", response, """
            const/4 v1, 0x0
            check-cast p0, $response
            ${call(videoLength)}
            move-result-wide v0
            return-wide v0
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

        val rectField = MusicSbTimeBarMeasureFingerprint.originalMethod.instructionsOrNull?.toList().orEmpty()
            .filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.fieldRef }
            .filter { it.type == "Landroid/graphics/Rect;" }
            .singleDistinctField("SponsorBlock time bar rectangle")
        bridge(ext, "timeBarRect", listOf(obj), "Landroid/graphics/Rect;", MUSIC_TIME_BAR_CLASS, """
            check-cast p0, $MUSIC_TIME_BAR_CLASS
            iget-object p0, p0, ${rectField.descriptor()}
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

        MusicSbTimeBarDrawFingerprint.method.addInstructions(
            0,
            "invoke-static {p0, p1}, $ext->drawTimeBar(${obj}Landroid/graphics/Canvas;)V"
        )

        // Downloads.
        MusicSbOfflineSaveFingerprint.method.apply {
            val idField = classDefBy(definingClass).fields.singleOrNull { it.type == "Ljava/lang/String;" }
                ?: throw PatchException("SponsorBlock offline save video id not found")
            if (isStatic) throw PatchException("SponsorBlock offline save is static")
            wrap(
                before = """
                    iget-object v0, p0, $definingClass->${idField.name}:Ljava/lang/String;
                    invoke-static {v0}, $ext->onOfflineSave(Ljava/lang/String;)V
                """
            )
        }
        MusicSbOfflineRedownloadFingerprint.method.apply {
            val id = parameterRegister(0)
            addInstructions(0, "invoke-static/range {$id .. $id}, $ext->onOfflineSave(Ljava/lang/String;)V")
        }
        MusicSbOfflineRemoveFingerprint.method.apply {
            val id = parameterRegister(0)
            addInstructions(0, "invoke-static/range {$id .. $id}, $ext->onOfflineRemove(Ljava/lang/String;)V")
        }
    }
}
