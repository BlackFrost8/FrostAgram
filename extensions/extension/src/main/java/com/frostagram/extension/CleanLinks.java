package com.frostagram.extension;

import android.content.ClipData;
import android.content.Intent;
import android.content.IntentSender;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links to Instagram without the part that says who shared them. Every link Instagram hands out
 * ends in a code ({@code igsh}, {@code cnvx}) that belongs to the account it was copied with, so whoever opens it
 * tells Instagram that the two know each other. The link works the same without it.
 *
 * Instagram's server makes the links, so they are cleaned as they arrive ({@link LinkFilter}), and
 * once more on their way out: as text is copied, and as it is given to another app. Only links
 * to Instagram and Threads are touched, and nothing else in the text.
 */
public final class CleanLinks {

    private static final Pattern LINK = Pattern.compile(
            "https?://(?:[a-z0-9-]+\\.)*(?:instagram\\.com|instagr\\.am|ig\\.me|threads\\.net|threads\\.com)(?:[/?#][^\\s\"'<>\\\\]*)?",
            Pattern.CASE_INSENSITIVE);
    /** What only says where a link comes from. {@code img_index}, the picture of a post, is not among them. */
    private static final Pattern TRACKING = Pattern.compile(
            "(?:igsh|igshid|cnvx|ig_rid|ig_mid|xmt|slof|fbclid|utm_[a-z_]+)(?:=.*)?", Pattern.CASE_INSENSITIVE);

    /** What the code of an account reads out of its Base64: Instagram renames it, but it stays like this. */
    private static final Pattern CODE = Pattern.compile("[0-9a-z]{8,16}");

    private CleanLinks() {}

    /** Takes the place of {@link ClipData#newPlainText} all over Instagram. */
    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        return ClipData.newPlainText(label, clean(text));
    }

    /** Takes the place of {@link Intent#createChooser(Intent, CharSequence)}. */
    public static Intent createChooser(Intent target, CharSequence title) {
        return Intent.createChooser(cleaned(target), title);
    }

    /** The same with word about what was chosen. */
    public static Intent createChooser(Intent target, CharSequence title, IntentSender sender) {
        return Intent.createChooser(cleaned(target), title, sender);
    }

    private static Intent cleaned(Intent intent) {
        try {
            CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT), clean = clean(text);
            if (clean != text) intent.putExtra(Intent.EXTRA_TEXT, clean.toString());
        } catch (Throwable ignored) {
            // shared as it was
        }
        return intent;
    }

    /** The very same text if there is nothing to take out of it. */
    static CharSequence clean(CharSequence text) {
        try {
            if (text == null || !Config.areLinksCleaned()) return text;
            Matcher links = LINK.matcher(text);
            StringBuilder out = null;
            int from = 0;
            while (links.find()) {
                String link = links.group(), clean = link(link);
                if (clean.equals(link)) continue;
                if (out == null) out = new StringBuilder();
                out.append(text, from, links.start()).append(clean);
                from = links.end();
            }
            return out == null ? text : out.append(text, from, text.length()).toString();
        } catch (Throwable ignored) {
            return text;
        }
    }

    /** One link without its tracking; what else it asks for stays, in its order. */
    static String link(String link) {
        int hash = link.indexOf('#'), query = link.indexOf('?');
        if (query < 0 || hash >= 0 && hash < query) return link;
        String end = hash < 0 ? "" : link.substring(hash);
        StringBuilder kept = new StringBuilder();
        for (String part : link.substring(query + 1, hash < 0 ? link.length() : hash).split("&")) {
            if (part.isEmpty() || TRACKING.matcher(part).matches() || isCode(part.substring(part.indexOf('=') + 1))) continue;
            kept.append(kept.length() == 0 ? '?' : '&').append(part);
        }
        return link.substring(0, query) + kept + end;
    }

    private static boolean isCode(String value) {
        try {
            byte[] code = Base64.getDecoder().decode(value.replace("%3D", "=").replace("%3d", "="));
            return CODE.matcher(new String(code, StandardCharsets.ISO_8859_1)).matches();
        } catch (IllegalArgumentException notBase64) {
            return false;
        }
    }

    /** The answers of Instagram's server that hold a link to share. */
    static boolean isShareLink(String path) {
        return path != null && (path.contains("/third_party_sharing/")
                || path.contains("/media/") && path.endsWith("/permalink/"));
    }
}
