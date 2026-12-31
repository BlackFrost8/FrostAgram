#!/usr/bin/env python3
"""Exercise the shipped ring colours on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "extensions/extension/src/main/java/com/frostagram/extension/FrostColors.java"
GLASS = SOURCE.with_name("Glass.java")
SHADE = SOURCE.with_name("Shade.java")
PALETTE = ROOT / "patches/src/main/kotlin/com/frostagram/patches/display/FrostPalette.kt"

HARNESS = r'''
package com.frostagram.extension;
public class Harness {
    static int hue(int c) {
        float[] h = java.awt.Color.RGBtoHSB(c >> 16 & 255, c >> 8 & 255, c & 255, null);
        return Math.round(h[0] * 360);
    }
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    /** How light a colour is, as contrast is measured. */
    static double light(int c) {
        double out = 0;
        double[] part = {0.0722, 0.7152, 0.2126};
        for (int i = 0; i < 3; i++) {
            double v = (c >> 8 * i & 255) / 255.0;
            out += part[i] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return out;
    }
    static void same(String color) {
        check(color + " changed", FrostColors.ringColor(color) == android.graphics.Color.parseColor(color));
    }
    public static void main(String[] args) {
        // Your messages: three steps from dark to lighter, and white stays readable on all of them.
        int[] mine = FrostColors.chatColors();
        check("three steps", mine.length == 3 && mine[1] == (0xFF000000 | Tone.MINE.base));
        for (int i = 0; i < 3; i++) {
            check("one after the other", mine[i] == FrostColors.chatColor(new int[]{0xFFD300C5, 0xFF7638FA, 0xFF4A5DF9}[i]));
            check("from dark to light", i == 0 || light(mine[i]) > light(mine[i - 1]));
            check("white text on step " + i, 1.05 / (light(mine[i]) + 0.05) >= 4.2);
            check("the hue of the buttons, not Instagram's blue", hue(mine[i]) >= 186 && hue(mine[i]) <= 194);
            int vivid = Shade.of(mine[i], Shade.CYAN, true);
            check("with Vibrancy", hue(vivid) >= 186 && hue(vivid) <= 194 && 1.05 / (light(vivid) + 0.05) >= 4.2);
        }
        check("see-through", FrostColors.chatColor(0x80D300C5) >>> 24 == 0x80);
        // A theme somebody picked for a chat.
        for (int color : new int[]{0xFFFF0169, 0xFF0095F6, 0xFFFFFFFF, 0xFF000000, 0xFF25D366, 0}) check("a picked theme", FrostColors.chatColor(color) == color);
        Tint.own.put(Tone.MINE, 0xFF8A2BE2);
        for (int color : FrostColors.chatColors()) check("a colour of their own", hue(color) >= 262 && hue(color) <= 282);
        Tint.own.clear();
        // Illustrations: every colour of the brand and blue becomes cyan and keeps how light and strong it is.
        for (int color : new int[]{0xFFD300C5, 0xFF7638FA, 0xFFFF0169, 0xFFFF7A00, 0xFFFFD600, 0xFF4A5DF9, 0xFF0064E0}) {
            int out = Drawn.cyan(color);
            check("drawn " + Integer.toHexString(color), hue(out) == 180 && Math.max(color >> 16 & 255, Math.max(color >> 8 & 255, color & 255)) == (out & 255));
        }
        for (int color : new int[]{0xFFFFFFFF, 0xFF000000, 0xFF25292E, 0xFFF3F5F7, 0xFF58C322, 0, 0x00FF0169}) check("stays", Drawn.cyan(color) == color);

        // Today's gradient and the older one, from yellow to purple: from light to pure cyan, never teal.
        for (String[] ring : new String[][]{
                {"#FFD600", "#FF7A00", "#FF0169", "#D300C5", "#7638FA"},
                {"#fdcb5c", "#fd8d32", "#d10869", "#a307ba"}}) {
            int last = 256;
            check("ends in pure cyan", FrostColors.ringColor(ring[ring.length - 1]) == 0xFF00FFFF);
            for (String color : ring) {
                int out = FrostColors.ringColor(color), green = out >> 8 & 255;
                check(color + " became " + Integer.toHexString(out), hue(out) == 180 && green == 255 && (out & 255) == 255 && out >>> 24 == 255);
                check(color + " is lighter than the step before", (out >> 16 & 255) <= last);
                last = out >> 16 & 255;
            }
        }
        // Close friends, as the light and the dark theme have it.
        check("start", FrostColors.ringColor("#1CD164") == 0xFF2456E8);
        check("end", FrostColors.ringColor("#15A24D") == 0xFF1A3FCB);
        // See-through stays see-through.
        check("alpha", FrostColors.ringColor("#80FF0169") >>> 24 == 0x80);
        // A watched story, black, white, blue and what is already cyan.
        for (String color : new String[]{"#DBDFE4", "#32353E", "#0C1014", "#FFFFFF", "#0095F6", "#00FFFF"}) same(color);
        for (String color : new String[]{"#2456E8", "#1A3FCB"}) same(color);
        // Pages laid out by the server: a chart, a link, a button, a text field.
        for (int color : new int[]{0xFFD300C5, 0xFF7638FA, 0xFF708DFF, 0xFF8F9BFF}) {
            int out = FrostColors.screenColor(color);
            check(Integer.toHexString(color) + " became " + Integer.toHexString(out), out == 0xFF00FFFF);
        }
        int dark = FrostColors.screenColor(0xFF3849DA);
        check("a link on white stays dark", hue(dark) >= 184 && hue(dark) <= 202 && (dark >> 8 & 255) < 130);
        check("the main button", FrostColors.screenColor(0xFF4A5DF9) == 0xFF0087A6);
        check("a grey", FrostColors.screenColor(0xFF25292E) == Glass.grey(0xFF25292E) && Glass.grey(0xFF25292E) != 0xFF25292E);
        // "Log out", a warning, a success, the verified blue, the page, text.
        for (int color : new int[]{0xFFED4956, 0xFFFF3040, 0xFFFFB020, 0xFF58C322, 0xFF0095F6, 0xFF0C1014, 0xFFF3F5F7, 0xFFA2AAB4, 0, 0xFF000000}) {
            check(Integer.toHexString(color) + " changed to " + Integer.toHexString(FrostColors.screenColor(color)), FrostColors.screenColor(color) == color);
        }
        // In another colour they come out as the same shades of that one.
        Tint.started = 0xFFFF8000;
        check("a ring in orange", FrostColors.ringColor("#7638FA") == 0xFFFF8000);
        check("a chart in orange", FrostColors.screenColor(0xFFD300C5) == 0xFFFF8000);
        check("a grey in orange", hue(Glass.grey(0xFF25292E)) < 60);
        check("close friends stay blue", FrostColors.ringColor("#1CD164") == 0xFF2456E8);
        for (String color : new String[]{"#DBDFE4", "#32353E", "#0C1014", "#FFFFFF"}) same(color);
        Tint.started = 0xFF4060FF;
        check("but not in a blue theme", FrostColors.ringColor("#1CD164") == 0xFF1CD164);
        Tint.started = Shade.CYAN;
        // Each element can have a colour of its own, next to the others.
        Tint.own.put(Tone.RING, 0xFFFF8000);
        check("only the ring", FrostColors.ringColor("#7638FA") == 0xFFFF8000 && FrostColors.ringColor("#1CD164") == 0xFF2456E8
                && FrostColors.screenColor(0xFF4A5DF9) == 0xFF0087A6);
        check("lighter steps stay lighter", (FrostColors.ringColor("#FFD600") & 255) > 40);
        same("#2B3036");
        Tint.own.put(Tone.SEEN, 0xFF402010);
        check("a watched ring", (FrostColors.ringColor("#2B3036") & 0xFFF8F8F8) == 0xFF402010);
        same("#DBDFE4");
        Tint.own.put(Tone.BUTTON, 0xFF802020);
        Tint.own.put(Tone.LINK, 0xFFFFCB45);
        check("a button", FrostColors.screenColor(0xFF4A5DF9) == 0xFF802020);
        check("a link", FrostColors.screenColor(0xFF708DFF) == 0xFFFFCB45);
        Tint.own.put(Tone.SHEET, 0xFF201008);
        Tint.own.put(Tone.FIELD, 0xFF301008);
        check("a sheet", Glass.grey(0xFF191C1F) == 0xFF201008);
        check("a field", Glass.grey(0xFF25292E) == 0xFF301008);
        Tint.own.put(Tone.FIELD, 0xFF303030);
        check("only once", Glass.grey(Glass.grey(0xFF25292E)) == 0xFF303030);
        Tint.own.clear();
        try { FrostColors.ringColor("nonsense"); throw new AssertionError("accepted nonsense"); }
        catch (IllegalArgumentException expected) { }
    }
}
'''
COLOR = '''package android.graphics;
public class Color {
    public static int alpha(int c) { return c >>> 24; }
    public static int red(int c) { return c >> 16 & 255; }
    public static int green(int c) { return c >> 8 & 255; }
    public static int blue(int c) { return c & 255; }
    public static int parseColor(String s) {
        if (!s.matches("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) throw new IllegalArgumentException(s);
        long c = Long.parseLong(s.substring(1), 16);
        return (int) (s.length() == 7 ? c | 0xFF000000L : c);
    }
}
'''
TINT = '''package com.frostagram.extension;
class Tint {
    static int started = Shade.CYAN;
    static java.util.Map<Tone, Integer> own = new java.util.HashMap<>();
    static int themed(Tone tone, int argb) {
        return own.containsKey(tone) ? Shade.like(argb, tone.base, own.get(tone)) : tone.follows ? Shade.of(argb, started) : argb;
    }
    static boolean isPicked(int argb) { return own.containsValue(argb); }
    static int own(Tone tone, int argb) { return own.containsKey(tone) ? themed(tone, argb) : argb; }
}
'''


class FrostColorsTests(unittest.TestCase):
    def test_rings(self):
        java_home = os.environ.get("JAVA_HOME")
        tool = lambda name: str(Path(java_home, "bin", name)) if java_home else shutil.which(name)
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "Harness.java").write_text(HARNESS, encoding="utf-8")
            (folder / "Color.java").write_text(COLOR, encoding="utf-8")
            glass = GLASS.read_text(encoding="utf-8")
            grey = re.search(r"private static final int SHEETS = [^;]+;", glass).group(0) \
                + re.search(r"static int grey\(.*?\n    \}", glass, re.S).group(0)
            (folder / "Tone.java").write_text(SOURCE.with_name("Tone.java").read_text(encoding="utf-8"), encoding="utf-8")
            (folder / "Glass.java").write_text(
                "package com.frostagram.extension; import android.graphics.Color; class Glass { " + grey + " }", encoding="utf-8")
            (folder / "Shade.java").write_text(SHADE.read_text(encoding="utf-8"), encoding="utf-8")
            (folder / "Tint.java").write_text(TINT, encoding="utf-8")
            (folder / "FrostColors.java").write_text(SOURCE.read_text(encoding="utf-8"), encoding="utf-8")
            drawn = SOURCE.with_name("Illustrations.java").read_text(encoding="utf-8")
            (folder / "Drawn.java").write_text("package com.frostagram.extension; class Drawn { "
                + re.search(r"private static final float LEAST = [^;]+;", drawn).group(0)
                + re.search(r"static int cyan\(.*?\n    \}", drawn, re.S).group(0) + " }", encoding="utf-8")
            subprocess.run([tool("javac"), "-d", str(folder), *map(str, folder.glob("*.java"))], check=True)
            subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension.Harness"], check=True)

    def test_same_ramp_in_the_patches(self):
        """Colours replaced while building must match those replaced while running."""
        java, kotlin = SOURCE.read_text(encoding="utf-8"), PALETTE.read_text(encoding="utf-8")

        def numbers(text, name):
            found = re.search(name + r"(?:: \w+)? = (?:\{|\w+\()(.*?)[})]", text).group(1)
            return [float(int(x, 16)) if x.strip().startswith("0x") else float(x.strip().rstrip("f")) for x in found.split(",")]

        for name in ("STOPS", "RAMP"):
            self.assertEqual(numbers(java, name), numbers(kotlin, name), name)
        for name in ("CLOSE_FRIENDS_START", "CLOSE_FRIENDS_END"):
            inside = re.search(name + r" = 0x(\w+);", java).group(1)
            self.assertIn(f"{name} = 0xFF{inside}.toInt()", kotlin)

    def test_same_greys_in_the_patches(self):
        """The greys of the palette and those of Compose screens must stay one."""
        java, kotlin = GLASS.read_text(encoding="utf-8"), PALETTE.read_text(encoding="utf-8")
        one = re.search(r"static int grey\(int argb\).*?\n    \}", java, re.S).group(0)
        other = re.search(r"fun grey\(argb: Int\).*?\n    \}", kotlin, re.S).group(0)
        for text in (one, other):
            self.assertEqual(re.findall(r"0\.68|1\.02|1\.08", text), ["0.68", "1.02", "1.08"])
            self.assertEqual(sorted(re.findall(r"0x(?:19|48|12)", text)), ["0x12", "0x19", "0x48"])

    def test_same_elements_in_the_patches(self):
        """The patches put the number of an element into Instagram's code, and its name next to its colours."""
        java = SOURCE.with_name("Tone.java").read_text(encoding="utf-8")
        kotlin = PALETTE.with_name("FrostTone.kt").read_text(encoding="utf-8")
        instagram = re.findall(r"^    ([A-Z_]+)\(Place\.(\w+)", java, re.M)
        first = [name for name, place in instagram if place == "INSTAGRAM"]
        listed = re.search(r"enum class FrostTone \{(.*?);", kotlin, re.S).group(1)
        self.assertEqual([name.strip() for name in listed.split(",")], first)
        self.assertEqual([name for name, _ in instagram][:len(first)], first)
        sheets = re.search(r"SHEETS = (0x\w+);", GLASS.read_text(encoding="utf-8")).group(1)
        self.assertIn(f"<= {sheets}) SHEET else FIELD", kotlin)


if __name__ == "__main__":
    unittest.main()
