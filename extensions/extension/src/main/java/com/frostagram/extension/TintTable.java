package com.frostagram.extension;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.SortedMap;

/**
 * Writes a resource table with nothing but colours in it, in the format of an APK's
 * resources.arsc (frameworks/base, ResourceTypes.h). Android takes one while the app runs, and
 * lets its values win over those of the same number in the APK. {@link Tint} makes use of that.
 */
final class TintTable {

    private static final short STRINGS = 0x0001, TABLE = 0x0002, PACKAGE = 0x0200, TYPE = 0x0201, SPEC = 0x0202;
    private static final int STRINGS_HEAD = 28, TABLE_HEAD = 12, PACKAGE_HEAD = 288, SPEC_HEAD = 16, TYPE_HEAD = 84;
    private static final int UTF8 = 0x100, NAME_LENGTH = 128, CONFIG = 64, ENTRY = 16, NONE = -1;
    private static final byte ARGB = 0x1C;

    static final class Entry {
        final String name;
        final int color;

        Entry(String name, int color) {
            this.name = name;
            this.color = color;
        }
    }

    private TintTable() {}

    /**
     * @param packageName the one in the APK's own table
     * @param colors      by their resource number, all of the same package and type
     */
    static byte[] write(String packageName, SortedMap<Integer, Entry> colors) {
        if ((colors.firstKey() ^ colors.lastKey()) >>> 16 != 0) throw new IllegalArgumentException("Not of the same type");
        int first = colors.firstKey(), type = first >> 16 & 255, count = (colors.lastKey() & 0xFFFF) + 1;
        // Types and entries are found by their place, so those before get a name as well.
        String[] types = new String[type], names = new String[colors.size()];
        for (int i = 0; i < type; i++) types[i] = i == type - 1 ? "color" : "type" + (i + 1);
        int[] offsets = new int[count], flags = new int[count];
        java.util.Arrays.fill(offsets, NONE);
        ByteBuffer entries = buffer(colors.size() * ENTRY);
        int index = 0;
        for (Map.Entry<Integer, Entry> color : colors.entrySet()) {
            names[index] = color.getValue().name;
            offsets[color.getKey() & 0xFFFF] = entries.position();
            entries.putShort((short) 8).putShort((short) 0).putInt(index++);
            entries.putShort((short) 8).put((byte) 0).put(ARGB).putInt(color.getValue().color);
        }

        byte[] none = strings(), typeNames = strings(types), keyNames = strings(names);
        int specSize = SPEC_HEAD + 4 * count, typeSize = TYPE_HEAD + 4 * count + entries.capacity();
        int packageSize = PACKAGE_HEAD + typeNames.length + keyNames.length + specSize + typeSize;
        ByteBuffer out = buffer(TABLE_HEAD + none.length + packageSize);
        head(out, TABLE, TABLE_HEAD, out.capacity()).putInt(1);
        out.put(none);

        head(out, PACKAGE, PACKAGE_HEAD, packageSize).putInt(first >>> 24);
        for (int i = 0; i < NAME_LENGTH; i++) {
            out.putChar(i < packageName.length() && i < NAME_LENGTH - 1 ? packageName.charAt(i) : 0);
        }
        out.putInt(PACKAGE_HEAD).putInt(type).putInt(PACKAGE_HEAD + typeNames.length).putInt(names.length).putInt(0);
        out.put(typeNames).put(keyNames);

        head(out, SPEC, SPEC_HEAD, specSize).put((byte) type).put((byte) 0).putShort((short) 0).putInt(count);
        for (int flag : flags) out.putInt(flag);

        head(out, TYPE, TYPE_HEAD, typeSize).put((byte) type).put((byte) 0).putShort((short) 0).putInt(count);
        out.putInt(TYPE_HEAD + 4 * count);
        // For every kind of device: nothing set but its own size.
        out.putInt(CONFIG).put(new byte[CONFIG - 4]);
        for (int offset : offsets) out.putInt(offset);
        out.put(entries.array());
        return out.array();
    }

    /** A pool of texts, all of them plain and short. */
    private static byte[] strings(String... texts) {
        int size = 0;
        byte[][] encoded = new byte[texts.length][];
        for (int i = 0; i < texts.length; i++) {
            encoded[i] = texts[i].getBytes(StandardCharsets.US_ASCII);
            if (encoded[i].length > 127) throw new IllegalArgumentException("Too long a name");
            size += encoded[i].length + 3;
        }
        int start = STRINGS_HEAD + 4 * texts.length, whole = start + (size + 3) / 4 * 4;
        ByteBuffer out = buffer(whole);
        head(out, STRINGS, STRINGS_HEAD, whole).putInt(texts.length).putInt(0).putInt(UTF8).putInt(start).putInt(0);
        int at = 0;
        for (byte[] text : encoded) {
            out.putInt(at);
            at += text.length + 3;
        }
        // Its length in letters, in bytes, itself, and a zero.
        for (byte[] text : encoded) out.put((byte) text.length).put((byte) text.length).put(text).put((byte) 0);
        return out.array();
    }

    private static ByteBuffer head(ByteBuffer out, short type, int head, int size) {
        return out.putShort(type).putShort((short) head).putInt(size);
    }

    private static ByteBuffer buffer(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }
}
