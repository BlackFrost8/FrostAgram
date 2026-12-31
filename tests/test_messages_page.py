#!/usr/bin/env python3
"""Exercise the frost's movement, the day's time counter and the page's colours on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

HARNESS = r'''
package com.frostagram.extension;
import java.util.*;
public class Harness {
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }

    static void frost() {
        check("one per 9000 square pixels", new FrostParticles(384, 802, new Random(1)).count == 34);
        check("never more than 90", new FrostParticles(2000, 2000, new Random(1)).count == 90);
        FrostParticles p = new FrostParticles(384, 802, new Random(1));
        int top = 0, bottom = 0, returned = 0;
        for (int i = 0; i < p.count; i++) {
            check("size", p.r[i] >= 0.3f && p.r[i] <= 2f);
            check("on the page", p.x[i] >= 0 && p.x[i] <= 384 && p.y[i] >= 0 && p.y[i] <= 802);
            if (p.y[i] < 401) top++; else bottom++;
        }
        check("the page starts filled, not empty", top > 5 && bottom > 5);
        for (int frame = 0; frame < 60 * 60 * 5; frame++) {
            float[] x = p.x.clone(), y = p.y.clone();
            p.move(1f);
            for (int i = 0; i < p.count; i++) {
                if (p.y[i] > y[i]) {
                    check("only what left the page starts over", y[i] < -9 || x[i] < -9 || x[i] > 393);
                    check("from the bottom", p.y[i] == 812f && p.x[i] >= 0 && p.x[i] <= 384);
                    returned++;
                } else {
                    float rise = y[i] - p.y[i], sway = Math.abs(p.x[i] - x[i]);
                    check("rises slowly: " + rise, rise > 0.049f && rise < 0.331f);
                    check("sways a little: " + sway, sway < 0.0901f);
                }
                float alpha = p.alpha(i);
                check("flickers between hidden and bright: " + alpha, alpha >= 0.019f && alpha <= 0.801f);
            }
        }
        check("they keep coming", returned > 20);
        check("same speed at 60 and 120 Hz", Math.abs(FrostParticles.step(1000f / 60f) - 1f) < 0.001f
                && Math.abs(FrostParticles.step(1000f / 120f) - 0.5f) < 0.001f);
        check("no jump after a pause", FrostParticles.step(60_000f) == 3f && FrostParticles.step(-5f) == 0f);
    }

    static long at(int day, int hour, int minute) {
        return new GregorianCalendar(2026, Calendar.DECEMBER, day, hour, minute, 0).getTimeInMillis();
    }

    static void clock() {
        final long MINUTE = 60_000L;
        check("nothing yet", UsageClock.today(at(20, 9, 0), 0) == 0);
        UsageClock.resume(0);
        check("counts while open", UsageClock.today(at(20, 9, 5), 5 * MINUTE) == 5 * MINUTE);
        UsageClock.resume(6 * MINUTE);
        UsageClock.pause(at(20, 9, 10), 10 * MINUTE);
        check("another screen of the app does not start it over", UsageClock.today(at(20, 9, 30), 30 * MINUTE) == 10 * MINUTE);
        UsageClock.pause(at(20, 9, 40), 40 * MINUTE);
        check("away does not count", UsageClock.today(at(20, 10, 0), 60 * MINUTE) == 10 * MINUTE);
        UsageClock.resume(60 * MINUTE);
        UsageClock.pause(at(20, 10, 15), 75 * MINUTE);
        check("adds up", UsageClock.today(at(20, 11, 0), 120 * MINUTE) == 25 * MINUTE);

        UsageClock.resume(200 * MINUTE);
        UsageClock.pause(at(21, 0, 4), 210 * MINUTE);
        check("over midnight: only today's part", UsageClock.today(at(21, 0, 5), 211 * MINUTE) == 4 * MINUTE);
        check("a new day starts at nothing", UsageClock.today(at(22, 8, 0), 3000 * MINUTE) == 0);
        UsageClock.resume(3000 * MINUTE);
        check("a clock set back takes nothing off", UsageClock.today(at(22, 8, 0), 2999 * MINUTE) == 0);

        midnight();
        week();

        check("texts", UsageClock.describe(59_999).equals("under a minute") && UsageClock.describe(MINUTE).equals("1 min")
                && UsageClock.describe(24 * MINUTE).equals("24 min") && UsageClock.describe(60 * MINUTE).equals("1 h")
                && UsageClock.describe(125 * MINUTE).equals("2 h 5 min"));
    }

    /** An evening that goes on past midnight, with nothing written down before then. */
    static void midnight() {
        final long MINUTE = 60_000L;
        Config.stored.clear(); Config.texts.clear();
        UsageClock.pause(at(1, 9, 0), 0);
        UsageClock.resume(0);
        UsageClock.pause(at(1, 21, 0), 20 * MINUTE);
        UsageClock.resume(100 * MINUTE);
        UsageClock.pause(at(2, 0, 30), 190 * MINUTE);
        long[] week = UsageClock.week(at(2, 0, 40), 200 * MINUTE);
        check("the hour before counts for the day before", week[6] == 30 * MINUTE && week[5] == 80 * MINUTE);
        // Not opened for days, then over midnight.
        UsageClock.resume(9000 * MINUTE);
        UsageClock.pause(at(9, 0, 10), 9025 * MINUTE);
        week = UsageClock.week(at(9, 1, 0), 9100 * MINUTE);
        check("and is that day's alone", week[6] == 10 * MINUTE && week[5] == 15 * MINUTE && week[4] == 0);
    }

    /** The days before, for the chart. */
    static void week() {
        final long MINUTE = 60_000L;
        Config.stored.clear(); Config.texts.clear();
        UsageClock.pause(at(1, 9, 0), 0);
        long elapsed = 0;
        // Ten minutes on the 1st, twenty on the 2nd and so on; nothing on the 5th.
        for (int day = 1; day <= 10; day++) {
            if (day == 5) continue;
            UsageClock.resume(elapsed);
            elapsed += day * 10 * MINUTE;
            UsageClock.pause(at(day, 20, 0), elapsed);
            elapsed += 60 * MINUTE;
        }
        long[] week = UsageClock.week(at(10, 21, 0), elapsed);
        int[] minutes = new int[7];
        for (int i = 0; i < 7; i++) minutes[i] = (int) (week[i] / MINUTE);
        check("the last seven days: " + Arrays.toString(minutes),
                Arrays.equals(minutes, new int[]{40, 0, 60, 70, 80, 90, 100}));
        check("only six days are kept besides today", Config.texts.get("usage_past").split(",").length <= 6);
        week = UsageClock.week(at(12, 8, 0), elapsed);
        check("two days later, not opened yet", week[6] == 0 && week[5] == 0 && week[4] == 100 * MINUTE && week[3] == 90 * MINUTE);
        Config.texts.put("usage_past", "nonsense,12:x,,:5");
        week = UsageClock.week(at(10, 21, 0), elapsed);
        check("a damaged note costs only the days before", week[6] == 100 * MINUTE && week[0] == 0);
    }

    static void goals() {
        final long MINUTE = 60_000L;
        check("no goal", Texts.goalText(5 * MINUTE, 0).equals("In Instagram today"));
        check("left", Texts.goalText(51 * MINUTE + 20_000, 60).equals("9 min left of your goal of 1 h"));
        check("over", Texts.goalText(70 * MINUTE, 60).equals("10 min over your goal of 1 h"));
        check("reached", Texts.goalText(60 * MINUTE + 1, 60).equals("Goal reached"));
        check("chips", Texts.shortTime(30).equals("30 min") && Texts.shortTime(90).equals("1.5 h") && Texts.shortTime(120).equals("2 h"));
    }

    /** The cellar shown where quiet chats would be. */
    static void cellar() {
        for (int resting = 0; resting < 60; resting++) {
            int[] jars = Cellar.shelves(resting, 6, 4), more = Cellar.shelves(resting, 7, 7, 4);
            check("two shelves: " + resting, more[0] + more[1] + more[2] == Math.min(resting, 18)
                    && more[0] <= 7 && more[1] <= 7 && more[2] <= 4 && more[0] >= more[1] && more[1] >= more[2]);
            check("a jar each, as long as they fit: " + resting, jars[0] + jars[1] == Math.min(resting, 10));
            check("no shelf overfull: " + resting, jars[1] >= 0 && jars[0] <= 6 && jars[1] <= 4 && jars[0] >= jars[1]);
        }
        check("the first one stands on the shelf", Cellar.shelves(1, 6, 4)[0] == 1 && Arrays.equals(Cellar.shelves(4, 7, 7, 4), new int[]{2, 1, 1}));
        check("no room", Cellar.vaultHeight(-50) == 0 && Cellar.vaultHeight(100) == 0 && Cellar.vaultHeight(167) == 0);
        int last = 0;
        for (int room = 0; room < 900; room++) {
            int height = Cellar.vaultHeight(room);
            check("fits: " + room, height == 0 || height >= 144 && height <= 540 && height <= room - 24);
            int width = Cellar.vaultWidth(height);
            check("as wide as a phone at most", width >= 264 && width <= 384);
            check("clear of the buttons in the corner: " + room, height > 380 || width == 264);
            check("grows with the room", height >= last);
            last = height;
        }
        check("all of it", last == 540 && Cellar.vaultWidth(504) == 384);
        check("said aloud", Cellar.describe(true, 48, "Focus is on").equals("48 quiet chats. Focus is on. Open your day")
                && Cellar.describe(false, 1, null).equals("1 quiet chat. Open your day")
                && Cellar.describe(true, 0, null).equals("Cellar. Open your day")
                && Cellar.describe(false, 0, null).equals("Stickers. Open your day"));
    }

    static int[] picture(int... colors) {
        int[] out = new int[576];
        for (int i = 0; i < 400; i++) out[i] = colors[i % colors.length];
        return out;
    }

    /** Which pictures are drawn in the brand's gradient. */
    static void art() {
        int yellow = 0xFFFFC24A, orange = 0xFFFF7A1A, pink = 0xFFFF0169, purple = 0xFF7638FA, white = 0xFFFFFFFF, black = 0xFF000000;
        check("still empty", Texts.isBrand(new int[576]) == null);
        check("the gradient", Texts.isBrand(picture(yellow, orange, pink, purple, white, black)));
        check("lines only", Texts.isBrand(picture(white, black)) == Boolean.FALSE);
        check("a photo of a sunset by the sea", Texts.isBrand(picture(yellow, orange, pink, 0xFF2060C0, 0xFF30A040)) == Boolean.FALSE);
        check("a red warning", Texts.isBrand(picture(0xFFED4956, white)) == Boolean.FALSE);
    }

    /** How buttons give way and spring back. */
    static void press() {
        float most = 0f, end = 1f;
        for (int i = 0; i <= 100; i++) {
            float at = Presses.spring(i / 100f);
            most = Math.max(most, at);
            if (i >= 80) end = Math.max(end, Math.abs(at - 1f) + 1f);
        }
        check("starts and ends in place", Presses.spring(0f) == 0f && Presses.spring(1f) == 1f && Presses.spring(2f) == 1f);
        check("starts gently", Presses.spring(0.01f) < 0.02f);
        check("past its end by a tenth: " + most, most > 1.07f && most < 1.12f);
        check("settled well before it ends: " + end, end < 1.003f);
        float density = 2.8125f;
        check("a chip gives way more than a card", Presses.pressedScale(170, density) < Presses.pressedScale(990, density));
        check("a small button not too much", Presses.pressedScale(60, density) == 0.88f);
        check("a wide one enough to see", Presses.pressedScale(4000, density) == 0.98f && Presses.pressedScale(990, density) < 0.98f);
        check("not laid out yet", Presses.pressedScale(0, density) == 1f);
    }

    /** Your own story stands in the middle by itself, and first in a row with others. */
    static void row() {
        check("alone", Texts.shift(0, 1, 1080, 0, 294, 0) == 393);
        check("a button on the other side", Texts.across(1080, 933, 1057) == 23 - 933 && Texts.across(1080, 23, 147) == 933 - 23);
        check("the eye says", Texts.describe(0, false).equals("No hidden stories") && Texts.describe(1, false).equals("Show 1 hidden story")
                && Texts.describe(4, false).equals("Show 4 hidden stories") && Texts.describe(4, true).equals("Hide stories"));
        check("somebody's story", Texts.shift(1, 2, 1080, 0, 768, 303) == 0 && Texts.shift(9, 4, 1080, -200, 1300, 0) == 0);
        check("a peek at the hidden ones", Texts.shift(0, 5, 1080, 0, 1300, 303) == 0);
        check("somebody's is coming", Texts.shift(1, 1, 1080, 0, 474, 303) == 0);
        check("not read yet", Texts.shift(-1, 1, 1080, 0, 474, 0) == 0 && Texts.shift(-1, 1, 1080, 0, 474, 303) == 303);
        check("between two lists", Texts.shift(0, 0, 1080, Integer.MAX_VALUE, 0, 303) == 303);
        check("wider than the row", Texts.shift(0, 1, 400, 0, 474, 0) == 0);
    }

    /** The cellar changes again while it is still on its way from one shape to the other: it goes on from where it is. */
    static void change() {
        check("from here to there", Texts.ease(0f) == 0f && Texts.ease(1f) == 1f && Texts.ease(0.5f) == 0.5f && Texts.ease(0.1f) < 0.05f);
        for (float at = 0f; at < 0.71f; at += 0.1f) {
            float way = Texts.ease(at), here = 300f + (120f - 300f) * way, from = Texts.origin(here, 500f, way);
            check("no jump at " + at, Math.abs(from + (500f - from) * way - here) < 0.05f);
        }
        check("nothing left to go", Texts.origin(80f, 90f, 1f) == 90f);
    }

    static long pack(int argb) { return (long) argb << 32; }

    /** Which of Instagram's colours give way, as Compose packs them. */
    static void colors() {
        check("the search bar turns to glass", (int) (Colors.fieldColor(pack(0xFF25282D)) >>> 56) < 0xFF);
        check("not in the light theme", Colors.fieldColor(pack(0xFFF3F5F7)) == pack(0xFFF3F5F7));
        check("not when see-through already", Colors.fieldColor(pack(0x3325282D)) == pack(0x3325282D));
        check("not a colour of another colour space", Colors.fieldColor(pack(0xFF25282D) | 1L) == (pack(0xFF25282D) | 1L));
        check("the page's own colour gives way to the one behind it", Colors.pageColor(pack(0xFF0C1014)) == 0L);
        check("a grey turns to the frost, as solid as before",
                Colors.pageColor(pack(0xFF191C1F)) == pack(0xFF111D21) && Colors.pageColor(pack(0xFF25282D)) == pack(0xFF192931));
        check("a colour does not", Colors.pageColor(pack(0xFF2456E8)) == pack(0xFF2456E8) && Colors.pageColor(pack(0xFF401010)) == pack(0xFF401010));
        check("nor a see-through one", Colors.pageColor(pack(0x800C1014)) == pack(0x800C1014));
        check("nor white", Colors.pageColor(pack(0xFFFFFFFF)) == pack(0xFFFFFFFF));
        check("a note is written on smoke", Colors.noteColor(pack(0xFF2B3036)) == pack(0xFF181F1F) && Colors.bubble(0xFF0A4A4C) == 0xFF181F1F);
        check("not in the light theme", Colors.noteColor(pack(0xFFFFFFFF)) == pack(0xFFFFFFFF) && Colors.bubble(0xFFF3F5F7) == 0xFFF3F5F7);
        check("nor what is see-through", Colors.bubble(0x802B3036) == 0x802B3036 && Colors.noteColor(pack(0xFF2B3036) | 1L) == (pack(0xFF2B3036) | 1L));
        check("a circle's grey turns as well", Colors.circleColor(pack(0xFF25282D)) == pack(0xFF192931));
        check("but not to nothing, nor its colour", Colors.circleColor(pack(0xFF0C1014)) == pack(0xFF0C1014)
                && Colors.circleColor(pack(0xFF2456E8)) == pack(0xFF2456E8) && Colors.circleColor(pack(0xFF25282D) | 1L) == (pack(0xFF25282D) | 1L));
        Config.frost = false;
        check("also with nothing rising over it", Colors.pageColor(pack(0xFF0C1014)) == 0L);
        Config.glass = false;
        check("not with the switch off", Colors.fieldColor(pack(0xFF25282D)) == pack(0xFF25282D));
    }

    public static void main(String[] args) {
        frost();
        clock();
        colors();
        goals();
        art();
        press();
        row();
        change();
        cellar();
        System.out.println("OK");
    }
}
'''

STUBS = {
    "Config.java": "package com.frostagram.extension; import java.util.*; class Config {"
                   "static Map<String, Long> stored = new HashMap<>(); static boolean glass = true, frost = true;"
                   "static boolean isFrostEnabled() { return frost; }"
                   "static boolean isGlassEnabled() { return glass; }"
                   "static long getLong(String k, long d) { return stored.getOrDefault(k, d); }"
                   "static void putLong(String k, long v) { stored.put(k, v); }"
                   "static Map<String, String> texts = new HashMap<>();"
                   "static String getString(String k, String d) { return texts.getOrDefault(k, d); }"
                   "static void putString(String k, String v) { texts.put(k, v); } }",
    "Color.java": "package android.graphics; public class Color { public static int alpha(int c) { return c >>> 24; }"
                  "public static int red(int c) { return c >> 16 & 255; } public static int green(int c) { return c >> 8 & 255; }"
                  "public static int blue(int c) { return c & 255; } }",
    # The theme's colour is test_theme.py's.
    "Tint.java": "package com.frostagram.extension; class Tint { static int themed(Tone t, int c) { return c; } static boolean isPicked(int c) { return false; } static int bubble() { return 0xFF181F1F; } }",
    "Tone.java": "package com.frostagram.extension; enum Tone { SHEET, FIELD, TAB }",
    "SystemClock.java": "package android.os; public class SystemClock { public static long elapsedRealtime() { return 0; } }",
}


class MessagesPageTests(unittest.TestCase):
    def test_rules(self):
        home = Path(os.environ.get("JAVA_HOME", "/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home"))

        def tool(name):
            for candidate in (home / "bin" / name, home / "bin" / (name + ".exe")):
                if candidate.exists():
                    return str(candidate)
            return shutil.which(name)

        with tempfile.TemporaryDirectory() as tmp:
            build = Path(tmp)
            for name in ("FrostParticles.java", "UsageClock.java"):
                (build / name).write_text((SRC / name).read_text(encoding="utf-8"), encoding="utf-8")
            # The colour rules of Glass and Frost, without the drawing around them.
            glass = (SRC / "Glass.java").read_text(encoding="utf-8")
            frost = (SRC / "Frost.java").read_text(encoding="utf-8")
            rules = [re.search(pattern, glass, re.S).group(0) for pattern in (
                r"private static final int FIELD = [^;]+;",
                r"private static final int SHEETS = [^;]+;",
                r"static int grey\(.*?\n    \}",
                r"public static int bubble\(.*?\n    \}",
                r"public static long fieldColor\(.*?\n    \}",
                r"static boolean isDark\(.*?\n    \}")] + [
                re.search(pattern, frost, re.S).group(0) for pattern in (
                    r"static final int PAGE = [^;]+;",
                    r"public static long pageColor\(.*?\n    \}",
                    r"public static long circleColor\(.*?\n    \}",
                    r"public static long noteColor\(.*?\n    \}",
                    r"static boolean isPage\(.*?\n    \}")]
            (build / "Colors.java").write_text(
                "package com.frostagram.extension; import android.graphics.Color; class Colors {\n"
                + "\n".join(rules).replace("Glass.grey(", "grey(").replace("Glass.bubble(", "bubble(") + "\n}", encoding="utf-8")
            today = (SRC / "TodaySheet.java").read_text(encoding="utf-8")
            art = (SRC / "FrostArt.java").read_text(encoding="utf-8")
            top = (SRC / "InboxTop.java").read_text(encoding="utf-8")
            fade = (SRC / "CellarFade.java").read_text(encoding="utf-8")
            texts = [re.search(pattern, source, re.S).group(0) for source, pattern in (
                (today, r"static String goalText\(.*?\n    \}"),
                (today, r"static String shortTime\(.*?\n    \}"),
                (art, r"static Boolean isBrand\(int\[\].*?\n    \}"),
                ((SRC / "StoriesTrayRow.java").read_text(encoding="utf-8"), r"static int shift\(int others.*?\n        \}"),
                (top, r"static int across\(.*?\n    \}"), (top, r"static String describe\(.*?\n    \}"),
                (fade, r"static float ease\(.*?\n    \}"), (fade, r"static float origin\(.*?\n    \}"))]
            (build / "Texts.java").write_text(
                "package com.frostagram.extension; import android.graphics.Color; class Texts {\n"
                + "\n".join(texts) + "\n}", encoding="utf-8")
            press = (SRC / "Press.java").read_text(encoding="utf-8")
            moves = [re.search(pattern, press, re.S).group(0) for pattern in (
                r"private static final float GIVE_DP = [^;]+;",
                r"private static final float LEAST = [^;]+;",
                r"static float spring\(.*?\n    \}",
                r"static float pressedScale\(.*?\n    \}")]
            (build / "Presses.java").write_text(
                "package com.frostagram.extension; class Presses {\n" + "\n".join(moves) + "\n}", encoding="utf-8")
            scene = (SRC / "CellarScene.java").read_text(encoding="utf-8")
            rooms = [re.search(pattern, scene, re.S).group(0) for pattern in (
                r"private static final int NARROW_DP = [^;]+;",
                r"private static final int WIDER_FROM_DP = [^;]+;",
                r"static int vaultWidth\(.*?\n    \}",
                r"static String describe\(.*?\n    \}",
                r"static int vaultHeight\(.*?\n    \}",
                r"static int\[\] shelves\(.*?\n    \}")]
            (build / "Cellar.java").write_text(
                "package com.frostagram.extension; class Cellar {\n" + "\n".join(rooms) + "\n}", encoding="utf-8")
            (build / "Harness.java").write_text(HARNESS, encoding="utf-8")
            for name, text in STUBS.items():
                (build / name).write_text(text, encoding="utf-8")
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(build), *map(str, build.glob("*.java"))],
                           check=True)
            result = subprocess.run([tool("java"), "-cp", str(build), "com.frostagram.extension.Harness"],
                                    text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "OK")


if __name__ == "__main__":
    unittest.main()
