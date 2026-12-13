package app.morphe.patches.googlephotos.misc.gms

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

// Taken from De-Vanced: https://github.com/RookieEnough/De-Vanced

/**
 * The Google Play services availability check bundled in Photos, which rejects the signature of GmsCore.
 */
internal object IsGooglePlayServicesAvailableFingerprint : Fingerprint(
    returnType = "I",
    parameters = listOf("L", "I"),
    strings = listOf(
        "com.google.android.gms.version",
        "com.google.app.id",
    ),
)

internal object IpProtectionManagerImplFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(
        string("IpProtectionManagerImpl")
    )
)

/**
 * Asks Play services if the device is compliant. GmsCore answering "not compliant" closes the app.
 */
internal object IpProtectionCheckFingerprint : Fingerprint(
    classFingerprint = IpProtectionManagerImplFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "L",
    parameters = listOf("L"), // Executor.
    filters = listOf(
        // Server flag that turns on the check.
        methodCall(
            parameters = listOf(),
            returnType = "Z",
            opcode = Opcode.INVOKE_INTERFACE
        ),
        // Returns an immediate future of false when the check is turned off.
        fieldAccess(
            definingClass = "Ljava/lang/Boolean;",
            name = "FALSE",
            opcode = Opcode.SGET_OBJECT
        ),
        methodCall(
            parameters = listOf("Ljava/lang/Object;"),
            opcode = Opcode.INVOKE_STATIC,
            location = MatchAfterImmediately()
        )
    )
)
