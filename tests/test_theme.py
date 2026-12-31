#!/usr/bin/env python3
"""Exercise the theme's shades and the colour table it hands to Android on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

HARNESS = r'''
package com.frostagram.extension;
import java.nio.file.*;
import java.util.*;
public class Harness {
    static final int[] THEMES = {0xFFFF0000, 0xFFFF8000, 0xFFFFFF00, 0xFF80FF00, 0xFF00FF00, 0xFF4060FF, 0xFFA082FF, 0xFFFF00FF,
            0xFFFFFFFF, 0xFF7F8F9F, 0xFFFFCB45, 0xFF1A8CFF};
    /** What FrostAgram is made of, from the accent down to the page. */
    static final int[] SHADES = {0xFF00FFFF, 0xFF66FFFF, 0xFFB8FFFF, 0xFF0087A6, 0xFF006FA6, 0xFF9CB3B9, 0xFF6F8990, 0xFF5E7A82,
            0xFF23383E, 0xFF15252A, 0xFF0C1518, 0xFF00171C, 0xFF04080A, 0xFFF0FAFC, 0xFF192A32};
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static String hex(int c) { return Integer.toHexString(c); }
    static double contrast(int a, int b) {
        double x = Shade.luminance(a) + 0.05, y = Shade.luminance(b) + 0.05;
        return Math.max(x, y) / Math.min(x, y);
    }
    static int most(int c) { return Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255)); }

    static void shades() {
        for (int shade : SHADES) check("cyan changed " + hex(shade), Shade.of(shade, Shade.CYAN) == shade);
        for (int theme : THEMES) {
            check("the accent is the colour itself: " + hex(theme), Shade.of(Shade.CYAN, theme) == theme);
            for (int shade : SHADES) {
                int out = Shade.of(shade, theme);
                String what = hex(shade) + " in " + hex(theme) + " became " + hex(out);
                check(what + ", see-through", out >>> 24 == 255 && Shade.of(shade & 0x40FFFFFF, theme) == (out & 0x40FFFFFF));
                check(what + ", brighter", most(out) <= most(shade));
                // Whatever has white text on it keeps that readable, and the dark ones stay dark.
                if (Shade.luminance(shade) <= 0.21) check(what + ", lighter", Shade.luminance(out) <= Shade.luminance(shade) + 0.004);
                float away = Math.abs(Shade.hue(out) - Shade.hue(theme));
                if (Shade.strength(out) > 0.25f && most(out) > 60) check(what + ", another hue", Math.min(away, 360 - away) < 8);
            }
            check("white on a button in " + hex(theme), contrast(0xFFFFFFFF, Shade.of(0xFF0087A6, theme)) >= 4.1);
            check("the page's text in " + hex(theme), contrast(0xFF000000, Shade.of(0xFF9CB3B9, theme)) >= 4.5);
            // From dark to light it stays in order.
            check("steps in " + hex(theme), Shade.luminance(Shade.of(0xFF0C1518, theme)) < Shade.luminance(Shade.of(0xFF23383E, theme))
                    && Shade.luminance(Shade.of(0xFF23383E, theme)) < Shade.luminance(Shade.of(0xFF6F8990, theme)));
        }
        // Close friends differ from everyone, whatever the theme.
        check("blue friends", Shade.of(0xFF2456E8, 0xFFFF0000) == 0xFF2456E8 && Shade.of(0x801A3FCB, 0xFFFFCB45) == 0x801A3FCB);
        check("green friends", Shade.of(0xFF2456E8, 0xFF4060FF) == 0xFF1CD164 && Shade.of(0x801A3FCB, 0xFF1A8CFF) == 0x8015A24D);
    }

    /** The icon is there in some colours only: the one that looks most like the theme's. */
    static void nearest() {
        int[] icons = {ICONS};
        for (int i = 0; i < icons.length; i++) check("itself " + hex(icons[i]), Shade.nearest(0xFF000000 | icons[i], icons) == i);
        // What is picked with the sliders or by code, and what one would call it.
        int[][] picked = {{0xFF00B8B8, 0}, {0xFF009DB5, 0}, {0xFF1A4FFF, 1}, {0xFF2456E8, 1}, {0xFF6A3DF0, 2}, {0xFFFF00FF, 3}, {0xFFFF3D9A, 4},
                {0xFFFF0000, 5}, {0xFFB00000, 5}, {0xFFFF8000, 6}, {0xFFFFD700, 7}, {0xFFAAFF00, 8}, {0xFF00FF00, 9}, {0xFF1E8E3E, 9},
                {0xFFF4F4F4, 11}, {0xFF9A9A9A, 11}};
        for (int[] one : picked) {
            int at = Shade.nearest(one[0], icons);
            check(hex(one[0]) + " has the icon in " + hex(icons[at]), at == one[1]);
        }
    }

    /** With Vibrancy: stronger, but as readable, and the accent as it was picked. */
    static void vibrancy() {
        for (int theme : new int[]{Shade.CYAN, 0xFFFF0000, 0xFFFFFF00, 0xFF4060FF, 0xFFA082FF, 0xFFFFCB45, 0xFFFFFFFF, 0xFF7F8F9F}) {
            check("the accent in " + hex(theme), Shade.of(Shade.CYAN, theme, true) == theme);
            for (int shade : SHADES) {
                int before = Shade.of(shade, theme), out = Shade.of(shade, theme, true);
                String what = hex(shade) + " in " + hex(theme) + " became " + hex(before) + " and " + hex(out);
                check(what + ", without it", Shade.of(shade, theme, false) == before);
                check(what + ", see-through", Shade.of(shade & 0x40FFFFFF, theme, true) == (out & 0x40FFFFFF));
                if (shade == Shade.CYAN) continue;
                check(what + ", weaker", Shade.strength(out) >= Shade.strength(before) - 0.004);
                check(what + ", darker", most(out) >= most(before));
                float strength = Shade.strength(before), away = Math.abs(Shade.hue(out) - Shade.hue(before));
                if (strength > 0.05f && strength < 0.6f) check(what + ", hardly stronger", Shade.strength(out) > strength * 1.4f);
                if (strength > 0.25f && most(before) > 60) check(what + ", another hue", Math.min(away, 360 - away) < 8);
                if (strength == 0f) check(what + ", a grey that changed", out == before);
            }
            check("white on a button in " + hex(theme), contrast(0xFFFFFFFF, Shade.of(0xFF0087A6, theme, true)) >= 3.4);
            check("the page's text in " + hex(theme), contrast(Shade.of(0xFF04080A, theme, true), Shade.of(0xFF9CB3B9, theme, true)) >= 4.5
                    && contrast(Shade.of(0xFF0C1518, theme, true), Shade.of(0xFFF0FAFC, theme, true)) >= 7);
        }
        check("friends", Shade.of(0xFF2456E8, 0xFFFF0000, true) == 0xFF2456E8 && Shade.of(0xFF2456E8, 0xFF4060FF, true) == 0xFF1CD164);
    }

    static void picking() {
        for (int theme : THEMES) check("changed " + hex(theme), Shade.readable(theme) == theme);
        for (int dark : new int[]{0xFF000000, 0xFF0000FF, 0xFF200000, 0xFF000040, 0xFF102030}) {
            int out = Shade.readable(dark);
            check(hex(dark) + " became " + hex(out), out >>> 24 == 255 && contrast(0xFF000000, out) >= 4.1);
            check("twice", Shade.readable(out) == out);
        }
        // A dark red gets brighter before it gets pink.
        check("dark red", (Shade.readable(0xFF600000) & 0xFFFF) == 0);
        for (int hue = 0; hue < 360; hue += 15) {
            double last = -1;
            for (int i = 0; i <= 20; i++) {
                int color = Shade.at(hue, i / 20f);
                check("not in order: " + hex(color), Shade.luminance(color) > last);
                check("not readable: " + hex(color), Shade.readable(color) == color);
                last = Shade.luminance(color);
                check("the slider for " + hex(color), Math.abs(Shade.shade(color) - i / 20f) < 0.03f);
                float away = Math.abs(Shade.hue(color) - hue);
                check("its hue " + hex(color), Shade.strength(color) < 0.2f || Math.min(away, 360 - away) < 4);
            }
        }
        check("cyan on the sliders", Math.abs(Shade.hue(Shade.CYAN) - 180) < 0.01f);
        check("write", Shade.code(Shade.CYAN).equals("#00ffff") && Shade.code(0xFF0A0B0C).equals("#0a0b0c"));
        check("read", Shade.parse("#00FFff") == Shade.CYAN && Shade.parse(" 0A0B0C ") == 0xFF0A0B0C && Shade.parse("000000") == 0xFF000000);
        for (String not : new String[]{"", "#", "#00FFF", "#00FFFFF", "00FFFG", "##0FFFF"}) check("took " + not, Shade.parse(not) == 0);
        check("text on it", Shade.isDark(0xFF2E55FF) && !Shade.isDark(Shade.CYAN) && !Shade.isDark(0xFFFF5F5F));
    }

    /** The colours that single elements have of their own. */
    static void elements() {
        int[] presets = {0xFF00FFFF, 0xFF5B9BFF, 0xFFFF5F5F, 0xFFFFCB45, 0xFFFFFFFF, 0xFF000000, 0xFF123456, 0xFF7F8F9F};
        for (Tone tone : Tone.values()) {
            check(tone + " is not in its own range", tone.fit(tone.base) == tone.base);
            for (int color : presets) {
                int fit = tone.fit(color);
                double light = Shade.luminance(fit);
                String what = tone + " in " + hex(color) + " became " + hex(fit);
                check(what, fit >>> 24 == 255 && light >= tone.range.least - 0.006 && light <= tone.range.most + 0.006);
                check(what + ", not twice", tone.fit(fit) == fit);
                // What an element is made of becomes exactly the colour picked, and lighter parts stay lighter.
                check(what + ", not that", Shade.like(tone.base, tone.base, fit) == fit);
                check(what + ", see-through", Shade.like(tone.base & 0x40FFFFFF, tone.base, fit) == (fit & 0x40FFFFFF));
                check(what + ", steps", Shade.luminance(Shade.like(0xFFFFFFFF, tone.base, fit)) >= light - 0.003
                        && Shade.luminance(Shade.like(0xFF000000, tone.base, fit)) <= light);
                // On the sliders and back again.
                int slid = Shade.at(Shade.hue(fit), Shade.part(fit), Shade.shade(fit, tone.range.least, tone.range.most),
                        tone.range.least, tone.range.most);
                check(what + ", slid to " + hex(slid), near(slid, fit, Shade.luminance(fit) > 0.9 ? 24 : 9));
            }
        }
        int[] own = new int[Tone.values().length];
        check("nothing", Tone.write(own).isEmpty() && Arrays.equals(Tone.read(""), own) && Arrays.equals(Tone.read(null), own));
        own[Tone.STONE.ordinal()] = 0xFFFF8844;
        own[Tone.SECOND_ICON.ordinal()] = 0xFFA0B0C0;
        check("written", Tone.write(own).equals("second_icon=a0b0c0,stone=ff8844") && Arrays.equals(Tone.read(Tone.write(own)), own));
        // What another version wrote, or something broken.
        check("unknown", Arrays.equals(Tone.read("gone=112233,,=,stone=ff8844,wood,wood=zz,second_icon=a0b0c0"), own));
        check("too light", Shade.luminance(Tone.read("sheet=ffffff")[Tone.SHEET.ordinal()]) < 0.1);
        // The eyes can be anything, black as well.
        for (int color : new int[]{0xFF000000, 0xFF000001, 0xFF200000, 0xFFFFFFFF}) {
            check("an eye in " + hex(color), Tone.EYE.fit(color) == color && Tone.read("eye=" + hex(color).substring(2))[Tone.EYE.ordinal()] == color);
        }
        check("the lowest shade", Shade.at(300, 1f, 0f, Tone.EYE.range.least, Tone.EYE.range.most) == 0xFF000000);
        // Beside black, the slider's hues can still be told apart and from the page.
        for (int hue = 0; hue < 360; hue += 30) {
            int shown = Shade.at(hue, 1f, 0f, 0.08, 1);
            check("the slider's " + hex(shown), contrast(0xFF000000, shown) >= 2.4 && Shade.strength(shown) > 0.3f);
        }
        // Notes are written on the same smoke in every theme, with a hint of its colour at most.
        for (int theme : THEMES) for (boolean vivid : new boolean[]{false, true}) {
            int smoke = Shade.of(Tone.BUBBLES.base, theme, vivid), red = smoke >> 16 & 255, green = smoke >> 8 & 255, blue = smoke & 255;
            String what = "notes in " + hex(theme) + " on " + hex(smoke);
            check(what + ", unreadable", contrast(0xFFF8F9F9, smoke) >= 14 && contrast(0xFFA2A9B4, smoke) >= 6);
            check(what + ", coloured", most(smoke) - Math.min(red, Math.min(green, blue)) <= 9);
            check(what + ", lost on black", most(smoke) >= 0x18 && most(smoke) <= 0x22);
        }
    }
    static boolean near(int a, int b, int by) {
        for (int shift = 0; shift <= 16; shift += 8) if (Math.abs((a >> shift & 255) - (b >> shift & 255)) > by) return false;
        return true;
    }

    /** Colours that are kept come back as they were. */
    static void presets() {
        int[] none = new int[Tone.values().length], some = none.clone();
        some[Tone.STONE.ordinal()] = 0xFFFF8844;
        some[Tone.WOOD.ordinal()] = 0xFFFF8844;
        some[Tone.LANTERN.ordinal()] = 0xFFFFCB45;
        Preset plain = new Preset(Shade.CYAN, none, false), rich = new Preset(0xFFFF7AB8, some, true);
        some[Tone.STONE.ordinal()] = 0;
        check("changed afterwards", rich.own()[Tone.STONE.ordinal()] == 0xFFFF8844);
        List<Preset> all = new ArrayList<>(Arrays.asList(plain, rich)), read = Preset.read(Preset.write(all));
        check("read back " + Preset.write(all), read.size() == 2 && read.get(0).isSame(plain) && read.get(1).isSame(rich) && !plain.isSame(rich));
        check("found", Preset.find(all, read.get(1)) == 1 && Preset.find(all, new Preset(Shade.CYAN, none, true)) == -1);
        check("its colours once each", rich.colors().equals(Arrays.asList(0xFFFF7AB8, 0xFFFFCB45, 0xFFFF8844)) && plain.colors().size() == 1);
        for (String broken : new String[]{null, "", ";", "00ffff", "00ffff|1", "red|0|", "00ffff|0|stone=ff8844|x"}) check("took " + broken, Preset.read(broken).isEmpty());
        check("what it does not know", Preset.read("00ffff|0|attic=ff8844").get(0).isSame(plain));
    }

    public static void main(String[] args) throws Exception {
        presets();
        shades();
        vibrancy();
        picking();
        elements();
        nearest();
        TreeMap<Integer, TintTable.Entry> colors = new TreeMap<>();
        colors.put(0x7F060003, new TintTable.Entry("first", 0xFFFF8000));
        colors.put(0x7F060004, new TintTable.Entry("frostagram_ff0087a6", 0x80123456));
        colors.put(0x7F06012C, new TintTable.Entry("last_one", 0xFF000001));
        Files.write(Paths.get(args[0]), TintTable.write("com.instagram.android", colors));
        colors.put(0x7F070001, new TintTable.Entry("a drawable", 0));
        try { TintTable.write("x", colors); throw new AssertionError("took another type"); }
        catch (IllegalArgumentException expected) { }
        System.out.println("OK");
    }
}
'''


# Cards and sheets take the page's colour until one is picked for them.
WINDOWS = r'''
package com.frostagram.extension;
class Windows {
    static final java.util.Map<Tone, Integer> OWN = new java.util.HashMap<>();
    static int own(Tone tone) { return OWN.getOrDefault(tone, 0); }
    static int of(Tone tone, int color) { return own(tone) != 0 ? own(tone) : 0xFF000000 | color; }
    RULES
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    public static void main(String[] args) {
        int page = 0xFF000000 | Tone.GLOW.base;
        check("the page's", window(Tone.PANEL) == page && window(Tone.SHEET) == page && color(Tone.SHEET) == page);
        OWN.put(Tone.GLOW, 0xFF000000);
        check("the page's own", window(Tone.PANEL) == 0xFF000000 && color(Tone.PANEL) == 0xFF000000 && window(Tone.SHEET) == 0xFF000000);
        OWN.put(Tone.SHEET, 0xFF123456);
        check("one of its own", window(Tone.SHEET) == 0xFF123456 && color(Tone.SHEET) == 0xFF123456 && window(Tone.PANEL) == 0xFF000000);
        check("others keep theirs", color(Tone.LANTERN) == (0xFF000000 | Tone.LANTERN.base));
    }
}
'''


def chunk(data, at):
    """Type, end of the header and end of a part of the table, with what Android checks of each."""
    kind, head, size = struct.unpack_from("<HHI", data, at)
    assert head >= 8 and size >= head and at + size <= len(data), (hex(at), kind, head, size)
    assert head % 4 == size % 4 == 0, "not aligned"
    return kind, at + head, at + size


def strings(data, at):
    kind, _, end = chunk(data, at)
    assert kind == 1
    count, styles, flags, start, _ = struct.unpack_from("<5I", data, at + 8)
    assert styles == 0 and flags == 0x100
    out = []
    for i in range(count):
        place = at + start + struct.unpack_from("<I", data, at + 28 + 4 * i)[0]
        letters, length = data[place], data[place + 1]
        text = data[place + 2:place + 2 + length]
        assert letters == length == len(text) and data[place + 2 + length] == 0 and place + 2 + length < end
        out.append(text.decode("ascii"))
    return out, end


def read_table(data):
    """The colours in a resources.arsc, by number, with their names."""
    kind, at, end = chunk(data, 0)
    assert kind == 2 and end == len(data) and struct.unpack_from("<I", data, 8)[0] == 1
    _, at = strings(data, at)
    kind, inner, stop = chunk(data, at)
    assert kind == 0x200 and stop == end
    package = struct.unpack_from("<I", data, at + 8)[0]
    name = data[at + 12:at + 268].decode("utf-16-le").rstrip("\0")
    types, _, keys, _, offset = struct.unpack_from("<5I", data, at + 268)
    assert offset == 0
    type_names, _ = strings(data, at + types)
    key_names, inner = strings(data, at + keys)
    kind, flags, inner = (inner, *chunk(data, inner)[1:])
    number, _, _, entries = struct.unpack_from("<BBHI", data, kind + 8)
    assert struct.unpack_from("<H", data, kind)[0] == 0x202 and inner - flags == 4 * entries
    kind, offsets, stop = (inner, *chunk(data, inner)[1:])
    assert stop == end and struct.unpack_from("<H", data, kind)[0] == 0x201
    same, _, _, count, start, config = struct.unpack_from("<BBHIII", data, kind + 8)
    assert same == number and count == entries and config == 64 and offsets == kind + 20 + config
    assert not any(data[kind + 24:kind + 84]), "for some devices only"
    out = {}
    for i, place in enumerate(struct.unpack_from(f"<{count}I", data, offsets)):
        if place == 0xFFFFFFFF:
            continue
        size, flags, key, length, zero, value, color = struct.unpack_from("<HHIHBBI", data, kind + start + place)
        assert (size, flags, length, zero, value) == (8, 0, 8, 0, 0x1C) and kind + start + place + 16 <= stop
        out[package << 24 | number << 16 | i] = (key_names[key], color)
    return name, type_names[number - 1], out


ICON_PATCH = ROOT / "patches/src/main/kotlin/com/frostagram/patches/clone/AppIconPatch.kt"
ICONS = re.findall(r'Icon\("(\w+)", 0x(\w{6}), "(\w*)"\)', ICON_PATCH.read_text(encoding="utf-8"))


class ThemeTests(unittest.TestCase):
    def test_an_icon_for_each_color(self):
        """The colours at the top of the Theme page, and the icons, each on an entry of its own."""
        page = (SRC / "ThemeSettings.java").read_text(encoding="utf-8")
        names = re.findall(r'"(\w+)"', re.search(r"String\[\] NAMES = \{(.*?)\};", page, re.S).group(1))
        colors = re.search(r"int\[\] COLORS = \{(.*?)\};", page, re.S).group(1).replace("Shade.CYAN", "0xFF00FFFF")
        self.assertEqual([(name.lower(), color) for name, color in zip(names, re.findall(r"0xFF(\w{6})", colors))],
                         [icon[:2] for icon in ICONS])
        entries = [icon[2] for icon in ICONS] + re.findall(r'INSTAGRAM_ENTRY = "(\w+)"', ICON_PATCH.read_text(encoding="utf-8"))
        self.assertEqual((len(entries), len(set(entries)), entries[0]), (13, 13, ""))

    def test_shades_and_table(self):
        java_home = os.environ.get("JAVA_HOME")
        tool = lambda name: str(Path(java_home, "bin", name)) if java_home else shutil.which(name)
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "Harness.java").write_text(HARNESS.replace("ICONS", ", ".join("0x" + icon[1] for icon in ICONS)), encoding="utf-8")
            for name in ("Shade.java", "TintTable.java", "Tone.java", "Preset.java"):
                (folder / name).write_text((SRC / name).read_text(encoding="utf-8"), encoding="utf-8")
            colors = (SRC / "FrostColors.java").read_text(encoding="utf-8")
            friends = re.findall(r"static final int CLOSE_FRIENDS_\w+ = 0x\w+;", colors)
            self.assertEqual(len(friends), 2)
            (folder / "FrostColors.java").write_text(
                "package com.frostagram.extension; class FrostColors { " + " ".join(friends) + " }", encoding="utf-8")
            tint = (SRC / "Tint.java").read_text(encoding="utf-8")
            rules = [re.search(pattern, tint, re.S).group(0) for pattern in (
                r"static int color\(Tone tone\) \{.*?\n    \}", r"static int window\(Tone tone\) \{.*?\n    \}")]
            (folder / "Windows.java").write_text(WINDOWS.replace("RULES", "\n".join(rules)), encoding="utf-8")
            table = folder / "colors.arsc"
            subprocess.run([tool("javac"), "-d", str(folder), *map(str, folder.glob("*.java"))], check=True)
            subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension.Harness", str(table)], check=True)
            subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension.Windows"], check=True)
            self.assertEqual(read_table(table.read_bytes()), ("com.instagram.android", "color", {
                0x7F060003: ("first", 0xFFFF8000),
                0x7F060004: ("frostagram_ff0087a6", 0x80123456),
                0x7F06012C: ("last_one", 0xFF000001),
            }))


if __name__ == "__main__":
    unittest.main()
