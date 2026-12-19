package com.loingr.studio.engine;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads a ZIP/APK central directory directly (also works after v2 signing). */
public final class ApkInspector {
    private ApkInspector() {}

    public static final class Entry {
        public final String name;
        public final int method;
        public final long dataOffset;

        Entry(String name, int method, long dataOffset) {
            this.name = name;
            this.method = method;
            this.dataOffset = dataOffset;
        }
    }

    public static Map<String, Entry> read(File apk) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(apk, "r")) {
            long len = f.length();
            int tail = (int) Math.min(len, 65557);
            byte[] t = new byte[tail];
            f.seek(len - tail);
            f.readFully(t);
            int eocd = -1;
            for (int i = tail - 22; i >= 0; i--) {
                if (t[i] == 0x50 && t[i + 1] == 0x4b && t[i + 2] == 5 && t[i + 3] == 6) { eocd = i; break; }
            }
            if (eocd < 0) throw new IOException("Not a ZIP file (EOCD not found)");
            ByteBuffer e = ByteBuffer.wrap(t, eocd, 22).order(ByteOrder.LITTLE_ENDIAN);
            int count = e.getShort(eocd + 10) & 0xFFFF;
            long cdSize = e.getInt(eocd + 12) & 0xFFFFFFFFL;
            long cdOff = e.getInt(eocd + 16) & 0xFFFFFFFFL;
            byte[] cd = new byte[(int) cdSize];
            f.seek(cdOff);
            f.readFully(cd);
            ByteBuffer c = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN);
            Map<String, Entry> map = new LinkedHashMap<>();
            int p = 0;
            for (int i = 0; i < count; i++) {
                if (c.getInt(p) != 0x02014b50) throw new IOException("Corrupt central directory");
                int method = c.getShort(p + 10) & 0xFFFF;
                int nl = c.getShort(p + 28) & 0xFFFF;
                int xl = c.getShort(p + 30) & 0xFFFF;
                int cl = c.getShort(p + 32) & 0xFFFF;
                long lho = c.getInt(p + 42) & 0xFFFFFFFFL;
                String name = new String(cd, p + 46, nl, StandardCharsets.UTF_8);
                byte[] lh = new byte[30];
                f.seek(lho);
                f.readFully(lh);
                ByteBuffer l = ByteBuffer.wrap(lh).order(ByteOrder.LITTLE_ENDIAN);
                long dataOff = lho + 30 + (l.getShort(26) & 0xFFFF) + (l.getShort(28) & 0xFFFF);
                map.put(name, new Entry(name, method, dataOff));
                p += 46 + nl + xl + cl;
            }
            return map;
        }
    }

    /** Throws if the APK would be rejected on Android 11+ (targetSdk >= 30) or is missing core parts. */
    public static void requireInstallable(File apk) throws ApkException {
        Map<String, Entry> m;
        try {
            m = read(apk);
        } catch (IOException e) {
            throw new ApkException("APK_ZIP", "Output APK is not a valid ZIP: " + e.getMessage(), e);
        }
        for (String need : new String[]{"AndroidManifest.xml", "classes.dex", "resources.arsc", "assets/loingr_config.json"}) {
            if (!m.containsKey(need)) throw new ApkException("APK_MISSING_ENTRY", "Output APK lacks " + need);
        }
        Entry arsc = m.get("resources.arsc");
        if (arsc.method != 0) throw new ApkException("APK_ARSC", "resources.arsc must be stored uncompressed");
        if (arsc.dataOffset % 4 != 0) throw new ApkException("APK_ARSC", "resources.arsc is not 4-byte aligned");
    }
}
