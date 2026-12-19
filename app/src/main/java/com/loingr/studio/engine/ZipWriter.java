package com.loingr.studio.engine;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Small ZIP writer that does what zipalign does: every STORED entry starts on a 4-byte boundary
 * (required for resources.arsc when targetSdk >= 30). No data descriptors, no ZIP64.
 */
public final class ZipWriter implements Closeable {
    private static final int ALIGN = 4;
    private static final int DOS_DATE = ((2024 - 1980) << 9) | (1 << 5) | 1;

    private final OutputStream out;
    private final File tmpDir;
    private final List<byte[]> central = new ArrayList<>();
    private final Set<String> names = new HashSet<>();
    private long pos = 0;
    private boolean closed = false;

    public ZipWriter(File target, File tmpDir) throws IOException {
        this.out = new BufferedOutputStream(new FileOutputStream(target), 1 << 16);
        this.tmpDir = tmpDir;
    }

    public void add(String name, byte[] data, boolean store) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(data, 0, data.length);
        if (!store && data.length > 0) {
            byte[] comp = deflate(data);
            if (comp.length < data.length) {
                writeEntry(name, 8, crc.getValue(), comp.length, data.length, new ByteArrayInputStream(comp));
                return;
            }
        }
        writeEntry(name, 0, crc.getValue(), data.length, data.length, new ByteArrayInputStream(data));
    }

    public void addFile(String name, File f, boolean store) throws IOException {
        long len = f.length();
        CRC32 crc = new CRC32();
        byte[] buf = new byte[1 << 16];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        }
        if (!store && len > 0) {
            File tmp = File.createTempFile("zip", ".tmp", tmpDir);
            try {
                Deflater def = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
                try (InputStream in = new FileInputStream(f);
                     DeflaterOutputStream dos = new DeflaterOutputStream(new FileOutputStream(tmp), def, 1 << 16)) {
                    int n;
                    while ((n = in.read(buf)) > 0) dos.write(buf, 0, n);
                } finally {
                    def.end();
                }
                if (tmp.length() < len) {
                    try (InputStream in = new FileInputStream(tmp)) {
                        writeEntry(name, 8, crc.getValue(), tmp.length(), len, in);
                    }
                    return;
                }
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
        try (InputStream in = new FileInputStream(f)) {
            writeEntry(name, 0, crc.getValue(), len, len, in);
        }
    }

    private static byte[] deflate(byte[] data) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(data.length / 2 + 16);
        Deflater def = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try (DeflaterOutputStream dos = new DeflaterOutputStream(bo, def)) {
            dos.write(data);
        } finally {
            def.end();
        }
        return bo.toByteArray();
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0x7E || s.charAt(i) < 0x20) return false;
        return true;
    }

    private void writeEntry(String name, int method, long crc, long csize, long usize, InputStream data)
            throws IOException {
        if (!names.add(name)) throw new IOException("Duplicate zip entry: " + name);
        if (csize > 0xFFFFFFFFL || usize > 0xFFFFFFFFL || pos > 0xFFFFFFFFL - csize - 1024) {
            throw new IOException("ZIP64 is not supported (APK too large)");
        }
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        int flags = isAscii(name) ? 0 : 0x0800;
        int pad = method == 0 ? (int) ((ALIGN - ((pos + 30 + nameBytes.length) % ALIGN)) % ALIGN) : 0;
        long headerOffset = pos;

        ByteBuffer h = ByteBuffer.allocate(30 + nameBytes.length + pad).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(0x04034b50).putShort((short) 20).putShort((short) flags).putShort((short) method);
        h.putShort((short) 0).putShort((short) DOS_DATE);
        h.putInt((int) crc).putInt((int) csize).putInt((int) usize);
        h.putShort((short) nameBytes.length).putShort((short) pad);
        h.put(nameBytes);                                   // pad bytes remain zero
        out.write(h.array());
        pos += h.capacity();

        byte[] buf = new byte[1 << 16];
        long copied = 0;
        int n;
        while ((n = data.read(buf)) > 0) {
            out.write(buf, 0, n);
            copied += n;
        }
        if (copied != csize) throw new IOException("Size mismatch while writing " + name);
        pos += copied;

        ByteBuffer c = ByteBuffer.allocate(46 + nameBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        c.putInt(0x02014b50).putShort((short) 20).putShort((short) 20).putShort((short) flags).putShort((short) method);
        c.putShort((short) 0).putShort((short) DOS_DATE);
        c.putInt((int) crc).putInt((int) csize).putInt((int) usize);
        c.putShort((short) nameBytes.length).putShort((short) 0).putShort((short) 0);
        c.putShort((short) 0).putShort((short) 0).putInt(0).putInt((int) headerOffset);
        c.put(nameBytes);
        central.add(c.array());
        if (central.size() >= 0xFFFF) throw new IOException("Too many entries for a non-ZIP64 archive");
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        long cdStart = pos;
        long cdSize = 0;
        for (byte[] c : central) {
            out.write(c);
            cdSize += c.length;
        }
        ByteBuffer e = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        e.putInt(0x06054b50).putShort((short) 0).putShort((short) 0);
        e.putShort((short) central.size()).putShort((short) central.size());
        e.putInt((int) cdSize).putInt((int) cdStart).putShort((short) 0);
        out.write(e.array());
        out.flush();
        out.close();
    }
}
