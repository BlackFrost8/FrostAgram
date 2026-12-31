package com.frostagram.patches.display

/**
 * The elements of Instagram that can have a colour of their own, by the names and in the order
 * the extension's Tone has them. Change both together: a number is all that a colour in the code
 * has to say which one it is for.
 */
internal enum class FrostTone {
    BUTTON, LINK, CONTROL, RING, FRIENDS, SEEN, BADGE, UNREAD, ONLINE, TICK, DOTS, TEXT, SECOND, ICON, SECOND_ICON,
    LINE, SHEET, FIELD, TAB, RED, MINE;

    val key = name.lowercase()

    companion object {
        /** What stands for no element of its own, only for the theme. */
        const val THEME = "theme"

        /** What a grey is for that has no other name: the extension's Glass.grey tells them apart the same way. */
        fun ofGrey(argb: Int) =
            if (maxOf(argb shr 16 and 255, argb shr 8 and 255, argb and 255) <= 0x28) SHEET else FIELD

        /** For white text on it, or drawn on black. */
        fun ofAccent(argb: Int) = if (argb == FrostPalette.DEEP) BUTTON else LINK
    }
}

/** The number of an element where a colour is packed for Compose, in bits that are 0 in any other. */
internal val FrostTone?.number get() = if (this == null) 0L else ordinal + 1L
