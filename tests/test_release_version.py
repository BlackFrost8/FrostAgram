#!/usr/bin/env python3
"""Check how a newer release is recognised, and what is read from GitHub's answer about it."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'extensions/extension/src/main/java/com/frostagram/extension'

# As GitHub answers, without what nobody reads: the uploader is an object inside the asset.
JSON = (
    '{"url":"https://api.github.com/repos/o/r/releases/1","author":{"login":"o","id":1},"tag_name":"v1.10","name":"FrostAgram 1.10",'
    '"assets":[{"url":"x","id":2,"name":"notes.txt","uploader":{"login":"o","id":1},"size":12,'
    '"browser_download_url":"https://github.com/o/r/releases/download/v1.10/notes.txt"},'
    '{"url":"y","id":3,"name":"FrostAgram.apk","uploader":{"login":"o","id":1},"content_type":"z","size":382928216,"digest":"sha256:1",'
    '"browser_download_url":"https://github.com/o/r/releases/download/v1.10/FrostAgram.apk"}],'
    r'"body":"## New\r\n\r\n- A \"lantern\" \u2013 yours"}'
)

METHODS = ('static String extractReleaseBody', 'private static String extractTagName', 'private static String stringField',
           'static String extractApkUrl', 'private static int apkAt', 'static long extractApkSize',
           'static String normalize', 'static boolean isNewer', 'private static int parse')

HARNESS = r'''public class Harness {
%s
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    public static void main(String[] args) throws Exception {
        String json = java.nio.file.Files.readString(java.nio.file.Path.of(args[0])), version = args[1], tag = normalize(extractTagName(json));
        check("tag " + tag, tag.equals("1.10"));
        check("newer", isNewer(tag, "1.9") && isNewer("1.1", "1.0") && isNewer("2.0", "1.9.5") && isNewer("1.1.1", "1.1"));
        check("not newer", !isNewer("1.1", "1.1") && !isNewer("1.1", "1.1.0") && !isNewer("1.0", "1.1") && !isNewer("1.9", tag));
        // The tag this very version is released under must not be offered to it.
        check("itself", !isNewer(normalize("v" + version), version));
        check("notes", "## New\n\n- A \"lantern\" \u2013 yours".equals(extractReleaseBody(json)));
        check("url " + extractApkUrl(json), extractApkUrl(json).endsWith("/v1.10/FrostAgram.apk"));
        check("size " + extractApkSize(json), extractApkSize(json) == 382928216L);
        check("size after a space", extractApkSize(json.replace("\"size\":", "\"size\": ")) == 382928216L);
        String none = json.replace(".apk\"", ".zip\"");
        check("no APK", extractApkUrl(none) == null && extractApkSize(none) == -1 && extractApkUrl("") == null && extractApkUrl(null) == null);
        System.out.println("Releases: newer ones, their notes and their APK OK");
    }
}
'''


# A server that drops the line now and then, and starts over once.
BROKEN = r'''import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
public class Broken {
    static class Release { String apkUrl; long size; }
    static final String USER_AGENT = "test";
    static final Release release = new Release();
    static volatile boolean cancelled;
    static long shown;
    static void setProgress(long done, long total) {
        if (done < 0 || total != release.size || done > total) throw new AssertionError(done + "/" + total);
        shown = done;
    }
%s
    public static void main(String[] args) throws Exception {
        byte[] apk = new byte[3_000_000];
        new Random(1).nextBytes(apk);
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        ServerSocket server = new ServerSocket(0, 9, InetAddress.getLoopbackAddress());
        Thread serves = new Thread(() -> {
            try {
                while (true) try (Socket one = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(one.getInputStream()));
                    int from = 0;
                    for (String line; (line = in.readLine()) != null && !line.isEmpty(); )
                        if (line.toLowerCase().startsWith("range: bytes=")) from = Integer.parseInt(line.substring(13, line.length() - 1));
                    asked.add("" + from);
                    int at = asked.size();
                    // The third time it does not do parts.
                    if (at == 3) from = 0;
                    OutputStream out = one.getOutputStream();
                    out.write(("HTTP/1.1 " + (from > 0 ? "206 Partial Content" : "200 OK") + "\r\nContent-Length: " + (apk.length - from) + "\r\n\r\n").getBytes());
                    out.write(apk, from, at < 5 ? Math.min(700_000, apk.length - from) : apk.length - from);
                    out.flush();
                }
            } catch (IOException e) { }
        });
        serves.setDaemon(true);
        serves.start();
        release.apkUrl = "http://127.0.0.1:" + server.getLocalPort() + "/FrostAgram.apk";
        release.size = apk.length;
        File dest = new File(args[0]);
        int tries = 0;
        while (true) {
            tries++;
            try { downloadRest(dest); break; } catch (IOException e) { if (tries > 9) throw e; }
        }
        if (tries != 5 || shown != apk.length) throw new AssertionError(tries + " tries, " + shown + " shown, asked for " + asked);
        if (!Arrays.equals(apk, Files.readAllBytes(dest.toPath()))) throw new AssertionError("other bytes, asked for " + asked);
        System.out.println("Download: goes on where it broke off OK");
    }
}
'''


SETTINGS = r'''import java.util.*;
public class Stored {
    /** As Android's: another kind than the one that is asked for ends in an exception. */
    static class SharedPreferences {
        final Map<String, Object> all = new HashMap<>();
        boolean getBoolean(String key, boolean def) { return all.containsKey(key) ? (Boolean) all.get(key) : def; }
        String getString(String key, String def) { return all.containsKey(key) ? (String) all.get(key) : def; }
        long getLong(String key, long def) { return all.containsKey(key) ? (Long) all.get(key) : def; }
    }
    static final SharedPreferences STORE = new SharedPreferences();
    static SharedPreferences prefs() { return STORE; }
METHODS
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    public static void main(String[] args) {
        STORE.all.put("on", true);
        STORE.all.put("on as text", "true");
        STORE.all.put("off as text", "false");
        STORE.all.put("number", 7L);
        check("switch", getBlocked("on", false) && getBlocked("missing", true) && !getBlocked("missing", false));
        check("switch kept as text", getBlocked("on as text", false) && !getBlocked("off as text", true));
        check("switch kept as a number", getBlocked("number", true) && !getBlocked("number", false));
        check("text", getString("on", "x").equals("x") && getString("number", null) == null && getString("on as text", "").equals("true"));
        check("number", getLong("on", 3) == 3 && getLong("number", 3) == 7);
        System.out.println("Settings: one of another kind stops nothing OK");
    }
}
'''


def constant(name, text):
    return re.search(name + r' = ("[^;]*?")[;,]', text).group(1)


def tool(name):
    home = Path(os.environ.get('JAVA_HOME', '/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home'))
    return next((str(p) for p in (home / 'bin' / name, home / 'bin' / (name + '.exe')) if p.exists()), None) or shutil.which(name)


class ReleaseVersionTests(unittest.TestCase):
    def test_newer_release_and_its_apk(self):
        updater = (SOURCE / 'UpdateChecker.java').read_text(encoding='utf-8')
        parts = ['    private static final String ASSET_URL = %s;' % constant('ASSET_URL', updater)]
        for signature in METHODS:
            match = re.search(r'    ' + re.escape(signature) + r'\(.*?\n    }', updater, re.S)
            self.assertIsNotNone(match, signature)
            parts.append(match.group(0))
        project = (SOURCE / 'Project.java').read_text(encoding='utf-8')
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / 'Harness.java'
            source.write_text(HARNESS % '\n'.join(parts), encoding='utf-8')
            subprocess.run([tool('javac'), '-encoding', 'UTF-8', '-d', directory, str(source)], check=True)
            # In a file: a command line on Windows does not keep the quotes.
            (Path(directory) / 'latest.json').write_text(JSON, encoding='utf-8')
            subprocess.run([tool('java'), '-cp', directory, 'Harness', str(Path(directory) / 'latest.json'),
                            constant('VERSION', project).strip('"')], check=True)

    def test_download_goes_on_where_it_broke_off(self):
        updater = (SOURCE / 'UpdateChecker.java').read_text(encoding='utf-8')
        method = re.search(r'        private void downloadRest\(.*?\n        }\n', updater, re.S).group(0).replace('private void', 'static void')
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / 'Broken.java').write_text(BROKEN.replace('%s', method), encoding='utf-8')
            subprocess.run([tool('javac'), '-encoding', 'UTF-8', '-d', directory, str(Path(directory) / 'Broken.java')], check=True)
            subprocess.run([tool('java'), '-cp', directory, 'Broken', str(Path(directory) / 'update.apk')], check=True, timeout=60)

    def test_a_setting_of_another_kind_stops_nothing(self):
        config = (SOURCE / 'Config.java').read_text(encoding='utf-8')
        methods = [re.search(r'    (?:public )?static ' + start + r'\(String key, .*?\n    }\n', config, re.S).group(0)
                   for start in ('boolean getBlocked', 'long getLong', 'String getString')]
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / 'Stored.java').write_text(SETTINGS.replace('METHODS', '\n'.join(methods)), encoding='utf-8')
            subprocess.run([tool('javac'), '-encoding', 'UTF-8', '-d', directory, str(Path(directory) / 'Stored.java')], check=True)
            subprocess.run([tool('java'), '-cp', directory, 'Stored'], check=True)

    def test_version_is_the_same_everywhere(self):
        version = constant('VERSION', (SOURCE / 'Project.java').read_text(encoding='utf-8')).strip('"')
        gradle = re.search(r'^version = (\S+)$', (ROOT / 'gradle.properties').read_text(encoding='utf-8'), re.M).group(1)
        # What is still to come is on top of it until the next version.
        changes = re.search(r'^## (?!Unreleased)(\S+)', (ROOT / 'CHANGELOG.md').read_text(encoding='utf-8'), re.M).group(1)
        self.assertEqual((version + '.0', version), (gradle, changes))


if __name__ == '__main__':
    unittest.main()
