package com.frostagram.patches.display

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import com.frostagram.patches.clone.instagramIconPatch
import java.io.File
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.atomic.AtomicInteger

/** Bundled in the patch jar; drawn from design/frostagram-icon.svg. */
private const val LAUNCH = "frostagram/launch"

/** Behind it: a dark grey at night, which the black pages after it would jump from. */
private const val LAUNCH_BACKGROUND = "ig_splash_screen_background"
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
    "igds_color_link(_on_white)?|igds_color_controls|colorAccent|" +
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

/**
 * Instagram's other blues, purples and pinks, by the names its screens ask for: links, lines, the page behind
 * "Take a break". Not among them are those that also colour what is posted, such as bds_purple_5.
 */
private val LEFT_COLORS = Regex(
    "bds_blue_(\\d|5_\\d+_transparent)|blue_(5_\\d+_transparent|9)|purple_[49]|pink_3|" +
        "igds_prism_(blue|indigo)_\\d+|igds_prism_bright_text_link_(dark|light)|igds_selected_text_background|" +
        "ig_meta_one_(text|glimmer_highlight)_color|ig(ds)?_search_meta_ai_send_button_\\w+|" +
        "ai_command_from_(me_end|others_start)_color|meta_ai_share_action_background|" +
        "netego_background_gradient_(start|end)|netego_su_four_card_gradient_start|xav_link_blue|" +
        "rp_default_accent_color|result_bar_active_color|info_dialog_link_color|dialog_button_text|" +
        "button_text_disabled_color|zero_rating_video_settings_drawer_confirm_background_color|" +
        "ring_gradient_colour\\d|voting_info_center_background_\\w+|colorGradient(Center|End)|" +
        "time_indicator_iconic_time|browser_chrome_text_color|cta_highlight_background_color",
)

/** Those with white text or a white icon on them. */
private val LEFT_BUTTONS = Regex("\\w+_send_button_\\w+|meta_ai_share_action_background|zero_rating_\\w+|dialog_button_text|cta_highlight_\\w+")

/** What one of [LEFT_COLORS] becomes, and as what it follows the theme. */
private fun leftColor(name: String, argb: Int): Pair<Int, FrostTone?>? =
    if (LEFT_BUTTONS.matches(name)) FrostPalette.label(argb)?.let { it to FrostTone.BUTTON }
    else FrostPalette.leftover(argb)?.let { it to if (FrostPalette.isBright(it)) FrostTone.LINK else null }

/** The same among the theme's values: charts, states, and code in an answer of Meta AI. */
private val LEFT_ITEM = Regex(
    "igds_color_(data_visualization_(primary|secondary)|status_(info|neutral|undefined)(_strong|_weak)?|meta_ai_code_\\w+)",
)

/** Labels and round buttons drawn in a colour of the brand, with something white on it. */
private val LABEL_FILE = Regex(
    "reel_badge_label_(prism|subscribers)_background|live_subscribers_label_background|fan_club_badge_background|" +
        "exclusive_content_audience_selector_crown|exclusive_story_recipient_picker|subscriptions_crown(_badge)?_drawable|" +
        "snap_picker_new_badge_background|direct_unified_entry_point_nux_background|nav_action_done|" +
        "story_onsite_first_card_ciq_next_button_bg",
)

/** Other drawings in those colours. */
private val LEFT_FILE = Regex(
    "browser_progress_bar|visual_reply_button(_bold_gradient)?|\\\$meta_ai_orbit__0|meta_gallery_stories_netego_gradient_background",
)

/** Illustrations, of which the app has only names. The extension's Illustrations knows them by this mark. */
private val ILLUSTRATION = Regex("(ig|instagram)_illustrations?_.*|instagram_icons_exceptions_illo_.*|empty_state_.*")
private const val LOADED = "com.facebook.fbui.drawable.custom.AppRedrawableDrawable"
private const val HANDLE = "fbui:assetServerHandle="
private const val MARK = "android:tag=\"frostagram\" "

