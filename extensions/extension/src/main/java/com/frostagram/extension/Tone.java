package com.frostagram.extension;

import java.util.Locale;

/**
 * The elements that can have a colour of their own, picked under Theme, Advanced
 * ({@link ToneSettings}). One without follows the theme, or keeps Instagram's colour if it never
 * was in the theme's. {@link Tint} hands the colours out.
 *
 * Instagram's come first, in the order the patches know them by (FrostTones): the number of one
 * is in the colours they put into Instagram's code. Change both together.
 */
enum Tone {
    BUTTON(Place.INSTAGRAM, "Buttons", 0x0087A6, Range.FILL),
    LINK(Place.INSTAGRAM, "Links", 0x00FFFF, Range.MARK),
    CONTROL(Place.INSTAGRAM, "Switches and checks", 0x00FFFF, Range.MARK),
    RING(Place.INSTAGRAM, "New stories", 0x00FFFF, Range.MARK),
    FRIENDS(Place.INSTAGRAM, "Close friends", 0x2456E8, Range.ANY),
    SEEN(Place.INSTAGRAM, "Watched stories", 0x1D313A, Range.ANY),
    BADGE(Place.INSTAGRAM, "Numbers on icons", 0x0087A6, Range.FILL),
    UNREAD(Place.INSTAGRAM, "Unread dot", 0x00FFFF, Range.MARK),
    ONLINE(Place.INSTAGRAM, "Online dot", 0x1CD164, Range.MARK, false),
    TICK(Place.INSTAGRAM, "Verified tick", 0x00FFFF, Range.MARK),
    DOTS(Place.INSTAGRAM, "Dots under photos", 0x00FFFF, Range.MARK),
    TEXT(Place.INSTAGRAM, "Text", 0xF8F9F9, Range.MARK, false),
    SECOND(Place.INSTAGRAM, "Small text", 0xA2A9B4, Range.MARK, false),
    ICON(Place.INSTAGRAM, "Icons", 0xF8F9F9, Range.MARK, false),
    SECOND_ICON(Place.INSTAGRAM, "Small icons", 0xA2A9B4, Range.MARK, false),
    LINE(Place.INSTAGRAM, "Lines", 0x1D313A, Range.ANY),
    SHEET(Place.INSTAGRAM, "Sheets and cards", 0x111D21, Range.BACK),
    FIELD(Place.INSTAGRAM, "Fields and grey buttons", 0x192A32, Range.BACK),
    TAB(Place.INSTAGRAM, "Chosen tab and search", 0x1C3036, Range.BACK),
    RED(Place.INSTAGRAM, "Delete and errors", 0xE4010D, Range.MARK, false),
    MINE(Place.INSTAGRAM, "Your messages", 0x006B82, Range.FILL),

    LANTERN(Place.CELLAR, "Lantern light", 0x00FFFF, Range.MARK),
    JARS(Place.CELLAR, "Glow of the jars", 0x00FFFF, Range.MARK),
    GLASS(Place.CELLAR, "Glass", 0xC8EBF0, Range.ANY),
    STONE(Place.CELLAR, "Stone", 0xA8CED6, Range.ANY),
    WOOD(Place.CELLAR, "Wood", 0xA8CED6, Range.ANY),
    ICE(Place.CELLAR, "Ice and snow", 0xD7F0F5, Range.ANY),
    MIST(Place.CELLAR, "Mist", 0xA8CED6, Range.ANY),
    STICKERS(Place.CELLAR, "Stickers", 0xD7F0F5, Range.ANY),

    NAME(Place.MESSAGES, "Name at the top", 0x00FFFF, Range.MARK),
    PENCIL(Place.MESSAGES, "New message button", 0x00FFFF, Range.MARK),
    EYE(Place.MESSAGES, "Eye for hidden stories", 0x00FFFF, Range.FREE),
    NOTES(Place.MESSAGES, "Notes button", 0x00FFFF, Range.MARK),
    BUBBLES(Place.MESSAGES, "Note bubbles", 0x1A1C1C, Range.FILL),
    CHATS(Place.MESSAGES, "Quiet chats button", 0x00FFFF, Range.MARK),
    DAY(Place.MESSAGES, "Time bars", 0x00FFFF, Range.MARK),
    TRAY(Place.MESSAGES, "Line under stories", 0x7D9AA2, Range.ANY),
    PANEL(Place.MESSAGES, "Cards", 0x0C1518, Range.BACK),

