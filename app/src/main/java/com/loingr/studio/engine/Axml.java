package com.loingr.studio.engine;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Minimal patcher for compiled (binary) AndroidManifest.xml.
 *
 * It never changes the XML tree. It (1) rewrites the string pool, replacing placeholder strings
 * by real values (string indices stay identical, so every attribute keeps pointing at the right
 * string) and (2) overwrites the int value of manifest@versionCode in place.
 */
public final class Axml {
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int UTF8_FLAG = 0x100;

    private Axml() {}

    public static byte[] patchManifest(byte[] src, Map<String, String> replacements, int versionCode)
            throws ApkException {
        try {
            return doPatch(src, replacements, versionCode);
        } catch (ApkException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApkException("MANIFEST_PARSE", "Binary manifest is malformed: " + e, e);
        }
    }

    /** Reads the string pool (used by tests and diagnostics). */
    public static List<String> readStrings(byte[] src) throws ApkException {
        try {
            Pool p = readPool(ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN));
            List<String> l = new ArrayList<>();
            for (String s : p.strings) l.add(s);
            return l;
        } catch (RuntimeException e) {
            throw new ApkException("MANIFEST_PARSE", "Binary manifest is malformed: " + e, e);
        }
    }

    /** Returns manifest@versionCode, or -1 when absent. */
    public static long readVersionCode(byte[] src) throws ApkException {
        try {
            ByteBuffer b = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN);
            Pool pool = readPool(b);
            int a = findVersionCodeAttr(b, pool);
            return a < 0 ? -1 : (b.getInt(a + 16) & 0xFFFFFFFFL);
        } catch (RuntimeException e) {
            throw new ApkException("MANIFEST_PARSE", "Binary manifest is malformed: " + e, e);
        }
    }

    // ------------------------------------------------------------------------------------------

    private static final class Pool {
        int offset;      // chunk offset in file
        int size;        // chunk size
        int flags;
        boolean utf8;
        String[] strings;
    }

    private static int u16(ByteBuffer b, int i) { return b.getShort(i) & 0xFFFF; }
    private static long u32(ByteBuffer b, int i) { return b.getInt(i) & 0xFFFFFFFFL; }

    private static Pool readPool(ByteBuffer b) throws ApkException {
        if (b.capacity() < 16 || u16(b, 0) != RES_XML_TYPE) {
            throw new ApkException("MANIFEST_PARSE", "Not a binary XML file");
        }
        int poolOff = u16(b, 2);
        if (u16(b, poolOff) != RES_STRING_POOL_TYPE) {
            throw new ApkException("MANIFEST_PARSE", "String pool not found after XML header");
        }
        int hdr = u16(b, poolOff + 2);
        int count = (int) u32(b, poolOff + 8);
        int styleCount = (int) u32(b, poolOff + 12);
        if (styleCount != 0) {
            throw new ApkException("MANIFEST_PARSE", "Styled string pool is not supported");
        }
        Pool p = new Pool();
        p.offset = poolOff;
        p.size = (int) u32(b, poolOff + 4);
        p.flags = (int) u32(b, poolOff + 16);
        p.utf8 = (p.flags & UTF8_FLAG) != 0;
        int stringsStart = (int) u32(b, poolOff + 20);
        p.strings = new String[count];
        for (int i = 0; i < count; i++) {
            int off = (int) u32(b, poolOff + hdr + 4 * i);
            p.strings[i] = decode(b, poolOff + stringsStart + off, p.utf8);
        }
        return p;
    }

    private static String decode(ByteBuffer b, int pos, boolean utf8) {
        byte[] raw = b.array();
        if (utf8) {
            int p = pos;
            p += (raw[p] & 0x80) != 0 ? 2 : 1;                       // UTF-16 length: skip
            int len = raw[p] & 0xFF;
            if ((len & 0x80) != 0) { len = ((len & 0x7F) << 8) | (raw[p + 1] & 0xFF); p += 2; } else { p += 1; }
            return new String(raw, p, len, StandardCharsets.UTF_8);
        }
        int len = u16(b, pos);
        int p = pos + 2;
        if ((len & 0x8000) != 0) { len = ((len & 0x7FFF) << 16) | u16(b, p); p += 2; }
        return new String(raw, p, len * 2, StandardCharsets.UTF_16LE);
    }

    private static byte[] buildPool(String[] strings, int flags, boolean utf8) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int n = strings.length;
        int[] offsets = new int[n];
        for (int i = 0; i < n; i++) {
            offsets[i] = data.size();
            String s = strings[i];
            if (utf8) {
                byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
                if (s.length() > 0x7FFF || bytes.length > 0x7FFF) throw new IllegalArgumentException("string too long");
                writeLen8(data, s.length());
                writeLen8(data, bytes.length);
                data.write(bytes, 0, bytes.length);
                data.write(0);
            } else {
                int len = s.length();
                if (len > 0x7FFF) { writeU16(data, (len >> 16) | 0x8000); writeU16(data, len & 0xFFFF); }
                else writeU16(data, len);
                byte[] chars = s.getBytes(StandardCharsets.UTF_16LE);
                data.write(chars, 0, chars.length);
                writeU16(data, 0);
            }
        }
        while (data.size() % 4 != 0) data.write(0);
        int hdr = 28;
        int stringsStart = hdr + 4 * n;
        int size = stringsStart + data.size();
        ByteBuffer o = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        o.putShort((short) RES_STRING_POOL_TYPE).putShort((short) hdr).putInt(size);
        o.putInt(n).putInt(0).putInt(flags).putInt(stringsStart).putInt(0);
        for (int off : offsets) o.putInt(off);
        o.put(data.toByteArray());
        return o.array();
    }

    private static void writeLen8(ByteArrayOutputStream o, int v) {
        if (v > 0x7F) { o.write((v >> 8) | 0x80); o.write(v & 0xFF); } else o.write(v);
    }

    private static void writeU16(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF);
        o.write((v >> 8) & 0xFF);
    }

    /** Offset of the versionCode attribute record inside the first <manifest> element, or -1. */
    private static int findVersionCodeAttr(ByteBuffer b, Pool pool) throws ApkException {
        int idxManifest = -1, idxVc = -1;
        for (int i = 0; i < pool.strings.length; i++) {
            if (idxManifest < 0 && "manifest".equals(pool.strings[i])) idxManifest = i;
            if (idxVc < 0 && "versionCode".equals(pool.strings[i])) idxVc = i;
        }
        if (idxManifest < 0 || idxVc < 0) return -1;
        int total = (int) u32(b, 4);
        int p = pool.offset + pool.size;
        while (p + 8 <= total) {
            int type = u16(b, p);
            int size = (int) u32(b, p + 4);
            if (size < 8) throw new ApkException("MANIFEST_PARSE", "Corrupt chunk size at " + p);
            if (type == RES_XML_START_ELEMENT_TYPE) {
                if (b.getInt(p + 20) != idxManifest) return -1;      // first element must be <manifest>
                int attrStart = u16(b, p + 24);
                int attrSize = u16(b, p + 26);
                int attrCount = u16(b, p + 28);
                int base = p + 16 + attrStart;
                for (int k = 0; k < attrCount; k++) {
                    int a = base + k * attrSize;
                    if (b.getInt(a + 4) == idxVc) return a;
                }
                return -1;
            }
            p += size;
        }
        return -1;
    }

    private static byte[] doPatch(byte[] src, Map<String, String> replacements, int versionCode)
            throws ApkException {
        ByteBuffer b = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN);
        Pool pool = readPool(b);
        int total = (int) u32(b, 4);
        if (total > src.length || total < pool.offset + pool.size) {
            throw new ApkException("MANIFEST_PARSE", "Inconsistent XML size");
        }

        // 1) versionCode, patched in a private copy
        byte[] copy = src.clone();
        ByteBuffer cb = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN);
        int attr = findVersionCodeAttr(cb, pool);
        if (attr < 0) throw new ApkException("MANIFEST_VERSIONCODE", "manifest@versionCode not found in template");
        int dataType = copy[attr + 15] & 0xFF;
        if (dataType != 0x10 && dataType != 0x11) {
            throw new ApkException("MANIFEST_VERSIONCODE", "versionCode has unexpected type 0x" + Integer.toHexString(dataType));
        }
        cb.putInt(attr + 8, -1);                 // no raw string for a compiled int
        cb.putInt(attr + 16, versionCode);

        // 2) placeholders in the string pool
        TreeSet<String> missing = new TreeSet<>(replacements.keySet());
        String[] strings = pool.strings.clone();
        for (int i = 0; i < strings.length; i++) {
            String rep = replacements.get(pool.strings[i]);
            if (rep != null) {
                missing.remove(pool.strings[i]);
                strings[i] = rep;
            }
        }
        if (!missing.isEmpty()) {
            throw new ApkException("MANIFEST_PLACEHOLDER", "Template manifest lacks placeholder(s): " + missing);
        }
        byte[] newPool = buildPool(strings, pool.flags, pool.utf8);

        // 3) reassemble: header + new pool + untouched remainder
        int restStart = pool.offset + pool.size;
        int restLen = total - restStart;
        int newTotal = pool.offset + newPool.length + restLen;
        ByteBuffer o = ByteBuffer.allocate(newTotal).order(ByteOrder.LITTLE_ENDIAN);
        o.put(copy, 0, pool.offset);
        o.put(newPool);
        o.put(copy, restStart, restLen);
        o.putInt(4, newTotal);
        return o.array();
    }
}
