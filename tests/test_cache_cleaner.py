#!/usr/bin/env python3
"""Run the shipped clean-up on a copy of the app's folders; no SDK needed."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

HARNESS = r'''
package com.frostagram.extension;
import java.lang.reflect.*;
public class Harness {
    public static void main(String[] args) throws Exception {
        android.content.Context.root = new java.io.File(args[0]);
        Constructor<CacheCleaner> make = CacheCleaner.class.getDeclaredConstructor(android.content.Context.class);
        make.setAccessible(true);
        try { make.newInstance(new android.content.Context()).run(); } catch (android.os.Process.Killed end) { System.out.println("OK"); }
    }
}
'''

STUBS = {
    "Context.java": "package android.content; import java.io.File; public class Context { public static File root;"
                    "public static final String ACTIVITY_SERVICE = \"activity\";"
                    "public File getCacheDir() { return new File(root, \"cache\"); }"
                    "public File getCodeCacheDir() { return new File(root, \"code_cache\"); }"
                    "public File getExternalCacheDir() { return new File(root, \"external\"); }"
                    "public File getFilesDir() { return new File(root, \"files\"); }"
                    "public File getDatabasePath(String n) { return new File(root, \"databases/\" + n); }"
                    "public Object getSystemService(String n) { return null; } public String getPackageName() { return \"app\"; }"
                    "public void startActivity(Intent i) { throw new RuntimeException(); } }",
    "Intent.java": "package android.content; public class Intent { }",
    "Process.java": "package android.os; public class Process { public static class Killed extends RuntimeException { }"
                    "public static int myPid() { return 1; } public static void killProcess(int pid) { throw new Killed(); } }",
    "Toast.java": "package android.widget; public class Toast { public static final int LENGTH_SHORT = 0;"
                  "public static Toast makeText(android.content.Context c, CharSequence t, int d) { return new Toast(); } public void show() { } }",
    "ActivityManager.java": "package android.app; import java.util.*; public class ActivityManager {"
                            "public static class RunningAppProcessInfo { public String processName; public int pid; }"
                            "public void killBackgroundProcesses(String p) { } public List<RunningAppProcessInfo> getRunningAppProcesses() { return null; } }",
    "RestartActivity.java": "package com.frostagram.extension; class RestartActivity {"
                            "static android.content.Intent intentFor(android.content.Context c, int pid) { return null; } }",
}

# What Instagram still has to tell its server, the login, and posts that are not finished.
KEPT = ["cache/pending_reel_seen_states_123", "cache/pending_reel_tray_seen_states", "cache/pending_reel_quiz_responses",
        "files/pending_reel_seen_states/123", "files/user_session/token", "databases/direct.db",
        "files/clips_draft_asset/1.mp4", "files/feed_canvas_draft/1", "files/media/drafts/1.jpg", "databases/clips_drafts.db"]
WIPED = ["cache/images/1.jpg", "cache/http", "code_cache/x", "external/video.mp4", "files/videocache/1",
         "files/ig_pando_response_cache/1", "databases/clips_1.db", "databases/delivery_media_room_db-wal"]


class CacheCleanerTests(unittest.TestCase):
    def test_keeps_what_is_not_sent_or_finished(self):
        home = Path(os.environ.get("JAVA_HOME", "/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home"))

        def tool(name):
            for candidate in (home / "bin" / name, home / "bin" / (name + ".exe")):
                if candidate.exists():
                    return str(candidate)
            return shutil.which(name)

        with tempfile.TemporaryDirectory() as tmp:
            build, app = Path(tmp) / "build", Path(tmp) / "app"
            build.mkdir()
            for name in KEPT + WIPED:
                (app / name).parent.mkdir(parents=True, exist_ok=True)
                (app / name).write_text("x")
            shutil.copy(SRC / "CacheCleaner.java", build)
            (build / "Harness.java").write_text(HARNESS, encoding="utf-8")
            for name, text in STUBS.items():
                (build / name).write_text(text, encoding="utf-8")
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(build), *map(str, build.glob("*.java"))],
                           check=True)
            result = subprocess.run([tool("java"), "-cp", str(build), "com.frostagram.extension.Harness", str(app)],
                                    text=True, capture_output=True)
            self.assertEqual(result.stdout.strip(), "OK", result.stderr)
            self.assertEqual([n for n in KEPT if not (app / n).exists()], [])
            self.assertEqual([n for n in WIPED if (app / n).exists()], [])


if __name__ == "__main__":
    unittest.main()
