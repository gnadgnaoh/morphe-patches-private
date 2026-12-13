package app.morphe.patches.googlephotos.misc.backup

import app.morphe.patcher.Fingerprint

internal object IsDCIMFolderBackupControlDisabledFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf("Ljava/lang/String;"),
    strings = listOf(
        "/dcim",
        "/mars_files/",
    ),
)
