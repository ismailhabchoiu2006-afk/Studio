#!/usr/bin/env python3
"""Builds a SYNTHETIC runner template APK (binary manifest per AOSP ResourceTypes.h) for engine tests.
It is NOT a real aapt2 output; it only mirrors the documented chunk layout."""
import struct, sys, zipfile, io, os

NS = "http://schemas.android.com/apk/res/android"

def u16len(n): return struct.pack('<H', n) if n < 0x8000 else struct.pack('<HH', (n >> 16) | 0x8000, n & 0xFFFF)

def enc_pool(strings, utf8):
    data = bytearray(); offs = []
    for s in strings:
        offs.append(len(data))
        if utf8:
            b = s.encode('utf-8')
            def l8(v): return bytes([v]) if v < 0x80 else bytes([(v >> 8) | 0x80, v & 0xFF])
            data += l8(len(s)) + l8(len(b)) + b + b'\0'
        else:
            data += u16len(len(s)) + s.encode('utf-16-le') + b'\0\0'
    while len(data) % 4: data += b'\0'
    hdr = 28; start = hdr + 4 * len(strings); size = start + len(data)
    out = struct.pack('<HHIIIIII', 1, hdr, size, len(strings), 0, 0x100 if utf8 else 0, start, 0)
    out += b''.join(struct.pack('<I', o) for o in offs) + bytes(data)
    return out

def build_manifest(utf8, long_label=False):
    attr_names = [("label", 0x01010001), ("icon", 0x01010002), ("name", 0x01010003), ("versionCode", 0x0101021b),
                  ("versionName", 0x0101021c), ("minSdkVersion", 0x0101020c), ("targetSdkVersion", 0x01010270)]
    others = [NS, "android", "manifest", "package", "uses-sdk", "uses-permission", "application", "activity",
              "intent-filter", "action", "category", "android.intent.action.MAIN", "android.intent.category.LAUNCHER",
              "android.permission.INTERNET", "com.loingr.runner.template", "LOINGR_VERSION_PLACEHOLDER",
              "LOINGR_LABEL_PLACEHOLDER", "com.loingr.runner.MainActivity", "uses-permission"]
    seen = []; 
    for o in others:
        if o not in seen: seen.append(o)
    strings = [n for n, _ in attr_names] + seen
    idx = {s: i for i, s in enumerate(strings)}
    rmap = struct.pack('<HHI', 0x0180, 8, 8 + 4 * len(attr_names)) + b''.join(struct.pack('<I', r) for _, r in attr_names)

    def attr(ns, name, raw, dtype, data):
        return struct.pack('<iiiHBBI', ns, idx[name], raw, 8, 0, dtype, data & 0xFFFFFFFF)
    A = idx[NS]
    def start(name, attrs, line=1):
        body = struct.pack('<iiHHHHHH', -1, idx[name], 20, 20, len(attrs), 0, 0, 0) + b''.join(attrs)
        return struct.pack('<HHIII', 0x0102, 16, 16 + len(body), line, 0xFFFFFFFF) + body
    def end(name, line=1):
        return struct.pack('<HHIIIii', 0x0103, 16, 24, line, 0xFFFFFFFF, -1, idx[name])
    def sattr(ns, name, val): return attr(ns, name, idx[val], 3, idx[val])
    nodes = struct.pack('<HHIIIii', 0x0100, 16, 24, 1, 0xFFFFFFFF, idx["android"], A)
    nodes += start("manifest", [attr(A, "versionCode", -1, 0x10, 1), sattr(A, "versionName", "LOINGR_VERSION_PLACEHOLDER"),
                                sattr(-1, "package", "com.loingr.runner.template")])
    nodes += start("uses-sdk", [attr(A, "minSdkVersion", -1, 0x10, 24), attr(A, "targetSdkVersion", -1, 0x10, 34)]) + end("uses-sdk")
    nodes += start("uses-permission", [sattr(A, "name", "android.permission.INTERNET")]) + end("uses-permission")
    nodes += start("application", [sattr(A, "label", "LOINGR_LABEL_PLACEHOLDER"), attr(A, "icon", -1, 1, 0x7f010000)])
    nodes += start("activity", [sattr(A, "name", "com.loingr.runner.MainActivity")])
    nodes += start("intent-filter", []) + start("action", [sattr(A, "name", "android.intent.action.MAIN")]) + end("action")
    nodes += start("category", [sattr(A, "name", "android.intent.category.LAUNCHER")]) + end("category") + end("intent-filter")
    nodes += end("activity") + end("application") + end("manifest")
    nodes += struct.pack('<HHIIIii', 0x0101, 16, 24, 1, 0xFFFFFFFF, idx["android"], A)
    body = enc_pool(strings, utf8) + rmap + nodes
    return struct.pack('<HHI', 3, 8, 8 + len(body)) + body

def png(px):
    from PIL import Image
    b = io.BytesIO(); Image.new('RGBA', (px, px), (255, 200, 0, 255)).save(b, 'PNG'); return b.getvalue()

def make(path, utf8):
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('META-INF/MANIFEST.MF', 'Manifest-Version: 1.0\n')
        z.writestr('META-INF/CERT.SF', 'old'); z.writestr('META-INF/CERT.RSA', 'old')
        z.writestr('AndroidManifest.xml', build_manifest(utf8))
        z.writestr('classes.dex', b'dex\n035\0' + os.urandom(2000))
        z.writestr('resources.arsc', b'\x02\x00\x0c\x00' + os.urandom(1001))   # odd size on purpose
        for d, px in [('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)]:
            z.writestr(f'res/mipmap-{d}-v4/ic_launcher.png', png(px))
        z.writestr('assets/www/OLD.html', 'must be dropped')

if __name__ == '__main__':
    make(sys.argv[1], utf8=(sys.argv[2] == 'utf8'))
