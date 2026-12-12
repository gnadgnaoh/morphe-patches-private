package app.morphe.patches.music.misc.audio

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.morphe.patches.music.layout.premium.accountMenuData
import app.morphe.patches.shared.misc.xessex.invokes

/**
 * Loads the playback response of a video, its first parameter.
 */
internal object VideoIdFingerprint : Fingerprint(
    filters = listOf(string("Null initialPlayabilityStatus"))
)

/**
 * Whether the account may play audio without video.
 */
internal object AudioOnlyRightFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf(),
    filters = listOf(
        methodCall(smali = "Lj\$/util/concurrent/ConcurrentHashMap;->get(Ljava/lang/Object;)Ljava/lang/Object;")
    ),
    custom = { method, _ ->
        val accountOwner = accountMenuData().definingClass
        method.invokes().any {
            it.definingClass == accountOwner && it.returnType == "Z" && it.parameterTypes.isEmpty()
        }
    }
)

private val externalSkipCalls = setOf(
    "Lj\$/util/concurrent/ConcurrentHashMap;->keySet()Ljava/util/Set;",
    "Lj\$/util/stream/Stream;->anyMatch(Ljava/util/function/Predicate;)Z",
    "Lj\$/util/Objects;->equals(Ljava/lang/Object;Ljava/lang/Object;)Z",
)

/**
 * Skips an item that an external controller, such as Android Auto, plays, unless it is blocked.
 */
internal object ExternalSkipFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    custom = { method, _ ->
        val calls = method.invokes().map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        calls.containsAll(externalSkipCalls)
    }
)
