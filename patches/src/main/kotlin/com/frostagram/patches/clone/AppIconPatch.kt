package com.frostagram.patches.clone

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM

/** Bundled in the patch jar; drawn from design/frostagram-icon.svg. */
private const val ICON = "frostagram/icon"
private val DENSITIES = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")

/** Instagram's launcher images, and the layer that takes the place of each. */
private val LAYERS = mapOf(
    "ig_launcher_background.png" to "background",
    "ig_launcher_foreground.png" to "foreground",
)

// The launcher icon is an adaptive one made of a background, a foreground and a one-colour
// version for themed icons. The images are replaced under their own names, so the
// manifest and the icon definition stay Instagram's. Its flat icon.png is for Android 7
// and older, which Instagram no longer runs on.
@Suppress("unused")
val appIconPatch = resourcePatch(
    name = "FrostAgram icon",
    description = "Replaces the launcher icon with FrostAgram's snowflake camera.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        fun bundled(name: String) =
            object {}.javaClass.classLoader.getResourceAsStream("$ICON/$name")?.use { it.readBytes() }
                ?: throw PatchException("$ICON/$name is missing from the patch bundle")

        val folders = get("res").listFiles()?.filter { it.isDirectory }.orEmpty()
        for ((file, layer) in LAYERS) {
            for (density in DENSITIES) {
                // "mipmap-xhdpi", or "mipmap-xhdpi-v4"
                val targets = folders.filter { it.name.split('-').let { q -> q[0] == "mipmap" && density in q } }
                    .map { it.resolve(file) }.filter { it.exists() }
                val target = targets.singleOrNull()
                    ?: throw PatchException("Instagram has ${targets.size} images for $file at $density, not one")
                target.writeBytes(bundled("$layer-$density.png"))
            }
        }
        val monochrome = folders.filter { it.name.startsWith("drawable") }
            .map { it.resolve("ig_launcher_monochrome.xml") }.filter { it.exists() }
        if (monochrome.isEmpty()) throw PatchException("Instagram has no themed icon")
        monochrome.forEach { it.writeBytes(bundled("monochrome.xml")) }
    }
}
