package com.frostagram.patches.clone

import kotlin.math.roundToInt

private const val ANDROID = "xmlns:android=\"http://schemas.android.com/apk/res/android\""
private const val ROUND = "android:strokeLineCap=\"round\" android:strokeLineJoin=\"round\""

// The shapes of design/frostagram-icon.svg. The last five are the lantern, around its own middle.
private const val FRAME = "M44.6 30.6H63.4A14 14 0 0 1 77.4 44.6V63.4A14 14 0 0 1 63.4 77.4H44.6A14 14 0 0 1 30.6 63.4V44.6A14 14 0 0 1 44.6 30.6Z"
private const val DOT = "M69.6 36.2A2.2 2.2 0 1 1 69.59 36.2Z"
private const val CORD = "M54 32V39"
private const val LIGHT = "M33 58.4A21 21 0 1 1 75 58.4A21 21 0 1 1 33 58.4Z"
private const val RING = "M0 -12.35A1.75 1.75 0 1 1 -0.01 -12.35Z"
private const val CAP = "M-6 -5.4Q-2.6 -6.6 -1.8 -9H1.8Q2.6 -6.6 6 -5.4Z"
private const val SIDES = "M-4.5 -5Q-5.9 1 -4.3 6M4.5 -5Q5.9 1 4.3 6"
private const val BASE = "M-4.6 6.65H4.6"
private const val FLAME = "M0 -3.3C2.75 0.7 2 4.5 0 4.5C-2 4.5 -2.75 0.7 0 -3.3Z"

private const val LANTERN_SCALE = 1.58

/** The glow around the lines, which Android's drawings cannot blur: how much wider a line, and how faint. */
private val GLOW = listOf(6.0 to 0.018, 4.0 to 0.027, 2.0 to 0.04)

/** The lantern icon in a colour, for the launcher and the launch screen. */
internal class LanternIcon(private val name: String, private val rgb: Int) {

    /** All its files by where they go, as text. */
    fun files() = mapOf(
        "drawable/${name}_line.xml" to gradient(
            """android:type="linear" android:startX="30" android:startY="28" android:endX="78" android:endY="82"""",
            0.0 to towardsWhite(0.72), 0.42 to opaque(rgb), 1.0 to opaque(rgb),
        ),
        "drawable/${name}_light.xml" to gradient(
            """android:type="radial" android:centerX="54" android:centerY="58.4" android:gradientRadius="21"""",
            0.0 to clear(0.42), 0.45 to clear(0.13), 1.0 to clear(0.0),
        ),
        "drawable/${name}_dark.xml" to gradient(
            """android:type="radial" android:centerX="54" android:centerY="54" android:gradientRadius="56"""",
            0.0 to towardsBlack(0.135), 0.45 to towardsBlack(0.08), 1.0 to opaque(0),
        ),
        "drawable/${name}_back.xml" to vector(108, """<path android:pathData="M0 0H108V108H0Z" android:fillColor="@drawable/${name}_dark" />"""),
        "drawable/${name}_front.xml" to vector(108, drawing()),
        // Only the part with the drawing, as large as Instagram's own on the launch screen.
        "drawable/${name}_logo.xml" to vector(56, """<group android:translateX="-26" android:translateY="-26">${drawing()}</group>"""),
        "drawable/${name}_launch.xml" to launch("@drawable/${name}_logo"),
        "mipmap-anydpi/$name.xml" to adaptive("@drawable/${name}_back", "@drawable/${name}_front", "@drawable/ig_launcher_monochrome"),
    )

    private fun drawing() = buildString {
        fun line(shape: String, width: Double, color: String, alpha: Double = 1.0) = append(
            """<path android:pathData="$shape" android:strokeWidth="${number(width)}" android:strokeColor="$color" """ +
                """android:strokeAlpha="${number(alpha)}" $ROUND />""",
        )
        fun fill(shape: String, color: String) = append("""<path android:pathData="$shape" android:fillColor="$color" />""")

        val color = opaque(rgb)
        val gradient = "@drawable/${name}_line"
        fill(LIGHT, "@drawable/${name}_light")
        for ((wider, alpha) in GLOW) line(FRAME, 3.9 + wider, color, alpha)
        line(FRAME, 3.9, gradient)
        fill(DOT, gradient)
        append("""<path android:pathData="$CORD" android:strokeWidth="2" android:strokeColor="$gradient" />""")
        append("""<group android:translateX="54" android:translateY="57.7" android:scaleX="$LANTERN_SCALE" android:scaleY="$LANTERN_SCALE">""")
        for ((wider, alpha) in GLOW.drop(1)) {
            for ((shape, width) in listOf(SIDES to 1.35, BASE to 2.1, CAP to 0.9)) line(shape, width + wider / LANTERN_SCALE, color, alpha)
        }
        line(RING, 1.15, color)
        fill(CAP, color)
        line(CAP, 0.9, color)
        line(SIDES, 1.35, color)
        line(BASE, 2.1, color)
        fill(FLAME, color)
        append("</group>")
    }

    private fun opaque(rgb: Int) = "#ff%06x".format(rgb)
    private fun clear(alpha: Double) = "#%02x%06x".format((255 * alpha).roundToInt(), rgb)
    private fun towardsWhite(part: Double) = opaque(each { it + (255 - it) * part })
    private fun towardsBlack(part: Double) = opaque(each { it * part })

    private fun each(change: (Int) -> Double) =
        listOf(16, 8, 0).fold(0) { out, shift -> out shl 8 or change(rgb shr shift and 255).roundToInt() }

    companion object {
        private fun number(value: Double) = "%.3f".format(java.util.Locale.ROOT, value).trimEnd('0').trimEnd('.')

        private fun gradient(shape: String, vararg stops: Pair<Double, String>) =
            """<gradient $ANDROID $shape>""" +
                stops.joinToString("") { (at, color) -> """<item android:offset="${number(at)}" android:color="$color" />""" } + "</gradient>"

        private fun vector(size: Int, content: String) =
            """<vector $ANDROID android:width="${size}dp" android:height="${size}dp" """ +
                """android:viewportWidth="$size" android:viewportHeight="$size">$content</vector>"""

        /** What Android makes an icon of: it cuts the shape, and can use the last one for a themed icon. */
        fun adaptive(back: String, front: String, plain: String) =
            """<adaptive-icon $ANDROID><background android:drawable="$back" /><foreground android:drawable="$front" />""" +
                """<monochrome android:drawable="$plain" /></adaptive-icon>"""

        /** A logo in the middle of the launch screen, in the size Instagram gives its own there. */
        fun launch(logo: String) =
            """<layer-list $ANDROID><item android:gravity="center" android:width="61.333dp" android:height="61.333dp" """ +
                """android:drawable="$logo" /></layer-list>"""
    }
}
