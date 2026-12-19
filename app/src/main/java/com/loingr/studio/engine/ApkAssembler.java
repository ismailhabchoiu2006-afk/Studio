package com.loingr.studio.engine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Turns the prebuilt "runner" template APK + a web project into an UNSIGNED, aligned APK:
 *  - patches package / label / versionName / versionCode in the binary manifest,
 *  - optionally replaces the launcher icons,
 *  - embeds the web files under assets/www and the runtime config as assets/loingr_config.json,
 *  - drops the template's old signature (META-INF).
 */
public final class ApkAssembler {
    private ApkAssembler() {}

    public static final String PLACEHOLDER_PACKAGE = "com.loingr.runner.template";
    public static final String PLACEHOLDER_LABEL = "LOINGR_LABEL_PLACEHOLDER";
    public static final String PLACEHOLDER_VERSION = "LOINGR_VERSION_PLACEHOLDER";
    public static final String INTERNET_PERMISSION = "android.permission.INTERNET";
    public static final String DISABLED_PERMISSION = "com.loingr.runner.permission.UNUSED";

    public interface Progress {
        void onProgress(int percent, String stage);
    }

    private static final Pattern ICON = Pattern.compile("^res/mipmap-(m|h|xh|xxh|xxxh)dpi(-v\\d+)?/ic_launcher\\.png$");
    private static final Set<String> STORED_EXT = new HashSet<>(Arrays.asList(
            "png", "jpg", "jpeg", "gif", "webp", "avif", "heic", "mp3", "mp4", "m4a", "aac", "ogg", "opus", "webm",
            "mkv", "mov", "flac", "woff", "woff2", "zip", "gz", "7z", "apk", "jar"));

    /** @return number of web files embedded */
    public static int assemble(File template, File webRoot, String entry, AppOptions o, File out, File tmpDir,
                               Progress progress) throws ApkException, IOException {
        List<String> problems = o.validate();
        if (!problems.isEmpty()) throw new ApkException("OPTIONS", "Invalid options: " + problems);
        if (!new File(webRoot, entry).isFile()) throw new ApkException("ENTRY", "Entry file not found: " + entry);
        if (!tmpDir.isDirectory() && !tmpDir.mkdirs()) throw new IOException("Cannot create " + tmpDir);
        progress.onProgress(5, "prepare");

        try (ZipFile zf = new ZipFile(template)) {
            ZipEntry mf = zf.getEntry("AndroidManifest.xml");
            if (mf == null || zf.getEntry("classes.dex") == null || zf.getEntry("resources.arsc") == null) {
                throw new ApkException("TEMPLATE", "Runner template is incomplete (manifest/dex/arsc missing)");
            }
            progress.onProgress(12, "manifest");
            Map<String, String> rep = new HashMap<>();
            rep.put(PLACEHOLDER_PACKAGE, o.packageName);
            rep.put(PLACEHOLDER_LABEL, o.appName.trim());
            rep.put(PLACEHOLDER_VERSION, o.versionName);
            if (!o.allowInternet) rep.put(INTERNET_PERMISSION, DISABLED_PERMISSION);
            byte[] manifest = Axml.patchManifest(readAll(zf.getInputStream(mf)), rep, o.versionCode);

            try (ZipWriter zw = new ZipWriter(out, tmpDir)) {
                zw.add("AndroidManifest.xml", manifest, false);

                progress.onProgress(20, "icons");
                int icons = 0;
                List<String> names = new ArrayList<>();
                for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
                    ZipEntry e = en.nextElement();
                    String n = e.getName();
                    if (e.isDirectory() || n.equals("AndroidManifest.xml") || n.startsWith("META-INF/")
                            || n.startsWith("assets/www/") || n.equals("assets/loingr_config.json")) continue;
                    names.add(n);
                }
                Collections.sort(names);
                for (String n : names) {
                    byte[] data = null;
                    Matcher m = ICON.matcher(n);
                    if (o.icons != null && m.matches()) {
                        data = o.icons.get(m.group(1) + "dpi");
                        if (data != null) icons++;
                    }
                    if (data == null) data = readAll(zf.getInputStream(zf.getEntry(n)));
                    zw.add(n, data, n.equals("resources.arsc") || isStoredName(n));
                }
                if (o.icons != null && icons == 0) {
                    throw new ApkException("TEMPLATE_ICONS", "Template has no res/mipmap-*/ic_launcher.png to replace");
                }

                zw.add("assets/loingr_config.json", o.toRunnerJson(entry).getBytes(StandardCharsets.UTF_8), false);

                List<String> files = new ArrayList<>();
                walk(webRoot, "", files);
                files.sort(Comparator.naturalOrder());
                int done = 0;
                for (String rel : files) {
                    zw.addFile("assets/www/" + rel, new File(webRoot, rel), isStoredName(rel));
                    done++;
                    if (done % 10 == 0 || done == files.size()) {
                        progress.onProgress(25 + (int) (60L * done / files.size()), "assets");
                    }
                }
                progress.onProgress(88, "finalize");
                zw.close();                      // idempotent; needed before inspecting
                ApkInspector.requireInstallable(out);
                return files.size();
            }
        } catch (java.util.zip.ZipException e) {
            throw new ApkException("TEMPLATE", "Runner template is not a valid ZIP: " + e.getMessage(), e);
        }
    }

    private static boolean isStoredName(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && STORED_EXT.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static void walk(File dir, String prefix, List<String> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            String rel = prefix.isEmpty() ? k.getName() : prefix + "/" + k.getName();
            if (k.isDirectory()) walk(k, rel, out); else out.add(rel);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = i.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }
}
