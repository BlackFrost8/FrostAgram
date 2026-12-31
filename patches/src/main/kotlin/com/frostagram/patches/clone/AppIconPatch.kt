package com.frostagram.patches.clone

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.util.asSequence
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION
import com.frostagram.patches.shared.Constants.EXTENSION_PACKAGE
import org.w3c.dom.Element

/** Bundled in the patch jar; drawn from design/frostagram-icon.svg. */
private const val ICON = "frostagram/icon"
private val DENSITIES = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")

/** Instagram's launcher images, and the layer that takes the place of each. */
private val LAYERS = mapOf(
    "ig_launcher_background.png" to "background",
    "ig_launcher_foreground.png" to "foreground",
)
private const val MONOCHROME = "ig_launcher_monochrome.xml"
private const val LAUNCH_LOGO = "instagram.png"

/** Instagram's own launcher entry. The others are named after it and lead to the same screen. */
private const val MAIN = "com.instagram.android.activity.MainTabActivity"

/** What Instagram's own pictures are kept as. */
private const val INSTAGRAM = "frost_icon_instagram"

/**
 * An icon the launcher can show, and the launcher entry it is on. An icon cannot change its
 * colour, only another entry can take its place, and those have to be in the manifest. Instagram
 * has some for icons of its own, switched off: it knows to leave one alone once it is switched on.
 */
private class Icon(val color: String, val rgb: Int, val entry: String)

// The colours of ThemeSettings, in its order; tests/test_theme.py compares them. Cyan is on the main entry.
private val ICONS = listOf(
    Icon("cyan", 0x00FFFF, ""),
    Icon("blue", 0x5B9BFF, "neon"),
    Icon("violet", 0xA082FF, "kpop"),
    Icon("orchid", 0xDC7BFF, "floral"),
    Icon("pink", 0xFF7AB8, "haruko"),
    Icon("red", 0xFF5F5F, "flame"),
    Icon("orange", 0xFF9447, "felipe"),
    Icon("amber", 0xFFCB45, "humberto"),
    Icon("lime", 0xB9F13C, "slime"),
    Icon("green", 0x45E37B, "zipeng"),
    Icon("mint", 0x8FF5D0, "uzo"),
    Icon("white", 0xFFFFFF, "metal"),
)

/** The entry with Instagram's own icon. */
private const val INSTAGRAM_ENTRY = "ricky"

/** Instagram's own launcher icon and launch logo, under other names, before anything replaces them. */
internal val instagramIconPatch = resourcePatch {
    execute {
        val folders = get("res").listFiles()?.filter { it.isDirectory }.orEmpty()
        for (file in LAYERS.keys + MONOCHROME + LAUNCH_LOGO) {
            val copies = folders.map { it.resolve(file) }.filter { it.exists() }
            if (copies.isEmpty()) throw PatchException("Instagram has no $file")
            copies.forEach { it.copyTo(it.resolveSibling("${INSTAGRAM}_$file")) }
        }
    }
}

// The launcher icon is an adaptive one made of a background, a foreground and a one-colour
// version for themed icons. The images are replaced under their own names, so whatever shows the
// icon follows. Its flat icon.png is for Android 7 and older, which Instagram no longer runs on.
private val iconResourcesPatch = resourcePatch {
    dependsOn(instagramIconPatch)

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
            .map { it.resolve(MONOCHROME) }.filter { it.exists() }
        if (monochrome.isEmpty()) throw PatchException("Instagram has no themed icon")
        monochrome.forEach { it.writeBytes(bundled("monochrome.xml")) }

        // --- The other colours, and Instagram's own ---

        val entries = mutableMapOf<String, String>()
        val launches = mutableMapOf<String, String>()
        fun write(path: String, text: String) = get("res/$path").run {
            parentFile.mkdirs()
            writeText("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n$text\n")
        }
        for (icon in ICONS.filter { it.entry.isNotEmpty() }) {
            val name = "frost_icon_${icon.color}"
            LanternIcon(name, icon.rgb).files().forEach(::write)
            entries["$MAIN.${icon.entry}"] = "@mipmap/$name"
            launches[icon.color] = "@drawable/${name}_launch"
        }
        write(
            "mipmap-anydpi/$INSTAGRAM.xml",
            LanternIcon.adaptive(
                "@mipmap/${INSTAGRAM}_ig_launcher_background", "@mipmap/${INSTAGRAM}_ig_launcher_foreground",
                "@drawable/${INSTAGRAM}_ig_launcher_monochrome",
            ),
        )
        write("drawable/${INSTAGRAM}_launch.xml", LanternIcon.launch("@drawable/${INSTAGRAM}_instagram"))
        entries["$MAIN.$INSTAGRAM_ENTRY"] = "@mipmap/$INSTAGRAM"
        launches["instagram"] = "@drawable/${INSTAGRAM}_launch"

        document("AndroidManifest.xml").use { document ->
            val left = entries.toMutableMap()
            document.documentElement.getElementsByTagName("activity-alias").asSequence().map { it as Element }.forEach {
                left.remove(it.getAttribute("android:name"))?.let { icon -> it.setAttribute("android:icon", icon) }
            }
            if (left.isNotEmpty()) throw PatchException("Instagram has no launcher entry ${left.keys}")
        }

        // Since Android 12 an app can say which of its themes the launch screen takes.
        val styles = get("res/values-v31/styles.xml")
        val text = styles.readText()
        if ("name=\"Base.Theme.Launcher\"" !in text) throw PatchException("Instagram's launch screen has no theme of its own")
        styles.writeText(
            text.replace(
                "</resources>",
                launches.entries.joinToString("") { (name, logo) ->
                    "    <style name=\"frost_launch_$name\" parent=\"@style/Base.Theme.Launcher\">" +
                        "<item name=\"android:windowSplashScreenAnimatedIcon\">$logo</item></style>\n"
                } + "</resources>",
            ),
        )
    }
}

@Suppress("unused")
val appIconPatch = bytecodePatch(
    name = "FrostAgram icon",
    description = "Replaces the launcher icon with FrostAgram's lantern, in the colour of the theme. " +
        "Instagram's own icon can be chosen in the settings.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    dependsOn(iconResourcesPatch)

    extendWith(EXTENSION)

    execute {
        // Which entry has which icon. The last one is Instagram's.
        val icons = ICONS.map { "%s:%06x:%s".format(it.color, it.rgb, it.entry) } + "instagram::$INSTAGRAM_ENTRY"
        mutableClassDefBy("$EXTENSION_PACKAGE/AppIcon;").methods.single { it.name == "icons" }.addInstructions(
            0,
            """
                const-string v0, "${icons.joinToString(";")}"
                return-object v0
            """,
        )
    }
}