/** Colours that end up in a story, or that stand for something of their own. */
private val POSTED = Regex("creation|sticker|text_tool|drawing|picker|canvas|qr|caption|transcript")

/** Colours that change while pressed or switched off, for buttons and links. */
private val ACCENT_FILE = Regex(
    "emphasized_action_color|igds_prism_indigo_primary_button_background(_dark)?|" +
        "igds_prism(_v2)?_borderless_button_link_indigo(_dark)?|" +
        "igds_prism(_v2)?_indigo_primary_borderless_button_label(_dark)?",
)

/** Theme values for buttons, and for links. What else is an accent is for controls. */
private val BUTTON_ITEM = Regex("igds_color(_background)?_primary_button.*")
private val LINK_ITEM = Regex(
    "igds_color_link.*|igds_color_text_and_icon_.*|igds_color_action_cell_emphasized_text|igds_color(_prism)?_pill_active_text_pressed",
)
private val PHOTO_ITEM = Regex("igds_carousel_dot_active|igds_color_dots_badge_and_carousel_dot")

/** Theme values of the dark theme that keep their look until their element gets a colour of its own. */
private val DARK_ITEMS = mapOf(
    FrostTone.SEEN to Regex("igds_gradient_spinner_seen"),
    FrostTone.ONLINE to Regex("igds_color_active_badge(_step_\\d)?"),
    FrostTone.TEXT to Regex("igds_color_(primary_text|text_and_icon_primary)"),
    FrostTone.SECOND to Regex("igds_color_(secondary_text|text_and_icon_secondary)"),
    FrostTone.ICON to Regex("igds_color_primary_icon"),
    FrostTone.SECOND_ICON to Regex("igds_color_secondary_icon"),
    FrostTone.LINE to Regex(
        "igds_color_(separator|elevated_separator|divider|stroke|border_secondary(_legacy|_background)?|prism_chip_background_stroke)",
    ),
    FrostTone.SHEET to Regex("igds_color_(elevated_background|prism_card_background)"),
    FrostTone.FIELD to Regex(
        "igds_color_(secondary_background(_strong)?|highlight_background|elevated_highlight_background|pill_background|" +
            "prism_chip_background_selected|form_field_background_\\w+_color|background_secondary_button(_strong|_stronger|_weak)?|" +
            "secondary_button_(background_strong|panavision|elevated_panavision|hovered_panavision))",
    ),
    FrostTone.RED to Regex("igds_color_error_or_destructive"),
)

/** Some have the text's colour, by a reference: what that is on black. */
private const val TEXT = 0xFFF8F9F9.toInt()
private const val SECOND = 0xFFA2A9B4.toInt()
private val REFERENCES = mapOf("?attr/igds_color_primary_text" to TEXT, "?attr/igds_color_secondary_text" to SECOND)

/** The same as colours, which have another value at night. */
private val NIGHT_COLORS = mapOf(
    "igds_primary_text" to FrostTone.TEXT,
    "igds_secondary_text" to FrostTone.SECOND,
    "igds_separator" to FrostTone.LINE,
    "igds_stroke" to FrostTone.LINE,
    "igds_elevated_separator" to FrostTone.LINE,
    "igds_elevated_background" to FrostTone.SHEET,
    "igds_elevated_highlight_background" to FrostTone.FIELD,
    "igds_secondary_background" to FrostTone.FIELD,
    "igds_link" to FrostTone.LINK,
)

/** Colours that have no other value at night so far. */
private val NIGHT_ICONS = mapOf(
    "igds_primary_icon" to (FrostTone.ICON to TEXT), "igds_secondary_icon" to (FrostTone.SECOND_ICON to SECOND),
)

/**
 * The names of all colours that follow the theme, by the element they are for. The theme patch
 * passes them on to the app.
 */
internal val themedColors = sortedMapOf<String, MutableSet<String>>()

