package app.morphe.patches.googlephotos.misc.extension

import app.morphe.patches.all.misc.extension.sharedExtensionPatch as baseSharedExtensionPatch

// Only adds the classes of the extension: nothing of it needs the context.
internal val sharedExtensionPatch = baseSharedExtensionPatch("googlephotos")
