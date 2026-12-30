package com.frostagram.patches.display

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Bundled in the patch jar; drawn from design/frostagram-icon.svg. */
private const val LAUNCH = "frostagram/launch"
private val DENSITIES = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")

private val STYLE = Regex("""<style name="([^"]+)"""")
private val STYLE_ITEM = Regex("""(<item name="([^"]+)">)([^<]*)(</item>)""")
private val COLOR = Regex("""(<color name="([^"]+)">)([^<]*)(</color>)""")
private val XML_COLOR = Regex("""([cC]olor=")((?:#|@color/)[^"]+)(")""")

/** Theme values that are a step of the brand gradient. */
private val GRADIENT_ITEM = Regex(
    "igds_color_gradient_(yellow|orange|red|pink|purple|lavender)|igds_color_brand_ig_lavender|" +
        "gradientColor\\d|shutterButtonGradientColor\\d",
)
private val GRADIENT_COLOR = Regex("(camera|clips|slider|igds_messenger)_gradient_.*")

/** Theme values that are blue and become cyan: links, switches, buttons, dots. */
private val ACCENT_ITEM = Regex(
    "igds_color_link(_on_white)?|igds_color_controls|colorAccent|igds_color_new_badge|" +
        "igds_color_text_and_icon_(link|borderless_button)(_strong|_stronger|_strongest|_weak|_weaker)?|" +
        "igds_color_prism_indigo_accent|igds_color_action_cell_emphasized_text|" +
        "igds_carousel_dot_active|igds_color_dots_badge_and_carousel_dot|" +
        "igds_color_selected_text_background|igds_color_primary_button_pressed|" +
        "igds_color(_prism)?_pill_active_text_pressed|igds_color_graph_(low|high|max)|" +
        "igds_color_background_primary_button(_strong|_stronger|_weak|_weaker)?|" +
        "igds_color_primary_button_indigo(_strong|_weak)?",
)

/** Colours to pick from while making a story. They end up in what you post, so they stay. */
private val CREATION_ITEM = Regex("igds_color_creation_tools_.*")

/** Labels that mark something as for close friends only, drawn in the picker's green. */
private val CLOSE_FRIENDS_FILE = setOf("close_friends_prism_background", "close_friends_refreshed_background")
private const val CREATION_GREEN = "?attr/igds_color_creation_tools_green"

/** The dot next to an unread chat. */
private val DOT_ITEM = Regex("igds_color_list_badge|igds_prism_color_list_badge")

/** The colours behind most of Instagram's blue: its blue and the indigo of its main buttons. */
private val ACCENT_COLORS = setOf(
    "badge_color", "igds_prism_blue_05", "gallerykit_selection_circle_selected", "ai_command_from_others_end_color",
)

/** Colours that end up in a story, or that stand for something of their own. */
private val POSTED = Regex("creation|sticker|text_tool|drawing|picker|canvas|qr|caption|transcript")

/** Colours that change while pressed or switched off, for buttons and links. */
private val ACCENT_FILE = Regex(
    "emphasized_action_color|igds_prism_indigo_primary_button_background(_dark)?|" +
        "igds_prism(_v2)?_borderless_button_link_indigo(_dark)?|" +
        "igds_prism(_v2)?_indigo_primary_borderless_button_label(_dark)?",
)

private fun hex(argb: Int) = "#%08x".format(argb)

// Instagram's look is named theme values, colours and gradient drawings. Each is replaced
// under its own name, so whatever uses it follows, in both the light and the dark theme.
internal val frostResourcesPatch = resourcePatch {
    execute {
        val folders = get("res").listFiles()?.filter { it.isDirectory }.orEmpty()
        fun kind(folder: File) = folder.name.substringBefore('-')

        // --- Launch screen --------------------------------------------------------------------------

        // Unpacking can leave out sizes, so take those that are there.
        var logos = 0
        for (density in DENSITIES) {
            val image = object {}.javaClass.classLoader.getResourceAsStream("$LAUNCH/$density.png")?.use { it.readBytes() }
                ?: throw PatchException("$LAUNCH/$density.png is missing from the patch bundle")
            folders.filter { it.name.split('-').let { q -> q[0] == "drawable" && density in q } }
                .map { it.resolve("instagram.png") }.filter { it.exists() }
                .forEach {
                    it.writeBytes(image)
                    logos++
                }
        }
        if (logos == 0) throw PatchException("Launch screen has no logo")

        // Instagram's own values, read before anything changes.
        val palette = COLOR.findAll(get("res/values/colors.xml").readText())
            .associate { it.groupValues[2] to it.groupValues[3].trim() }

        fun resolve(value: String): Int? {
            var text = value.trim()
            repeat(8) {
                if (text.startsWith("@color/")) text = palette[text.removePrefix("@color/")] ?: return null
            }
            val digits = text.removePrefix("#")
            return when {
                digits == text -> null
                digits.length == 6 -> digits.toLongOrNull(16)?.let { (it or 0xFF000000).toInt() }
                digits.length == 8 -> digits.toLongOrNull(16)?.toInt()
                else -> null
            }
        }

        fun File.rewrite(pattern: Regex, change: (MatchResult) -> String?): Int {
            var count = 0
            val before = readText()
            val after = pattern.replace(before) { match -> change(match)?.also { count++ } ?: match.value }
            if (count > 0) writeText(after)
            return count
        }

        // --- Colours ---------------------------------------------------------------------------

        var greys = 0
        val colors = get("res/values/colors.xml").rewrite(COLOR) { match ->
            val (open, name, value, close) = match.destructured
            when {
                name in ACCENT_COLORS -> resolve(value)?.let { FrostPalette.accent(it) }
                GRADIENT_COLOR.matches(name) -> resolve(value)?.let { FrostPalette.brand(it, underText = true) }
                // By its own value only: a colour that names another one follows that.
                value.trim().startsWith("#") && !POSTED.containsMatchIn(name) ->
                    resolve(value)?.let(FrostPalette::grey)?.also { greys++ }
                else -> null
            }?.let { open + hex(it) + close }
        }
        // Most buttons and fields borrow their grey from the camera's settings.
        if (greys < 15) throw PatchException("Instagram's greys were renamed ($greys found)")
        if (colors - greys < ACCENT_COLORS.size) throw PatchException("Instagram's palette was renamed ($colors colours found)")

        // --- Theme values -----------------------------------------------------------------------

        // Instagram asks a theme for the name of its colour and then looks that up, which
        // crashes on a value without one. So each new colour is added under a name.
        val added = sortedMapOf<String, String>()
        fun named(argb: Int): String {
            val name = "frostagram_%08x".format(argb)
            added[name] = hex(argb)
            return "@color/$name"
        }

        var gradient = 0
        var accents = 0
        var friends = 0
        for (file in folders.filter { kind(it) == "values" }.map { it.resolve("styles.xml") }.filter { it.exists() }) {
            var style = ""
            val lines = file.readText().split("\n").map { line ->
                STYLE.find(line)?.let { style = it.groupValues[1] }
                val match = STYLE_ITEM.find(line) ?: return@map line
                val (open, name, value, close) = match.destructured
                val color = when {
                    name == "igds_color_close_friends_gradient_start" ->
                        FrostPalette.CLOSE_FRIENDS_START.also { friends++ }
                    name == "igds_color_close_friends_gradient_end" -> FrostPalette.CLOSE_FRIENDS_END.also { friends++ }
                    name == "igds_color_icon_badge" -> FrostPalette.DEEP
                    // These borrow a blue that was replaced above: keep Instagram's own.
                    CREATION_ITEM.matches(name) ->
                        if (value.trim().removePrefix("@color/") in ACCENT_COLORS) resolve(value) else null
                    GRADIENT_ITEM.matches(name) -> resolve(value)?.let { FrostPalette.brand(it) }?.also { gradient++ }
                    DOT_ITEM.matches(name) && !style.endsWith("Light") -> FrostPalette.BRIGHT
                    ACCENT_ITEM.matches(name) || DOT_ITEM.matches(name) ->
                        resolve(value)?.let {
                            FrostPalette.accent(it, matched = "Light" in style || "primary_button" in name)
                        }?.also { accents++ }
                    else -> null
                } ?: return@map line
                line.replaceRange(match.range, open + named(color) + close)
            }
            file.writeText(lines.joinToString("\n"))
        }
        get("res/values/colors.xml").apply {
            val text = readText()
            val end = text.lastIndexOf("</resources>")
            if (end < 0) throw PatchException("Instagram's palette has no end")
            writeText(
                text.substring(0, end) +
                    added.entries.joinToString("") { (name, value) -> "  <color name=\"$name\">$value</color>\n" } +
                    text.substring(end),
            )
        }
        if (gradient < 12 || accents < 8 || friends < 4) {
            throw PatchException("Theme values were renamed ($gradient gradient, $accents accent, $friends close friends)")
        }

        // --- Drawings and colours in files of their own ------------------------------------------

        val drawings = AtomicInteger()
        for (folder in folders.filter { kind(it) == "drawable" || kind(it) == "color" }) {
            // Thousands of small files, each on its own.
            folder.listFiles().orEmpty().filter { it.extension == "xml" }.parallelStream().forEach files@{ file ->
                val name = file.nameWithoutExtension
                if (kind(folder) == "color" && ACCENT_FILE.matches(name)) {
                    // Fills of buttons with white text, and what is drawn on the light theme's white.
                    val matched = !name.endsWith("_dark") || "background" in name
                    file.rewrite(XML_COLOR) { match ->
                        val (open, value, close) = match.destructured
                        resolve(value)?.let { FrostPalette.accent(it, matched) }?.let { open + hex(it) + close }
                    }
                    return@files
                }
                if (kind(folder) == "color" && name == "close_friends_color") {
                    file.rewrite(XML_COLOR) { match ->
                        val (open, value, close) = match.destructured
                        resolve(value)?.takeIf(FrostPalette::isGreen)?.let {
                            open + hex((it and 0xFF000000.toInt()) or (FrostPalette.CLOSE_FRIENDS_START and 0xFFFFFF)) + close
                        }
                    }
                    return@files
                }
                val text = file.readText()
                if (name in CLOSE_FRIENDS_FILE) {
                    if (CREATION_GREEN !in text) throw PatchException("Close friends label $name has no green")
                    file.writeText(text.replace(CREATION_GREEN, "@color/close_friends_color"))
                    return@files
                }
                if ("<gradient" !in text) return@files
                val used = XML_COLOR.findAll(text).mapNotNull { resolve(it.groupValues[2]) }.toSet()
                // The launch animation is drawn as many thin gradients, each only part of the whole.
                val isLaunch = "ig_splash_pulse_gradient" in name
                val isBrand = used.any(FrostPalette::isPink) && used.count { FrostPalette.brand(it) != null } > 1
                if (!isLaunch && !isBrand) return@files
                val changed = file.rewrite(XML_COLOR) { match ->
                    val (open, value, close) = match.destructured
                    resolve(value)?.let { FrostPalette.brand(it) }?.let { open + hex(it) + close }
                }
                if (changed > 0) drawings.incrementAndGet()
            }
        }
        if (drawings.get() == 0) throw PatchException("Instagram has no gradient drawings")

        // "from Meta" below it, in one colour as Instagram already has it.
        for (folder in folders.filter { kind(it) == "values" }) {
            val file = folder.resolve("styles.xml").takeIf { it.exists() } ?: continue
            val color = if ("night" in folder.name) "white" else "black"
            file.rewrite(Regex("@drawable/from_meta_gradient_padded")) { "@drawable/from_meta_${color}_padded" }
        }
    }
}
