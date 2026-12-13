package app.morphe.patches.googlephotos.misc.backup

import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.googlephotos.shared.Constants.COMPATIBILITY_GOOGLE_PHOTOS

@Suppress("unused")
val enableDCIMFoldersBackupControlPatch = patch(
    name = "Enable DCIM folders backup control",
    description = "Disables always on backup for the Camera and other DCIM folders, allowing you to control backup " +
            "for each folder individually. This will make the app default to having no folders backed up.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_PHOTOS)

    execute {
        IsDCIMFolderBackupControlDisabledFingerprint.method.returnEarly(false)
    }
}
