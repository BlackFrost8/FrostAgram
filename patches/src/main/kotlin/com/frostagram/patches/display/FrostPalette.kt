package com.frostagram.patches.display

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * What FrostAgram turns Instagram's own colours into. [brand] uses the same ramp as
 * FrostColors in the extension, which does this for ring colours that arrive while the app
 * runs. Change both together. In a theme of another colour, Tint in the extension turns each
 * of these into the same shade of that one.
 */
internal object FrostPalette {
    /** Filled things with white text or icons on them: main buttons, count badges. */
    const val DEEP = 0xFF0087A6.toInt()

    /** Small marks without text, on black. */
    const val BRIGHT = 0xFF00FFFF.toInt()

    const val CLOSE_FRIENDS_START = 0xFF2456E8.toInt()
    const val CLOSE_FRIENDS_END = 0xFF1A3FCB.toInt()

    /** The indigo of Instagram's main buttons. */
    private const val BUTTON = 0x4A5DF9

    private val STOPS = doubleArrayOf(0.0, 0.3, 0.5, 0.62, 0.85, 1.0)
    private val RAMP = intArrayOf(0x00FFFF, 0x00FFFF, 0x00FFFF, 0x00FFFF, 0x66FFFF, 0xB8FFFF)

    /** For gradients with white text on them, such as chat bubbles. */
    private val DEEP_RAMP = intArrayOf(0x006FA6, 0x0085B0, 0x0094BC, 0x00B2DA, 0x1FD6F7, 0x6EF0FF)

    /** Blues at least this light are drawn on black, as text or marks. */
    private const val ON_BLACK = 0.2

    /** The same for purple and pink, which are darker colours. */
    private const val PINK_ON_BLACK = 0.09

    /** Cyan for a colour of the brand gradient, purple to yellow; null for any other colour. */
    fun brand(argb: Int, underText: Boolean = false): Int? {
        val ramp = if (underText) DEEP_RAMP else RAMP
        val at = position(argb) ?: return null
        var i = 1
        while (i < STOPS.size - 1 && at > STOPS[i]) i++
        val part = (at - STOPS[i - 1]) / (STOPS[i] - STOPS[i - 1])
        var out = argb and 0xFF000000.toInt()
        for (shift in listOf(16, 8, 0)) {
            val a = ramp[i - 1] shr shift and 255
            val b = ramp[i] shr shift and 255
            out = out or ((a + (b - a) * part).roundToInt() shl shift)
        }
        return out
    }

    /** Whether a colour is from the purple and pink part of the gradient. */
    fun isPink(argb: Int) = position(argb)?.let { it < 0.58 } == true

    /** Whether a colour is from the red to yellow part of the gradient. */
    fun isWarm(argb: Int) = position(argb)?.let { it >= 0.58 } == true

    /** Where a colour sits in the brand gradient: 0 for purple, 1 for yellow. */
    private fun position(argb: Int): Double? {
        val (hue, saturation, value) = hsv(argb)
        if (saturation < 0.4 || value < 0.45 || (hue > 62 && hue < 250)) return null
        val from = (hue - 255).let { if (it < -5) it + 360 else it }
        return (from / 160).coerceIn(0.0, 1.0)
    }

    /**
     * Cyan for one of Instagram's blues, null for any other colour: pure for what is drawn on
     * black. Elsewhere ([matched], or a blue too dark for black) it is as light or dark as the
     * blue was, so white text on it, or the white page under it, still works.
     */
    fun accent(argb: Int, matched: Boolean = false): Int? {
        val alpha = argb and 0xFF000000.toInt()
        if (argb and 0xFFFFFF == BUTTON) return alpha or (DEEP and 0xFFFFFF)
        val (hue, saturation, _) = hsv(argb)
        if (saturation < 0.2 || hue < 195 || hue > 255) return null
        val target = luminance(argb)
        return if (!matched && target >= ON_BLACK) alpha or (BRIGHT and 0xFFFFFF) else alpha or asLightAs(target)
    }

    /** The cyan that is this light. */
    private fun asLightAs(target: Double): Int {
        var low = 0.0
        var high = 2.0
        repeat(30) {
            val middle = (low + high) / 2
            if (luminance(cyan(middle)) < target) low = middle else high = middle
        }
        return cyan(high)
    }

    /**
     * Cyan for anything from Instagram's blue to its pink, null for any other colour. Unlike [brand] it keeps
     * what is dark as dark as it was: the purple a page fades into, say.
     */
    fun leftover(argb: Int, matched: Boolean = false): Int? {
        accent(argb, matched)?.let { return it }
        val (hue, saturation, _) = hsv(argb)
        if (saturation < 0.3 || hue < 255 || hue > 345) return null
        val target = luminance(argb)
        val rgb = if (!matched && target >= PINK_ON_BLACK) BRIGHT and 0xFFFFFF else asLightAs(target)
        return (argb and 0xFF000000.toInt()) or rgb
    }

    /** What [leftover] is for where something white is drawn on it. */
    fun label(argb: Int): Int? = leftover(argb)?.let { (argb and 0xFF000000.toInt()) or (DEEP and 0xFFFFFF) }

    fun isBright(argb: Int) = argb and 0xFFFFFF == BRIGHT and 0xFFFFFF

    /** Pure cyan for a step of a gradient that runs on into blue, null for any other colour. */
    fun step(argb: Int): Int? = brand(argb) ?: hsv(argb).let { (hue, saturation, value) ->
        if (hue in 195.0..255.0 && saturation >= 0.4 && value >= 0.6) (argb and 0xFF000000.toInt()) or (BRIGHT and 0xFFFFFF) else null
    }

    /**
     * One of Instagram's dark greys turned towards the frost, null for any other colour. The
     * extension's Glass.grey does this for colours that are only known while the app runs.
     * Change both together.
     */
    fun grey(argb: Int): Int? {
        val red = argb shr 16 and 255
        val green = argb shr 8 and 255
        val blue = argb and 255
        val most = maxOf(red, green, blue)
        if (argb ushr 24 != 255 || most !in 0x19..0x48 || most - minOf(red, green, blue) > 0x12) return null
        return (0xFF shl 24) or ((red * 0.68f).roundToInt() shl 16) or
            ((green * 1.02f).roundToInt() shl 8) or (blue * 1.08f).roundToInt()
    }

    fun isGreen(argb: Int): Boolean {
        val (hue, saturation, _) = hsv(argb)
        return saturation >= 0.4 && hue in 80.0..165.0
    }

    /** Black at 0, pure cyan at 1, white at 2. */
    private fun cyan(level: Double): Int {
        val white = (level - 1).coerceAtLeast(0.0)
        val full = level.coerceAtMost(1.0)
        fun part(x: Double) = ((x * full + (1 - x * full) * white) * 255).roundToInt()
        return (part(0.0) shl 16) or (part(0.82) shl 8) or part(1.0)
    }

    private fun luminance(rgb: Int): Double {
        fun part(shift: Int) = ((rgb shr shift and 255) / 255.0).let {
            if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    private fun hsv(argb: Int): Triple<Double, Double, Double> {
        val red = (argb shr 16 and 255) / 255.0
        val green = (argb shr 8 and 255) / 255.0
        val blue = (argb and 255) / 255.0
        val max = maxOf(red, green, blue)
        val range = max - minOf(red, green, blue)
        if (range == 0.0) return Triple(0.0, 0.0, max)
        val hue = when (max) {
            red -> 60 * (green - blue) / range
            green -> 120 + 60 * (blue - red) / range
            else -> 240 + 60 * (red - green) / range
        }
        return Triple((hue + 360) % 360, range / max, max)
    }
}
