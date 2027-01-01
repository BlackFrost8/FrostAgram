#!/usr/bin/env python3
"""Exercise when reels are there, and what becomes of their old switches, on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
CONFIG = ROOT / "extensions/extension/src/main/java/com/frostagram/extension/Config.java"

HARNESS = r'''
package com.frostagram.extension;
import java.util.*;
class SharedPreferences {
    final Map<String, Object> all = new TreeMap<>();
    SharedPreferences(Object... pairs) { for (int i = 0; i < pairs.length; i += 2) all.put((String) pairs[i], pairs[i + 1]); }
    Map<String, ?> getAll() { return all; }
    boolean getBoolean(String key, boolean other) { return (Boolean) all.getOrDefault(key, (Object) other); }
    int getInt(String key, int other) { return (Integer) all.getOrDefault(key, (Object) other); }
    Editor edit() { return new Editor(); }
    class Editor {
        Editor putBoolean(String key, boolean value) { all.put(key, value); return this; }
        Editor putInt(String key, int value) { all.put(key, value); return this; }
        Editor remove(String key) { all.remove(key); return this; }
        void apply() {}
    }
}
// What a new installation starts with is test_first_run.py's.
class FirstRun { static void settle(SharedPreferences prefs) {} }
class Timer { static Set<String> open = new HashSet<>(); static boolean unlocks(String key) { return open.contains(key); } }
public class Harness {
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static SharedPreferences settled(Object... stored) {
        SharedPreferences prefs = new SharedPreferences(stored);
        Config.sDefaultsSettled = false;
        Config.settleDefaults(prefs);
        check("old switches stay", !prefs.all.containsKey("nav_show_reels") && !prefs.all.containsKey("timer_unlock_block_reels"));
        return prefs;
    }
    static boolean reels(Object... stored) {
        Config.stored = settled(stored);
        check("the icon and the content agree", Config.isNavTabShown("nav_show_reels") != Config.isReelsBlocked());
        return !Config.isReelsBlocked();
    }
    public static void main(String[] args) {
        // Home on brings them along, whatever was set for them before.
        check("with Home", reels("block_feed", false));
        check("with Home, once hidden", reels("block_feed", false, "block_reels", true, "nav_show_reels", false, "defaults_version", 2));
        // And they go with it: its feed, its icon, or all of it in Cold Cellar.
        check("feed hidden", !reels("block_feed", true, "block_reels", false, "nav_show_reels", true, "defaults_version", 2));
        check("a new installation", !reels());
        check("icon hidden", !reels("block_feed", false, "nav_show_home", false));
        check("Cold Cellar", !reels("block_feed", false, "quoicouview_mode", true));
        // While the timer has the feed open, they are open.
        Timer.open.add("block_feed");
        check("unlocked", reels("block_feed", true));
        Timer.open.clear();
        // The permanent lock keeps its promise.
        Object[] locked = {"block_feed", false, "hardcore_mode", true, "block_reels", true, "nav_show_reels", true, "defaults_version", 2};
        check("locked", !reels(locked));
        check("locked with only the icon hidden", !reels("block_feed", false, "hardcore_mode", true, "defaults_version", 2));
        check("locked with reels shown", reels("block_feed", false, "hardcore_mode", true, "block_reels", false, "nav_show_reels", true, "defaults_version", 2));
        // Only once.
        check("twice", settled("block_reels", true, "defaults_version", 3).all.containsKey("block_reels"));
    }
}
'''


class ReelsRuleTests(unittest.TestCase):
    def test_reels_follow_home(self):
        java_home = os.environ.get("JAVA_HOME")
        tool = lambda name: str(Path(java_home, "bin", name)) if java_home else shutil.which(name)
        text = CONFIG.read_text(encoding="utf-8")
        parts = [re.search(pattern, text, re.S).group(0) for pattern in (
            r"private static final String DEFAULTS_KEY = [^;]+;",
            r"private static final java\.util\.Map<String, String> SURFACE_DEFAULTS.*?\n    \}",
            r"private static synchronized void settleDefaults\(.*?\n    \}",
            r"public static boolean storedBlocked\(.*?\n    \}",
            r"private static boolean effective\(.*?\n    \}",
            r"public static boolean isHardcoreMode\(.*?\n    \}",
            r"public static boolean isFeedBlocked\([^\n]+",
            r"public static boolean isReelsBlocked\(.*?\n    \}",
            r"public static boolean isHomeTabShown\(.*?\n    \}",
            r"public static boolean isQuoicouviewEnabled\(.*?\n    \}",
            r"public static boolean isQuoicouviewAvailable\(.*?\n    \}",
            r"private static final String\[\] NAV_KEYS = [^;]+;",
            r"public static boolean isNavTabShown\(.*?\n    \}")]
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "Config.java").write_text(
                "package com.frostagram.extension; class Config {\n"
                "static SharedPreferences stored; static boolean sDefaultsSettled;\n"
                "static SharedPreferences prefs() { return stored; }\n"
                "static boolean getBlocked(String key, boolean other) { return stored.getBoolean(key, other); }\n"
                + "\n".join(parts).replace("private static", "static") + "\n}", encoding="utf-8")
            (folder / "Harness.java").write_text(HARNESS, encoding="utf-8")
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(folder), *map(str, folder.glob("*.java"))], check=True)
            subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension.Harness"], check=True)


if __name__ == "__main__":
    unittest.main()
