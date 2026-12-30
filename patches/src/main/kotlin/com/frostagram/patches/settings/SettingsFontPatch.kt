package com.frostagram.patches.settings

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch

/** Bundled in the patch jar, copied to the same paths under the APK's assets. */
private val FILES = listOf("frostagram/cellar.ttf", "frostagram/cellar-OFL.txt")

// Everything FrostAgram adds is lettered in Grenze Gotisch. The extension is code only,
// so the font travels in the patch jar and is written into the APK's assets, where
// Settings opens it by path. Its licence asks to be kept with it. Without the font, the
// phone's own is used.
internal val settingsFontPatch = resourcePatch {
    execute {
        for (file in FILES) {
            val bytes = object {}.javaClass.classLoader.getResourceAsStream(file)?.use { it.readBytes() }
                ?: throw PatchException("$file is missing from the patch bundle")
            val target = get("assets/$file")
            target.parentFile.mkdirs()
            target.writeBytes(bytes)
        }
    }
}
