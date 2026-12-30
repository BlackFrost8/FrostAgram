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
PALETTE = ROOT / "patches/src/main/kotlin/com/frostagram/patches/display/FrostPalette.kt"

HARNESS = r'''
package com.frostagram.extension;
public class Harness {
    static int hue(int c) {
        float[] h = java.awt.Color.RGBtoHSB(c >> 16 & 255, c >> 8 & 255, c & 255, null);
        return Math.round(h[0] * 360);
    }
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static void same(String color) {
        check(color + " changed", FrostColors.ringColor(color) == android.graphics.Color.parseColor(color));
    }
    public static void main(String[] args) {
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


class FrostColorsTests(unittest.TestCase):
    def test_rings(self):
        java_home = os.environ.get("JAVA_HOME")
        tool = lambda name: str(Path(java_home, "bin", name)) if java_home else shutil.which(name)
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "Harness.java").write_text(HARNESS, encoding="utf-8")
            (folder / "Color.java").write_text(COLOR, encoding="utf-8")
            grey = re.search(r"static int grey\(.*?\n    \}", GLASS.read_text(encoding="utf-8"), re.S).group(0)
            (folder / "Glass.java").write_text(
                "package com.frostagram.extension; import android.graphics.Color; class Glass { " + grey + " }", encoding="utf-8")
            (folder / "FrostColors.java").write_text(SOURCE.read_text(encoding="utf-8"), encoding="utf-8")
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


if __name__ == "__main__":
    unittest.main()
