#!/usr/bin/env python3
"""Exercise the shipped Java filter against Python's JSON parser; no SDK needed."""
import base64
import copy
import json
import os
from pathlib import Path
import random
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
CONTENT = set("feed_items items items_with_ads tray reels reels_media medias media sections sectional_items users "
              "suggested_users suggestions suggested_accounts ranked_items results ads ad_items edges blend_items ad_media_items netego_media_items".split())
PAGING = set("more_available has_more has_next_page is_more_available more_available_ad_media".split())

HARNESS = r'''
package com.frostagram.extension;
import java.io.*;
import java.net.URI;
import java.nio.*;
import java.util.*;
public class Harness {
    static class Request { URI uri; Request(String url) { uri = URI.create(url); } }
    static class Response { int status; Response(int value) { status = value; } }
    static byte[] data(String text) throws Exception { return text.getBytes("UTF-8"); }
    public static void main(String[] args) throws Exception {
        if (args.length > 0) { lifecycle(); return; }
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = reader.readLine()) != null) {
            String[] parts = line.split(" ", 2);
            int size = Integer.parseInt(parts[0]);
            byte[] bytes = Base64.getDecoder().decode(parts[1]);
            JsonContentFilter filter = new JsonContentFilter();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int offset = 0; offset < bytes.length; offset += size) {
                int length = Math.min(size, bytes.length - offset);
                ByteBuffer chunk = ByteBuffer.allocateDirect(length + 4);
                chunk.position(2); chunk.put(bytes, offset, length); chunk.flip(); chunk.position(2);
                ByteBuffer source = chunk.asReadOnlyBuffer();
                int position = source.position(), limit = source.limit();
                ByteBuffer result = filter.filter(source);
                if (source.position() != position || source.limit() != limit) throw new AssertionError("source changed");
                while (result.hasRemaining()) out.write(result.get());
            }
            System.out.println(Base64.getEncoder().encodeToString(out.toByteArray()));
        }
    }
    /** A group of people as the inbox gets them. */
    public static class Group { final String name; Group(String name) { this.name = name; } public String getName() { return name; } }
    static String activity(String body, int size) throws Exception {
        Object dispatcher = new Object();
        Request request = new Request("https://i.instagram.com/api/v1/news/inbox/?mark_as_seen=false");
        ResponseFilter.onResponse(dispatcher, new Response(200), request);
        byte[] bytes = data(body);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int offset = 0; offset < bytes.length; offset += size) {
            ByteBuffer part = ResponseFilter.onBody(dispatcher, request,
                    ByteBuffer.wrap(bytes, offset, Math.min(size, bytes.length - offset)).slice());
            while (part.hasRemaining()) out.write(part.get());
        }
        ResponseFilter.onComplete(dispatcher);
        return out.toString("UTF-8");
    }
    /** Accounts to follow (back): on the activity page and under the chats. */
    static void follows() throws Exception {
        String news = "{\"new_stories\":[{\"args\":{\"aymf\":{\"kept\":1}}}],\"items\":[1],\"more_available\":true,\"next_max_id\":\"5\",";
        String body = news + "\"aymf\":{\"items\":[{\"user\":\"}]\"}]},\"text_post_app_aysf\":{\"a\":[]},\"friend_request_stories\":[2]}";
        for (int size : new int[]{1, 7, 4096}) {
            String result = activity(body, size);
            if (!result.equals(news + "\"aymf\":null,\"text_post_app_aysf\":null,\"friend_request_stories\":[2]}")) throw new AssertionError(result);
        }
        if (Block.hidesResponse(URI.create("https://i.instagram.com/api/v1/business/branded_content/news/inbox/"))) throw new AssertionError("another inbox");
        List<?> back = Arrays.asList(new Group("people_who_follow_you")), requests = Arrays.asList(new Group("pending_follow_requests"));
        if (Block.filterInboxPeople(back) != null) throw new AssertionError("follow back");
        if (Block.filterInboxPeople(Arrays.asList(new Group("suggested_accounts_to_follow"), new Group("pending_follow_requests"))) != null) throw new AssertionError("only the first group counts");
        if (Block.filterInboxPeople(requests) != requests) throw new AssertionError("requests are no suggestion");
        if (Block.filterInboxPeople(Arrays.asList("odd")) != null || Block.filterInboxPeople(new ArrayList<>()) != null || Block.filterInboxPeople(null) != null) throw new AssertionError("odd groups");
        Config.block = false;
        if (Block.filterInboxPeople(back) != back || !activity(body, 9).equals(body)) throw new AssertionError("suggestions allowed");
        Config.block = true;
    }
    /** One feed unit as its parser goes through it: the type, then what its media says of itself. */
    static boolean kept(String unit, String product) {
        if (!unit.equals(Block.replaceFeedItemType(unit))) return false;
        Block.onProductType(product);
        Object media = new Object();
        return Block.filterFeedMedia(media) == media;
    }
    static void reels() {
        String api = "https://i.instagram.com/api/v1/clips/";
        String[] pages = {"home/", "homecoming/", "homecoming/stream/", "discover/", "discover/stream/", "discover/social/",
            "connected/", "media_notes/", "get_blend_medias/", "clips_from_suggested_users/", "breaking_creators_clips/"};
        String[] asked = {"items/", "item/", "user/", "music/", "effect/", "direct_thread_clips/", "drafts/", "autoplay_configs/",
            "write_seen_state/", "mashup/attribution_feed/"};
        Config.only = "Reels";
        for (String page : pages) if (!Block.hidesResponse(URI.create(api + page))) throw new AssertionError("Reels page " + page);
        for (String page : asked) if (Block.hidesResponse(URI.create(api + page))) throw new AssertionError("asked for " + page);
        if (kept("media_or_ad", "clips") || kept("explore_story", "clips") || kept("clips_netego", "clips"))
            throw new AssertionError("reels in the feed");
        // The unit after a reel starts afresh, and one without media says nothing.
        if (!kept("media_or_ad", "feed") || !kept("media_or_ad", null) || !kept("explore_story", "carousel_container"))
            throw new AssertionError("posts go with the reels");
        Config.home = false;
        if (!kept("media_or_ad", "clips") || !kept("explore_story", "clips")) throw new AssertionError("a feed nobody sees stays full");
        Config.home = true;
        if (Block.storedReels("[1]") != null) throw new AssertionError("stored reels");
        Config.only = "Ads";
        for (String page : pages) if (Block.hidesResponse(URI.create(api + page))) throw new AssertionError("Reels are on: " + page);
        if (!kept("media_or_ad", "clips") || !kept("explore_story", "clips") || !kept("clips_netego", "clips")
            || !"[1]".equals(Block.storedReels("[1]"))) throw new AssertionError("Reels are on");
        Config.only = null;
    }
    static void same(String got, String want) { if (!want.equals(got)) throw new AssertionError(got + " is not " + want); }
    /** One answer of Instagram's server, in pieces of this many bytes. */
    static String answer(String path, String body, int size) throws Exception {
        Object dispatcher = new Object();
        Request request = new Request("https://i.instagram.com/api/v1" + path);
        ResponseFilter.onResponse(dispatcher, new Response(200), request);
        byte[] bytes = data(body);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int offset = 0; offset < bytes.length; offset += size) {
            ByteBuffer part = ResponseFilter.onBody(dispatcher, request,
                    ByteBuffer.wrap(bytes, offset, Math.min(size, bytes.length - offset)).slice());
            while (part.hasRemaining()) out.write(part.get());
        }
        ResponseFilter.onComplete(dispatcher);
        return out.toString("UTF-8");
    }
    /** Links without the code of who shared them. */
    static void links() throws Exception {
        String post = "https://www.instagram.com/p/AbC-1_/", code = "igsh=MWx5==";
        String[][] links = {
            {post + "?" + code, post}, {post + "?utm_source=ig_web_copy_link&" + code, post},
            {post + "?img_index=3&" + code, post + "?img_index=3"}, {post + "?" + code + "&img_index=3", post + "?img_index=3"},
            {post, post}, {post + "?img_index=3", post + "?img_index=3"}, {post + "?" + code + "#top", post + "#top"},
            {post + "#a?" + code, post + "#a?" + code},
            {"https://www.instagram.com/stories/anna/312?story_media_id=312_9&igshid=x", "https://www.instagram.com/stories/anna/312?story_media_id=312_9"},
            {"https://www.threads.com/@anna/post/X?xmt=AQ&slof=1", "https://www.threads.com/@anna/post/X"},
            {"https://ig.me/j/Ab/?igsh=x", "https://ig.me/j/Ab/"}, {"HTTPS://Instagram.com/p/a?IGSH=x", "HTTPS://Instagram.com/p/a"},
            {"https://example.com/?igsh=1&utm_source=x", "https://example.com/?igsh=1&utm_source=x"},
            {"https://notinstagram.com/?igsh=1", "https://notinstagram.com/?igsh=1"},
            {"https://instagram.com.evil.test/?igsh=1", "https://instagram.com.evil.test/?igsh=1"},
            {"https://www.instagram.com/?igshx=1&u=igsh", "https://www.instagram.com/?igshx=1&u=igsh"},
            {"https://www.instagram.com/anna?cnvx=x", "https://www.instagram.com/anna"},
            {"https://www.instagram.com/anna?new=YWJjMTIzZGVmNDU2", "https://www.instagram.com/anna"},
            {"https://www.instagram.com/p/a/?img_index=2&new=MWQ1ZGUxMzBkMA%3D%3D", "https://www.instagram.com/p/a/?img_index=2"},
            {"https://www.instagram.com/explore/search/?q=YWJjMTIz&hl=en&id=3141592653589793", "https://www.instagram.com/explore/search/?q=YWJjMTIz&hl=en&id=3141592653589793"},
            {"Look: " + post + "?" + code + " and\n" + post + "?" + code + " (nice)", "Look: " + post + " and\n" + post + " (nice)"},
            {"igsh=1 for me?", "igsh=1 for me?"}, {"", ""}};
        for (String[] link : links) same(CleanLinks.clean(link[0]).toString(), link[1]);
        CharSequence untouched = new StringBuilder("no link ? igsh=1");
        if (CleanLinks.clean(untouched) != untouched || CleanLinks.clean(null) != null) throw new AssertionError("changed for nothing");
        same(CleanLinks.newPlainText("l", post + "?" + code).text.toString(), post);
        android.content.Intent send = new android.content.Intent();
        send.putExtra("android.intent.extra.TEXT", post + "?" + code);
        same(CleanLinks.createChooser(send, "t").getCharSequenceExtra("target").toString(), post);
        if (CleanLinks.createChooser(null, "t") == null) throw new AssertionError("a chooser for nothing");

        // As the server writes them: slashes and ampersands may be escaped, and an answer comes in pieces.
        String raw = "{\"a\":\"x\\\"?igsh=1\",\"permalink\":\"https:\\/\\/www.instagram.com\\/p\\/a\\/?img_index=2\\u0026igsh=Zz==\",\"n\":[1],\"t\":\"é😃 https://a.b\\/\"}";
        String want = "{\"a\":\"x\\\"?igsh=1\",\"permalink\":\"https://www.instagram.com/p/a/?img_index=2\",\"n\":[1],\"t\":\"é😃 https://a.b\\/\"}";
        StringBuilder big = new StringBuilder("{\"t\":\"https://a.b/");
        for (int i = 0; i < 9000; i++) big.append("0123456789");
        big.append("\\\"\"}");
        for (int size : new int[]{1, 2, 7, 4096}) {
            same(answer("/media/12_3/permalink/", raw, size), want);
            same(answer("/third_party_sharing/get_story_item_to_share_url/", raw, size), want);
            same(answer("/media/12_3/info/", raw, size), raw);
            same(answer("/third_party_sharing/x/", big.toString(), size), big.toString());
        }
        Config.clean = false;
        same(answer("/media/12_3/permalink/", raw, 4096), raw);
        same(CleanLinks.clean(post + "?" + code).toString(), post + "?" + code);
        Config.clean = true;
    }
    static void lifecycle() throws Exception {
        follows();
        links();
        reels();
        String content = "{\"feed_items\":[{\"secret\":1}],\"more_available\":true,\"status\":\"ok\"}";
        for (int status : new int[]{200, 400, 401, 403, 429, 500}) {
            Object dispatcher = new Object();
            Request request = new Request("https://i.instagram.com/api/v1/feed/timeline/");
            ResponseFilter.onResponse(dispatcher, new Response(status), request);
            ByteBuffer body = ByteBuffer.wrap(data(content));
            ByteBuffer result = ResponseFilter.onBody(dispatcher, request, body);
            if (status == 200 ? result == body : result != body) throw new AssertionError("HTTP policy " + status);
            ResponseFilter.onComplete(dispatcher);
            if (ResponseFilter.onBody(dispatcher, request, body) != body) throw new AssertionError("state leaked");
        }
        String[] allowed = {"https://i.instagram.com/api/v1/logging/client_event/",
            "https://i.instagram.com/api/v1/media/123/seen/", "https://i.instagram.com/api/v1/fbupload/",
            "https://i.instagram.com/api/v1/async_critical_notices/", "https://i.instagram.com/api/v1/commerce/",
            "https://example.com/api/v1/feed/timeline/", "https://instagram.com.evil.test/api/v1/feed/timeline/"};
        for (String url : allowed) if (Block.hidesResponse(URI.create(url))) throw new AssertionError(url);
        Config.block = false;
        if (Block.hidesResponse(URI.create("https://i.instagram.com/api/v1/feed/timeline/"))) throw new AssertionError("toggle off");
        Config.block = true;
        Object ads = new Object();
        Request adRequest = new Request("https://i.instagram.com/api/v1/ads/graphql/");
        ResponseFilter.onResponse(ads, new Response(200), adRequest);
        ByteBuffer adBody = ByteBuffer.wrap(data("{\"data\":{\"ads\":[1]},\"errors\":[{\"message\":\"kept\"}]}"));
        ByteBuffer adResult = ResponseFilter.onBody(ads, adRequest, adBody);
        byte[] adBytes = new byte[adResult.remaining()]; adResult.get(adBytes);
        if (!new String(adBytes, "UTF-8").equals("{\"data\":{},\"errors\":[{\"message\":\"kept\"}]}"))
            throw new AssertionError("GraphQL ad data/errors");
        ResponseFilter.onComplete(ads);
        Map<String,String> ranked = Collections.singletonMap("pagination_source", "feed_recs");
        if (LimitFeed.setFollowingHeader(ranked) != ranked) throw new AssertionError("hidden feed header changed");
        Config.block = false;
        if (!"following".equals(LimitFeed.setFollowingHeader(ranked).get("pagination_source")))
            throw new AssertionError("visible following header");
        Config.block = true;
        Object a = new Object(), b = new Object();
        Request req = new Request("https://i.instagram.com/api/v1/feed/timeline/");
        ResponseFilter.onResponse(a, new Response(200), req);
        ResponseFilter.onResponse(b, new Response(403), req);
        ByteBuffer first = ByteBuffer.wrap(data("{\"items\":[{\"x\":"));
        ResponseFilter.onBody(a, req, first);
        if (ResponseFilter.onBody(b, req, first) != first) throw new AssertionError("cross-request state");
        ResponseFilter.onError(a);
        if (ResponseFilter.onBody(a, req, first) != first) throw new AssertionError("error state leaked");
        java.lang.reflect.Field field = ResponseFilter.class.getDeclaredField("RESPONSES");
        field.setAccessible(true);
        ResponseFilter.onComplete(b);
        if (!((Map<?,?>) field.get(null)).isEmpty()) throw new AssertionError("active states remain");
        // A page emptied just now explains what Instagram complains about, a list of accounts does not.
        java.lang.reflect.Field hidden = Block.class.getDeclaredField("sPageHidden");
        hidden.setAccessible(true);
        for (String path : new String[]{"/api/v1/discover/ayml/", "/api/v1/clips/discover/stream/"}) {
            hidden.set(null, 0L);
            Block.onHidden(path);
            if (Block.hidPageJustNow() != path.contains("clips")) throw new AssertionError("wrong about " + path);
        }
        hidden.set(null, System.nanoTime() - 5_000_000_000L);
        if (Block.hidPageJustNow()) throw new AssertionError("a page hidden long ago");
        System.out.println("HTTP errors, toggles, hosts, telemetry, concurrency and cleanup: OK");
    }
}
'''


class ResponseFilterTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.build = Path(cls.tmp.name)
        src = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"
        for name in ("JsonContentFilter.java", "Block.java", "ResponseFilter.java", "LimitFeed.java", "Ghost.java",
                     "Comments.java", "CleanLinks.java", "LinkFilter.java"):
            text = (src / name).read_text()
            # Stand in for the two direct field-read bridges resolved by Morphe.
            text = text.replace("static URI requestUri(Object request) { return null; }",
                                "static URI requestUri(Object request) { return ((Harness.Request)request).uri; }")
            text = text.replace("static int responseStatus(Object response) { return 0; }",
                                "static int responseStatus(Object response) { return ((Harness.Response)response).status; }")
            (cls.build / name).write_text(text)
        (cls.build / "Harness.java").write_text(HARNESS)
        (cls.build / "Config.java").write_text("package com.frostagram.extension; class Config { static boolean block=true, home=true, clean=true; static String only;"
            + "static boolean areLinksCleaned() { return clean; }"
            + "static boolean isHomeTabShown() { return home; }"
            + "static boolean isFollowingFeedOnly() { return true; }"
            + "static boolean getBlocked(String key, boolean value) { return value; }"
            + "".join(f'static boolean is{x}Blocked() {{ return only == null ? block : only.equals("{x}"); }}' for x in
                      ("Feed", "Stories", "Explore", "Reels", "Suggested", "Ads", "Telemetry", "Comments")) + "}")
        for name, text in {
            "ClipData": "public class ClipData { public CharSequence text; public static ClipData newPlainText(CharSequence l, CharSequence t) {"
                        "ClipData c = new ClipData(); c.text = t; return c; } }",
            "IntentSender": "public class IntentSender { }",
            "Intent": "public class Intent { public static final String EXTRA_TEXT = \"android.intent.extra.TEXT\";"
                      "java.util.Map<String, CharSequence> extras = new java.util.HashMap<>();"
                      "public CharSequence getCharSequenceExtra(String k) { return extras.get(k); }"
                      "public Intent putExtra(String k, String v) { extras.put(k, v); return this; }"
                      "public static Intent createChooser(Intent t, CharSequence n) { Intent i = new Intent();"
                      "if (t != null) i.extras.put(\"target\", t.extras.get(EXTRA_TEXT)); return i; }"
                      "public static Intent createChooser(Intent t, CharSequence n, IntentSender s) { return createChooser(t, n); } }",
        }.items():
            (cls.build / (name + ".java")).write_text("package android.content; " + text, encoding="utf-8")
        (cls.build / "FreshStories.java").write_text(
            "package com.frostagram.extension; class FreshStories { static void onRequest(String path) {} }", encoding="utf-8")
        (cls.build / "DebugBridge.java").write_text("package com.frostagram.extension; class DebugBridge {"
            "static boolean isNetworkTraceEnabled() { return false; }"
            "static void recordResponse(String p,int s,long r,long d,int n) { }"
            "static boolean shouldCapture(String p) { return false; }"
            "static void saveCapture(String p,byte[] b) { }}")
        (cls.build / "Log.java").write_text("package android.util; public class Log {"
            "public static int i(String tag,String text) { return 0; }}")
        home = Path(os.environ.get("JAVA_HOME", "/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home"))
        cls.java = str(home / "bin/java") if (home / "bin/java").exists() else shutil.which("java")
        javac = str(home / "bin/javac") if (home / "bin/javac").exists() else shutil.which("javac")
        subprocess.run([javac, "-d", str(cls.build), *map(str, cls.build.glob("*.java"))], check=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def filter_many(self, inputs):
        encoded = "".join(f"{size} {base64.b64encode(raw).decode()}\n" for size, raw in inputs)
        result = subprocess.run([self.java, "-cp", str(self.build), "com.frostagram.extension.Harness"],
                                input=encoded, text=True, capture_output=True, check=True)
        return [base64.b64decode(line) for line in result.stdout.splitlines()]

    def test_chunk_boundaries_and_json_oracle(self):
        rng = random.Random(455)
        cases = [
            {"feed_items": [{"caption": 'é😃 \\" } ]', "items": [1, 2]}], "status": "ok",
             "more_available": True, "paging_info": {"more_available": True, "max_id": "123"}},
            {"tray": [], "items": None, "reels": {"123": {"items": [1]}}, "num_results": 12},
            {"challenge": {"url": "/challenge/", "items": [1], "more_available": True},
             "status": "fail", "message": "checkpoint_required", "error_type": "checkpoint"},
        ]
        for _ in range(200):
            case = {"metadata": {"items": [rng.randrange(100)], "more_available": True},
                    "status": "ok", "unicode": "été 🦆", "text": 'a\\b\"[}:'}
            for key in rng.sample(sorted(CONTENT), 5):
                case[key] = rng.choice([[{"a": [1, {"x": '\\"}'}]}], {"a": [1, 2]}, None, "unchanged", 5])
            case[rng.choice(sorted(PAGING))] = True
            cases.append(case)
        inputs, expected = [], []
        for case in cases:
            want = copy.deepcopy(case)
            for key, value in case.items():
                if key in CONTENT and isinstance(value, (list, dict)): want[key] = type(value)()
                if key in PAGING and isinstance(value, bool): want[key] = False
                if key in ("paging_info", "paging", "page_info") and isinstance(value, dict):
                    for flag in PAGING:
                        if isinstance(value.get(flag), bool): want[key][flag] = False
            for size in (1, 2, 3, 7, 31, 4096):
                inputs.append((size, json.dumps(case, ensure_ascii=False).encode()))
                expected.append(want)
        actual = self.filter_many(inputs)
        self.assertEqual(len(actual), len(expected))
        for result, want in zip(actual, expected): self.assertEqual(json.loads(result), want)

    def test_escaped_keys_and_unchanged_unknown_fields(self):
        raw = b'{"it\\u0065ms":[{"nested":["\\\"}"]}],"safe":{"items":[1]},"status":"ok"}'
        self.assertEqual(json.loads(self.filter_many([(1, raw)])[0]),
                         {"items": [], "safe": {"items": [1]}, "status": "ok"})
        payloads = [b' \n{"status":"fail","message":"login_required","challenge":{"url":"/c/"}}',
                    b'{"data":{"items":[1]},"extensions":{"trace":"abc"}}', b'\x1f\x8b\x08binary', b'[1,2]']
        self.assertEqual(self.filter_many([(1, raw) for raw in payloads]), payloads)

    def test_streamed_documents(self):
        raw = (b'{"items":[1],"items_with_ads":[{"media":{"id":"x"}}],"status":"ok"}\n'
               b'{"items":[2],"paging_info":{"more_available":true},"status":"ok"}')
        for result in self.filter_many([(n, raw) for n in (1, 2, 17, 4096)]):
            first, second = map(json.loads, result.splitlines())
            self.assertEqual(first, {"items": [], "items_with_ads": [], "status": "ok"})
            self.assertEqual(second, {"items": [], "paging_info": {"more_available": False}, "status": "ok"})

    def test_response_lifecycle(self):
        subprocess.run([self.java, "-cp", str(self.build), "com.frostagram.extension.Harness", "lifecycle"], check=True)


if __name__ == "__main__":
    unittest.main()