    GLOW(Place.BEHIND, "Background", 0x06141A, Range.GLOW),
    SPECKS(Place.BEHIND, "Rising frost", 0x00FFFF, Range.ANY),

    TITLE(Place.PAGES, "Titles", 0x00FFFF, Range.MARK),
    WORDS(Place.PAGES, "Text", 0xF0FAFC, Range.MARK),
    SMALL(Place.PAGES, "Small text", 0x9CB3B9, Range.MARK),
    LAMP(Place.PAGES, "Icons", 0x00FFFF, Range.MARK),
    SWITCH(Place.PAGES, "Switches", 0x00FFFF, Range.MARK),
    ACCENT(Place.PAGES, "Buttons", 0x00FFFF, Range.MARK),
    RULE(Place.PAGES, "Lines", 0x7D9AA2, Range.ANY);

    /** Where an element is, in the order of the page. */
    enum Place {
        CELLAR("Cellar"), MESSAGES("Messages"), BEHIND("Behind the pages"), INSTAGRAM("Instagram"), PAGES("FrostAgram");

        final String label;

        Place(String label) {
            this.label = label;
        }
    }

    /** How light a colour may be, so that what it is used for can still be read. */
    enum Range {
        /** Text, icons and lines on a black page. */
        MARK(Shade.READABLE, 1),
        /** With white text on it. */
        FILL(0.004, 0.32),
        /** Behind everything else on it. */
        BACK(0, 0.09),
        /** The page itself. */
        GLOW(0, 0.03),
        ANY(0.004, 1),
        /** Down to black, even where that cannot be seen. */
        FREE(0, 1);

        final double least, most;

        Range(double least, double most) {
            this.least = least;
            this.most = most;
        }
    }

    final Place place;
    final String label;
    /** What it is in, written down in cyan, where it has more than one shade. */
    final int base;
    final Range range;
    /** Whether it is in the theme's colour without one of its own. */
    final boolean follows;

    Tone(Place place, String label, int base, Range range) {
        this(place, label, base, range, true);
    }

    Tone(Place place, String label, int base, Range range, boolean follows) {
        this.place = place;
        this.label = label;
        this.base = 0xFF000000 | base;
        this.range = range;
        this.follows = follows;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** This colour, or the closest to it that the element can have. */
    int fit(int color) {
        return Shade.within(color, range.least, range.most);
    }

    // --- Written down ---------------------------------------------------------------------

    /** The colours picked, as "stone=ff8844,wood=…". */
    static String write(int[] own) {
        StringBuilder out = new StringBuilder();
        for (Tone tone : values()) {
            int color = own[tone.ordinal()];
            if (color == 0) continue;
            if (out.length() > 0) out.append(',');
            out.append(tone.key()).append('=').append(String.format(Locale.ROOT, "%06x", color & 0xFFFFFF));
        }
        return out.toString();
    }

    /** One for each element, 0 for one without. What it does not know is left out. */
    static int[] read(String text) {
        int[] own = new int[values().length];
        if (text == null || text.isEmpty()) return own;
        for (String part : text.split(",")) {
            int at = part.indexOf('=');
            int color = at < 0 ? 0 : Shade.parse(part.substring(at + 1));
            if (color == 0) continue;
            for (Tone tone : values()) {
                if (tone.key().equals(part.substring(0, at))) own[tone.ordinal()] = tone.fit(color);
            }
        }
        return own;
    }

    /** The one with this name among Instagram's colours, or null. */
    static Tone named(String key) {
        for (Tone tone : values()) if (tone.key().equals(key)) return tone;
        return null;
    }
}
