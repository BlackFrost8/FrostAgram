#!/usr/bin/env python3
"""Exercise how a new installation is set up, and that one with settings keeps them, on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

PREFS = r'''
package android.content;
import java.util.*;
public class SharedPreferences {
    public final Map<String, Object> all = new TreeMap<>();
    public Map<String, ?> getAll() { return all; }
    public boolean getBoolean(String key, boolean other) { return (Boolean) all.getOrDefault(key, (Object) other); }
    public int getInt(String key, int other) { return (Integer) all.getOrDefault(key, (Object) other); }
    public Editor edit() { return new Editor(); }
    public class Editor {
        private final Map<String, Object> next = new TreeMap<>(all);
        public Editor putBoolean(String key, boolean value) { next.put(key, value); return this; }
        public Editor putString(String key, String value) { next.put(key, value); return this; }
        public Editor putLong(String key, long value) { next.put(key, value); return this; }
        public Editor putInt(String key, int value) { next.put(key, value); return this; }
        public Editor remove(String key) { next.remove(key); return this; }
        public void apply() { all.clear(); all.putAll(next); }
    }
}
'''

HARNESS = r'''
package com.frostagram.extension;
import android.content.SharedPreferences;
import java.util.*;
public class Harness {
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static void settle(SharedPreferences prefs) { Config.sDefaultsSettled = false; Config.settleDefaults(prefs); }

    public static void main(String[] args) {
        // Whoever comes first: the theme, which asks for it alone, or any other setting.
        SharedPreferences byTheme = new SharedPreferences(), fresh = new SharedPreferences();
        FirstRun.settle(byTheme);
        settle(byTheme);
        settle(fresh);
        check("the same either way", fresh.all.equals(byTheme.all));
        check("Cold Cellar", fresh.getBoolean("quoicouview_mode", false) && fresh.getBoolean("quiet_everyone", false));
        check("no day card", !fresh.getBoolean("day_card", true));
        // It is next to the real Instagram, and the two are not to look the same.
        check("its own icon", !fresh.all.containsKey("instagram_icon"));
        check("opens on Messages", "direct".equals(fresh.all.get("landing_page")));
        check("nothing old is left behind", !fresh.all.containsKey("block_reels") && !fresh.all.containsKey("hardcore_mode"));
        // Nobody begins with somebody else's people, pictures, hours or guides already seen.
        for (String key : fresh.all.keySet()) for (String personal : new String[]{"quiet_chats", "quiet_seen", "jars", "stickers", "stories_nothing",
                "usage", "presets", "focus_times", "timer", "goal", "onboarding", "tutorial", "intro", "update", "last_seen"}) check("took " + key, !key.startsWith(personal) && !key.contains(personal));

        // The colours are read back as they were written down.
        Preset look = FirstRun.look();
        check("its colours", look.color == (int) ((Long) fresh.all.get("theme_color")).longValue() && look.vivid == fresh.getBoolean("theme_vivid", false)
                && Arrays.equals(look.own(), Tone.read((String) fresh.all.get("theme_tones"))));
        int own = 0;
        for (int one : look.own()) if (one != 0) own++;
        check("none of them is unknown", own == 5);

        // Only once: what is changed afterwards stays.
        fresh.edit().putBoolean("quoicouview_mode", false).remove("day_card").apply();
        Map<String, Object> changed = new TreeMap<>(fresh.all);
        settle(fresh);
        check("changed again", fresh.all.equals(changed));

        // An update: every version before wrote down at least which defaults it has.
        SharedPreferences updated = new SharedPreferences();
        updated.edit().putInt("defaults_version", 3).apply();
        settle(updated);
        FirstRun.settle(updated);
        check("an update changed " + updated.all.keySet(), updated.all.size() == 1);
    }
}
'''

# Just enough of Android to run the layer that moves the cellar: a frame is drawn whenever one was asked for.
ANDROID = {
    "android/animation/ValueAnimator.java": "public class ValueAnimator { public static boolean areAnimatorsEnabled() { return true; } }",
    "android/content/Context.java": "public class Context {}",
    "android/graphics/Canvas.java": "public class Canvas { public int saveLayer(RectF a, Paint p) { return 0; } public int saveLayerAlpha(RectF a, int alpha) { return 0; }"
                                    "public int save() { return 0; } public void restore() {} public void restoreToCount(int n) {} public void translate(float x, float y) {} }",
    "android/graphics/Paint.java": "public class Paint { public void setXfermode(PorterDuffXfermode m) {} public void setAlpha(int a) {} }",
    "android/graphics/PorterDuff.java": "public class PorterDuff { public enum Mode { ADD } }",
    "android/graphics/PorterDuffXfermode.java": "public class PorterDuffXfermode { public PorterDuffXfermode(PorterDuff.Mode m) {} }",
    "android/graphics/RectF.java": "public class RectF { public float left, top, right, bottom; public void set(float l, float t, float r, float b) { left = l; top = t; right = r; bottom = b; }"
                                   "public float width() { return right - left; } public float height() { return bottom - top; } }",
    "android/view/ViewGroup.java": "public class ViewGroup extends View { public ViewGroup(android.content.Context c) { super(c); }"
                                   "public static class LayoutParams { public static final int MATCH_PARENT = -1; public int width, height; } }",
    "android/widget/FrameLayout.java": "public class FrameLayout extends android.view.ViewGroup { public FrameLayout(android.content.Context c) { super(c); }"
                                       "public static class LayoutParams extends android.view.ViewGroup.LayoutParams { public LayoutParams(int w, int h) {} } }",
    "android/view/View.java": r'''
import java.util.*;
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static long time = 1000;
    public static final List<Runnable> posted = new ArrayList<>();
    public boolean asked;
    public Object parent;
    public float y;
    private int visibility;
    public final ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams();
    public View(android.content.Context c) {}
    public void setVisibility(int v) { visibility = v; }
    public int getVisibility() { return visibility; }
    public void setImportantForAccessibility(int i) {}
    public void invalidate() { asked = true; }
    public void postInvalidateOnAnimation() { asked = true; }
    public void postInvalidateDelayed(long ms) { asked = true; }
    public boolean post(Runnable r) { return posted.add(r); }
    public int getWidth() { return 1080; }
    public float getAlpha() { return 1f; }
    public float getX() { return 0f; }
    public float getTranslationY() { return y; }
    public ViewGroup.LayoutParams getLayoutParams() { return lp; }
    public Object getParent() { return parent; }
    public boolean isShown() { return visibility == VISIBLE; }
    public boolean hasWindowFocus() { return true; }
    public long getDrawingTime() { return time; }
    protected void onDraw(android.graphics.Canvas c) {}
    public void frame(android.graphics.Canvas c) { asked = false; if (visibility == VISIBLE) onDraw(c); }
}''',
}

CELLAR = r'''
package com.frostagram.extension;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import java.util.*;
class CellarArt { int drawn; boolean sways() { return false; } void draw(Canvas c, float now, float wide, float high) { drawn++; } }
class QuietFlight { static boolean isWaiting() { return false; } }
class PhoneMotion { static void keep(View v) {} }
/** What CellarScene does with the layer. */
class CellarScene extends View {
    CellarArt art = new CellarArt();
    CellarGlide glide;
    CellarScene(Context c) { super(c); }
    CellarArt art() { return art; }
    boolean isSettled() { return true; }
    static float time(long at) { return at / 1000f; }
    @Override protected void onDraw(Canvas c) { if (!glide.isDrawing()) art.draw(c, 0f, 0f, 0f); }
}
public class Lanterns {
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static final Canvas CANVAS = new Canvas();

    /** One frame: what was posted, then whatever asked to be drawn. */
    static void frame(View... all) {
        View.time += 16;
        List<Runnable> now = new ArrayList<>(View.posted);
        View.posted.clear();
        for (Runnable one : now) one.run();
        for (View one : all) if (one.asked) one.frame(CANVAS);
    }

    public static void main(String[] args) {
        Context context = new Context();
        CellarScene scene = new CellarScene(context);
        CellarGlide glide = new CellarGlide(context, scene);
        scene.glide = glide;
        scene.lp.height = 1500;
        glide.parent = new ViewGroup(context);
        check("out of sight at first", glide.getVisibility() == View.INVISIBLE && !glide.isDrawing());

        // The jars come back, and the cellar stays where it is.
        CellarArt was = scene.art;
        glide.turn(was);
        scene.art = new CellarArt();
        check("fades", glide.isDrawing());
        for (int i = 0; i < 60; i++) frame(scene, glide);
        check("both were seen on the way", was.drawn > 0 && scene.art.drawn > 0);
        check("two cellars, and two lanterns", glide.getVisibility() == View.INVISIBLE && !glide.isDrawing());
        int drawn = scene.art.drawn;
        scene.invalidate();
        frame(scene, glide);
        check("the scene draws it again", scene.art.drawn == drawn + 1);

        // At no frame are there two of it, or none, also when it moves, or changes and moves.
        for (int way = 0; way < 3; way++) {
            if (way != 1) {
                glide.turn(scene.art);
                scene.art = new CellarArt();
            }
            if (way != 0) {
                glide.head(scene.y, 1500, scene.y += 100, 1500);
            }
            for (int i = 0; i < 90; i++) {
                frame(scene, glide);
                check("who draws it", glide.isDrawing() == (glide.getVisibility() == View.VISIBLE));
            }
            check("still there " + way, glide.getVisibility() == View.INVISIBLE);
        }
    }
}
'''


def tool(name):
    java_home = os.environ.get("JAVA_HOME")
    return str(Path(java_home, "bin", name)) if java_home else shutil.which(name)


def run(folder, main):
    files = [str(path) for path in Path(folder).rglob("*.java")]
    subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(folder), *files], check=True)
    subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension." + main], check=True)


class FirstRunTests(unittest.TestCase):
    def test_new_and_updated(self):
        config = (SRC / "Config.java").read_text(encoding="utf-8")
        parts = [re.search(pattern, config, re.S).group(0) for pattern in (
            r"private static final String DEFAULTS_KEY = [^;]+;",
            r"private static synchronized void settleDefaults\(.*?\n    \}")]
        colors = (SRC / "FrostColors.java").read_text(encoding="utf-8")
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            for name in ("FirstRun.java", "Preset.java", "Tone.java", "Shade.java"):
                (folder / name).write_text((SRC / name).read_text(encoding="utf-8"), encoding="utf-8")
            (folder / "FrostColors.java").write_text("package com.frostagram.extension; class FrostColors { "
                + " ".join(re.findall(r"static final int CLOSE_FRIENDS_\w+ = 0x\w+;", colors)) + " }", encoding="utf-8")
            (folder / "Config.java").write_text(
                "package com.frostagram.extension; import android.content.SharedPreferences; class Config {\n"
                "static boolean sDefaultsSettled;\n" + "\n".join(parts).replace("private static", "static") + "\n}", encoding="utf-8")
            (folder / "SharedPreferences.java").write_text(PREFS, encoding="utf-8")
            (folder / "Harness.java").write_text(HARNESS, encoding="utf-8")
            run(folder, "Harness")

    def test_one_lantern(self):
        """Whatever changed in the cellar, in the end only the scene draws it."""
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            for name, text in ANDROID.items():
                path = folder / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("package " + ".".join(name.split("/")[:-1]) + ";\n" + text, encoding="utf-8")
            (folder / "CellarGlide.java").write_text((SRC / "CellarGlide.java").read_text(encoding="utf-8"), encoding="utf-8")
            (folder / "Lanterns.java").write_text(CELLAR, encoding="utf-8")
            run(folder, "Lanterns")


if __name__ == "__main__":
    unittest.main()