private fun MutableMap<String, MutableSet<String>>.add(tone: FrostTone?, name: String) {
    getOrPut(tone?.key ?: FrostTone.THEME) { sortedSetOf() } += name
}

private fun hex(argb: Int) = "#%08x".format(argb)

// Instagram's look is named theme values, colours and gradient drawings. Each is replaced
// under its own name, so whatever uses it follows, in both the light and the dark theme.
internal val frostResourcesPatch = resourcePatch {
    // Its launch logo is replaced below, and kept for whoever wants Instagram's icon.
    dependsOn(instagramIconPatch)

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

        // A name with other values elsewhere, such as at night, is not told apart by the theme.
        val varied = folders.filter { kind(it) == "values" && it.name != "values" }
            .map { it.resolve("colors.xml") }.filter { it.exists() }
            .flatMap { file -> COLOR.findAll(file.readText()).map { it.groupValues[2] } }.toSet()
        themedColors.clear()

        var greys = 0
        var left = 0
        val colors = get("res/values/colors.xml").rewrite(COLOR) { match ->
            val (open, name, value, close) = match.destructured
            var tone: FrostTone? = null
            when {
                name in ACCENT_COLORS -> resolve(value)?.let { FrostPalette.accent(it) }.also {
                    tone = when (name) {
                        "badge_color" -> FrostTone.TICK
                        "gallerykit_selection_circle_selected" -> FrostTone.CONTROL
                        else -> FrostTone.LINK
                    }
                }
                GRADIENT_COLOR.matches(name) -> resolve(value)?.let { FrostPalette.brand(it, underText = true) }
                value.trim().startsWith("#") && LEFT_COLORS.matches(name) -> resolve(value)?.let { leftColor(name, it) }?.let {
                    left++
                    tone = it.second
                    it.first
                }
                // By its own value only: a colour that names another one follows that.
                value.trim().startsWith("#") && !POSTED.containsMatchIn(name) ->
                    resolve(value)?.let { grey ->
                        tone = FrostTone.ofGrey(grey)
                        FrostPalette.grey(grey)
                    }?.also { greys++ }
                else -> null
            }?.let {
                if (name !in varied) themedColors.add(tone, name)
                open + hex(it) + close
            }
        }
        // Most buttons and fields borrow their grey from the camera's settings.
        if (greys < 15) throw PatchException("Instagram's greys were renamed ($greys found)")
        if (left < 30) throw PatchException("Instagram's blues were renamed ($left found)")
        if (colors - greys - left < ACCENT_COLORS.size) throw PatchException("Instagram's palette was renamed ($colors colours found)")

        // --- Theme values -----------------------------------------------------------------------

        // Instagram asks a theme for the name of its colour and then looks that up, which
        // crashes on a value without one. So each new colour is added under a name, and the
        // theme finds it by that.
        val added = ConcurrentSkipListMap<String, Pair<FrostTone?, String>>()
        fun named(argb: Int, tone: FrostTone?): String {
            val name = "frostagram_${tone?.key ?: FrostTone.THEME}_%08x".format(argb)
            added[name] = tone to hex(argb)
            return "@color/$name"
        }

        // Without the theme: what ends up in a story is the same for everyone who sees it.
        val kept = sortedMapOf<String, String>()
        fun keptAs(argb: Int): String {
            val name = "frostagram_own_%08x".format(argb)
            kept[name] = hex(argb)
            return "@color/$name"
        }

        val elements = mutableMapOf<FrostTone, Int>()
        var launches = 0
        for (file in folders.filter { kind(it) == "values" && "night" in it.name.split('-') }.map { it.resolve("colors.xml") }
            .filter { it.exists() }) {
            file.rewrite(COLOR) { match ->
                val (open, name, value, close) = match.destructured
                if (name == LAUNCH_BACKGROUND) {
                    launches++
                    return@rewrite open + hex(0xFF000000.toInt()) + close
                }
                if (value.trim().startsWith("#") && LEFT_COLORS.matches(name)) {
                    return@rewrite resolve(value)?.let { leftColor(name, it) }?.let { open + named(it.first, it.second) + close }
                }
                val tone = NIGHT_COLORS[name] ?: return@rewrite null
                resolve(value)?.let { open + named(FrostPalette.grey(it) ?: it, tone) + close }?.also {
                    elements.merge(tone, 1, Int::plus)
                }
            }
            val text = file.readText()
            val icons = NIGHT_ICONS.filterKeys { "\"$it\"" !in text && it in palette }.entries
                .joinToString("") { (name, icon) -> "    <color name=\"$name\">${named(icon.second, icon.first)}</color>\n" }
            file.writeText(text.replace("</resources>", "$icons</resources>"))
        }
        if (launches == 0) throw PatchException("Launch screen has no background at night")

        var gradient = 0
        var accents = 0
        var friends = 0
        for (file in folders.filter { kind(it) == "values" }.map { it.resolve("styles.xml") }.filter { it.exists() }) {
            var style = ""
            val lines = file.readText().split("\n").map { line ->
                STYLE.find(line)?.let { style = it.groupValues[1] }
                val match = STYLE_ITEM.find(line) ?: return@map line
                val (open, name, value, close) = match.destructured
                var tone: FrostTone? = when {
                    "close_friends" in name -> FrostTone.FRIENDS
                    name.endsWith("_badge") && !DOT_ITEM.matches(name) -> FrostTone.BADGE
                    DOT_ITEM.matches(name) -> FrostTone.UNREAD
                    GRADIENT_ITEM.matches(name) -> FrostTone.RING
                    BUTTON_ITEM.matches(name) -> FrostTone.BUTTON
                    LINK_ITEM.matches(name) -> FrostTone.LINK
                    PHOTO_ITEM.matches(name) -> FrostTone.DOTS
                    ACCENT_ITEM.matches(name) -> FrostTone.CONTROL
                    else -> null
                }
                // These borrow a blue that was replaced above: keep Instagram's own.
                if (CREATION_ITEM.matches(name)) {
                    val borrowed = value.trim().removePrefix("@color/")
                    if (borrowed !in ACCENT_COLORS && !LEFT_COLORS.matches(borrowed)) return@map line
                    return@map resolve(value)?.let { line.replaceRange(match.range, open + keptAs(it) + close) } ?: line
                }
                val color = when {
                    name == "igds_color_close_friends_gradient_start" ->
                        FrostPalette.CLOSE_FRIENDS_START.also { friends++ }
                    name == "igds_color_close_friends_gradient_end" -> FrostPalette.CLOSE_FRIENDS_END.also { friends++ }
                    // White text and icons on it, a number or "New".
                    name == "igds_color_icon_badge" || name == "igds_color_new_badge" -> FrostPalette.DEEP
                    GRADIENT_ITEM.matches(name) -> resolve(value)?.let { FrostPalette.brand(it) }?.also { gradient++ }
                    DOT_ITEM.matches(name) && !style.endsWith("Light") -> FrostPalette.BRIGHT
                    ACCENT_ITEM.matches(name) || DOT_ITEM.matches(name) ->
                        resolve(value)?.let {
                            FrostPalette.accent(it, matched = "Light" in style || "primary_button" in name)
                        }?.also { accents++ }
                    LEFT_ITEM.matches(name) -> resolve(value)?.let { FrostPalette.leftover(it, matched = "Light" in style) }
                    "Dark" in style -> DARK_ITEMS.entries.firstOrNull { it.value.matches(name) }?.key?.let { dark ->
                        tone = dark
                        (REFERENCES[value.trim()] ?: resolve(value)?.let { FrostPalette.grey(it) ?: it })?.also { elements.merge(dark, 1, Int::plus) }
                    }
                    else -> null
                } ?: return@map line
                line.replaceRange(match.range, open + named(color, tone) + close)
            }
            file.writeText(lines.joinToString("\n"))
        }
        if (gradient < 12 || accents < 8 || friends < 4) {
            throw PatchException("Theme values were renamed ($gradient gradient, $accents accent, $friends close friends)")
        }
        (DARK_ITEMS.keys - elements.keys).let {
            if (it.isNotEmpty()) throw PatchException("The dark theme has no values for $it")
        }

        // --- Drawings and colours in files of their own ------------------------------------------

        val drawings = AtomicInteger()
        val labels = AtomicInteger()
        val illustrations = AtomicInteger()
        for (folder in folders.filter { kind(it) == "drawable" || kind(it) == "color" }) {
            // Thousands of small files, each on its own.
            folder.listFiles().orEmpty().filter { it.extension == "xml" }.parallelStream().forEach files@{ file ->
                val name = file.nameWithoutExtension
                if (kind(folder) == "color" && ACCENT_FILE.matches(name)) {
                    // Fills of buttons with white text, and what is drawn on the light theme's white.
                    val matched = !name.endsWith("_dark") || "background" in name
                    file.rewrite(XML_COLOR) { match ->
                        val (open, value, close) = match.destructured
                        resolve(value)?.let { FrostPalette.accent(it, matched) }
                            ?.let { open + named(it, if ("background" in name) FrostTone.BUTTON else FrostTone.LINK) + close }
                    }
                    return@files
                }
                if (kind(folder) == "color" && name == "close_friends_color") {
                    file.rewrite(XML_COLOR) { match ->
                        val (open, value, close) = match.destructured
                        resolve(value)?.takeIf(FrostPalette::isGreen)?.let {
                            val blue = (it and 0xFF000000.toInt()) or (FrostPalette.CLOSE_FRIENDS_START and 0xFFFFFF)
                            open + named(blue, FrostTone.FRIENDS) + close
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
                if (LOADED in text) {
                    if (ILLUSTRATION.matches(name) && HANDLE in text) {
                        file.writeText(text.replace(HANDLE, MARK + HANDLE))
                        illustrations.incrementAndGet()
                    }
                    return@files
                }
                if (LABEL_FILE.matches(name) || LEFT_FILE.matches(name)) {
                    val isLabel = LABEL_FILE.matches(name)
                    val changed = file.rewrite(XML_COLOR) { match ->
                        val (open, value, close) = match.destructured
                        resolve(value)?.let { if (isLabel) FrostPalette.label(it) else FrostPalette.leftover(it) }
                            ?.let { open + named(it, if (isLabel) FrostTone.BUTTON else null) + close }
                    }
                    if (changed > 0) labels.incrementAndGet()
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
                    resolve(value)?.let { FrostPalette.brand(it) }?.let { open + named(it, null) + close }
                }
                if (changed > 0) drawings.incrementAndGet()
            }
        }
        if (drawings.get() == 0) throw PatchException("Instagram has no gradient drawings")
        if (labels.get() < 10 || illustrations.get() < 100) {
            throw PatchException("Instagram's drawings were renamed ($labels labels, $illustrations illustrations)")
        }

        get("res/values/colors.xml").apply {
            val text = readText()
            val end = text.lastIndexOf("</resources>")
            if (end < 0) throw PatchException("Instagram's palette has no end")
            writeText(
                text.substring(0, end) +
                    (added.mapValues { it.value.second } + kept).entries
                        .joinToString("") { (name, value) -> "  <color name=\"$name\">$value</color>\n" } +
                    text.substring(end),
            )
        }
        added.forEach { (name, color) -> themedColors.add(color.first, name) }

        // "from Meta" below it, in one colour as Instagram already has it.
        for (folder in folders.filter { kind(it) == "values" }) {
            val file = folder.resolve("styles.xml").takeIf { it.exists() } ?: continue
            val color = if ("night" in folder.name) "white" else "black"
            file.rewrite(Regex("@drawable/from_meta_gradient_padded")) { "@drawable/from_meta_${color}_padded" }
        }
    }
}
