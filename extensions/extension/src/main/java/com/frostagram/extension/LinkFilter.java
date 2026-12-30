package com.frostagram.extension;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Cleans the links in one answer of Instagram's server ({@link CleanLinks}). An answer arrives in
 * pieces that may end in the middle of a link, so a text is held back until it is complete.
 */
final class LinkFilter {

    /** No link is as long as this: such a text goes on as it is. */
    private static final int LONGEST = 16_384;

    /** Bytes one for one, whatever they are part of. */
    private static final java.nio.charset.Charset BYTES = StandardCharsets.ISO_8859_1;

    private final ByteArrayOutputStream text = new ByteArrayOutputStream();
    private boolean inText, escaped;
    int cleaned;

    ByteBuffer filter(ByteBuffer body) {
        ByteBuffer in = body.duplicate();
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.remaining() + text.size());
        while (in.hasRemaining()) {
            int c = in.get();
            if (!inText) {
                out.write(c);
                if (c == '"') inText = true;
                continue;
            }
            if (escaped) {
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                inText = false;
                write(clean(text.toByteArray()), out);
                text.reset();
                out.write(c);
                continue;
            }
            text.write(c);
            if (text.size() >= LONGEST) {
                write(text.toByteArray(), out);
                text.reset();
            }
        }
        return ByteBuffer.wrap(out.toByteArray());
    }

    private static void write(byte[] bytes, ByteArrayOutputStream out) {
        out.write(bytes, 0, bytes.length);
    }

    private byte[] clean(byte[] raw) {
        String text = new String(raw, BYTES);
        if (!text.contains("http")) return raw;
        // Two of JSON's ways to write a character, which links are full of.
        String plain = text.replace("\\/", "/").replace("\\u0026", "&"), clean = CleanLinks.clean(plain).toString();
        if (clean.equals(plain)) return raw;
        cleaned++;
        return clean.getBytes(BYTES);
    }
}
