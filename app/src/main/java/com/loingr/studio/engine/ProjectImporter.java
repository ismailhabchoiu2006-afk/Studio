package com.loingr.studio.engine;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Imports a single HTML file or a ZIP, extracts it safely, finds the entry page and scans it. */
public final class ProjectImporter {
    private ProjectImporter() {}

    public static final long MAX_TOTAL_BYTES = 1L << 30;     // 1 GiB uncompressed
    public static final int MAX_FILES = 20000;
    private static final int MAX_LISTED = 25;

    public static final class Issue {
        public final String level;     // error | warn | info
        public final String code;
        public final String detail;

        Issue(String level, String code, String detail) {
            this.level = level;
            this.code = code;
            this.detail = detail;
        }
    }

    public static final class Result {
        public File webRoot;
        public String entry;
        public int fileCount;
        public long totalBytes;
        public String title;
        public final List<Issue> issues = new ArrayList<>();

        public boolean hasErrors() {
            for (Issue i : issues) if ("error".equals(i.level)) return true;
            return false;
        }
    }

    // ----------------------------------------------------------------------------- public API

    public static Result importHtml(InputStream in, File workDir) throws IOException {
        Result r = new Result();
        File root = fresh(workDir);
        File index = new File(root, "index.html");
        long n = copyLimited(in, index, MAX_TOTAL_BYTES);
        if (n < 0) { r.issues.add(new Issue("error", "TOO_LARGE", "")); return r; }
        if (n == 0) { r.issues.add(new Issue("error", "EMPTY", "")); return r; }
        finish(r, root);
        return r;
    }

    public static Result importZip(InputStream in, File workDir) throws IOException {
        Result r = new Result();
        File root = fresh(workDir);
        String rootCanon = root.getCanonicalPath() + File.separator;
        long total = 0;
        int files = 0;
        BufferedInputStream bin = new BufferedInputStream(in, 8192);
        bin.mark(8);
        byte[] magic = new byte[4];
        int got = 0, k;
        while (got < 4 && (k = bin.read(magic, got, 4 - got)) > 0) got += k;
        bin.reset();
        if (got < 4 || magic[0] != 'P' || magic[1] != 'K' || (magic[2] != 3 && magic[2] != 5)) {
            r.issues.add(new Issue("error", "BAD_ZIP", "not a ZIP archive"));
            return r;
        }
        try (ZipInputStream zin = new ZipInputStream(bin, StandardCharsets.UTF_8)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String raw = e.getName().replace('\\', '/');
                if (e.isDirectory() || isJunk(raw)) continue;
                String norm = normalize(raw);
                if (norm == null) { r.issues.add(new Issue("error", "UNSAFE_PATH", raw)); return r; }
                if (++files > MAX_FILES) { r.issues.add(new Issue("error", "TOO_MANY_FILES", "")); return r; }
                File target = new File(root, norm);
                if (!target.getCanonicalPath().startsWith(rootCanon)) {
                    r.issues.add(new Issue("error", "UNSAFE_PATH", raw));
                    return r;
                }
                File parent = target.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
                long n = copyLimited(zin, target, MAX_TOTAL_BYTES - total);
                if (n < 0) { r.issues.add(new Issue("error", "TOO_LARGE", "")); return r; }
                total += n;
            }
        } catch (java.util.zip.ZipException | IllegalArgumentException ex) {
            r.issues.add(new Issue("error", "BAD_ZIP", String.valueOf(ex.getMessage())));
            return r;
        }
        if (files == 0) { r.issues.add(new Issue("error", "EMPTY", "")); return r; }
        finish(r, root);
        return r;
    }

    // ------------------------------------------------------------------------------- internals

    private static File fresh(File workDir) throws IOException {
        deleteRecursive(workDir);
        File root = new File(workDir, "extracted");
        if (!root.mkdirs()) throw new IOException("Cannot create " + root);
        return root;
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Copies at most {@code limit} bytes; returns -1 when the limit is exceeded. */
    private static long copyLimited(InputStream in, File target, long limit) throws IOException {
        byte[] buf = new byte[1 << 16];
        long total = 0;
        try (OutputStream out = new FileOutputStream(target)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) return -1;
                out.write(buf, 0, n);
            }
        }
        return total;
    }

    private static boolean isJunk(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.startsWith("__macosx/") || l.contains("/__macosx/") || l.endsWith("/.ds_store") || l.equals(".ds_store")
                || l.endsWith("/thumbs.db") || l.equals("thumbs.db") || l.endsWith("/desktop.ini") || l.equals("desktop.ini");
    }

    /** Returns a clean relative path or null when the path is unsafe. */
    static String normalize(String raw) {
        if (raw.startsWith("/") || raw.indexOf(':') >= 0) return null;
        List<String> out = new ArrayList<>();
        for (String seg : raw.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..") || seg.length() > 255) return null;
            for (int i = 0; i < seg.length(); i++) if (seg.charAt(i) < 0x20) return null;
            out.add(seg);
        }
        return out.isEmpty() ? null : String.join("/", out);
    }

    private static void listFiles(File dir, String prefix, List<String> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        Arrays.sort(kids, Comparator.comparing(File::getName));
        for (File k : kids) {
            String rel = prefix.isEmpty() ? k.getName() : prefix + "/" + k.getName();
            if (k.isDirectory()) listFiles(k, rel, out); else out.add(rel);
        }
    }

    private static int depth(String p) {
        int d = 0;
        for (int i = 0; i < p.length(); i++) if (p.charAt(i) == '/') d++;
        return d;
    }

    private static boolean isHtml(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".html") || l.endsWith(".htm");
    }

    private static void finish(Result r, File extracted) throws IOException {
        List<String> all = new ArrayList<>();
        listFiles(extracted, "", all);
        List<String> html = new ArrayList<>(), index = new ArrayList<>();
        for (String p : all) {
            if (!isHtml(p)) continue;
            html.add(p);
            String base = p.substring(p.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (base.equals("index.html") || base.equals("index.htm")) index.add(p);
        }
        Comparator<String> byDepth = Comparator.<String>comparingInt(ProjectImporter::depth).thenComparing(Comparator.naturalOrder());
        String chosen;
        if (!index.isEmpty()) {
            index.sort(byDepth);
            chosen = index.get(0);
            if (index.size() > 1 && depth(index.get(1)) == depth(chosen)) {
                r.issues.add(new Issue("warn", "MULTI_INDEX", index.get(0) + ", " + index.get(1)));
            }
        } else if (!html.isEmpty()) {
            html.sort(byDepth);
            chosen = html.get(0);
            r.issues.add(new Issue("warn", "NO_INDEX", chosen));
        } else {
            r.issues.add(new Issue("error", "NO_HTML", ""));
            return;
        }
        int slash = chosen.lastIndexOf('/');
        r.webRoot = slash < 0 ? extracted : new File(extracted, chosen.substring(0, slash));
        r.entry = chosen.substring(slash + 1);

        List<String> inRoot = new ArrayList<>();
        listFiles(r.webRoot, "", inRoot);
        r.fileCount = inRoot.size();
        for (String p : inRoot) r.totalBytes += new File(r.webRoot, p).length();
        if (all.size() > inRoot.size()) {
            r.issues.add(new Issue("warn", "FILES_OUTSIDE_ROOT", String.valueOf(all.size() - inRoot.size())));
        }
        r.title = readTitle(new File(r.webRoot, r.entry));
        scan(r, inRoot);
    }

    private static String readTitle(File f) {
        try {
            byte[] b = Files.readAllBytes(f.toPath());
            String s = new String(b, 0, Math.min(b.length, 65536), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(s);
            if (m.find()) {
                String t = m.group(1).replaceAll("\\s+", " ").trim();
                t = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
                if (!t.isEmpty()) return t.length() > 60 ? t.substring(0, 60) : t;
            }
        } catch (IOException ignored) { /* title is optional */ }
        return null;
    }

    // ----------------------------------------------------------------------------------- scan

    private static final Pattern ATTR = Pattern.compile(
            "(?:src|href|poster|data-src)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_URL = Pattern.compile(
            "url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_IMPORT = Pattern.compile(
            "@import\\s+(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);

    private static void scan(Result r, List<String> relFiles) throws IOException {
        String rootCanon = r.webRoot.getCanonicalPath();
        Set<String> remoteHosts = new TreeSet<>();
        int[] remoteCount = {0};
        int listed = 0, suppressed = 0, serverFiles = 0;
        for (String rel : relFiles) {
            String l = rel.toLowerCase(Locale.ROOT);
            if (l.endsWith(".php") || l.endsWith(".asp") || l.endsWith(".aspx") || l.endsWith(".jsp") || l.endsWith(".cgi")) serverFiles++;
            boolean isHtml = isHtml(l), isCss = l.endsWith(".css");
            if (!isHtml && !isCss) continue;
            File f = new File(r.webRoot, rel);
            if (f.length() > 8L * 1024 * 1024) continue;
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            List<String> refs = new ArrayList<>();
            if (isHtml) collect(ATTR, text, refs, 2);
            collect(CSS_URL, text, refs, 3);
            if (isCss) collect(CSS_IMPORT, text, refs, 2);
            for (String ref : refs) {
                String problem = check(ref, f, r.webRoot, rootCanon, remoteHosts, remoteCount);
                if (problem == null) continue;
                if (listed < MAX_LISTED) {
                    String[] pr = problem.split(":", 2);
                    r.issues.add(new Issue("warn", pr[0], rel + " \u2192 " + pr[1]));
                    listed++;
                } else {
                    suppressed++;
                }
            }
        }
        if (suppressed > 0) r.issues.add(new Issue("info", "MORE_ISSUES", String.valueOf(suppressed)));
        if (remoteCount[0] > 0) {
            List<String> hosts = new ArrayList<>(remoteHosts);
            String shown = String.join(", ", hosts.subList(0, Math.min(5, hosts.size())));
            r.issues.add(new Issue("warn", "REMOTE_REF", remoteCount[0] + " | " + shown));
        }
        if (serverFiles > 0) r.issues.add(new Issue("warn", "SERVER_FILES", String.valueOf(serverFiles)));
    }

    private static void collect(Pattern p, String text, List<String> out, int groups) {
        Matcher m = p.matcher(text);
        while (m.find()) {
            for (int g = 1; g <= groups; g++) {
                String v = m.group(g);
                if (v != null) { out.add(v); break; }
            }
        }
    }

    /** Returns null when fine, else "CODE:detail". */
    private static String check(String ref, File from, File webRoot, String rootCanon, Set<String> hosts, int[] remoteCount)
            throws IOException {
        String r = ref.trim();
        if (r.isEmpty() || r.startsWith("#") || r.contains("${") || r.contains("{{") || r.contains("<%") || r.contains("<?")) return null;
        String low = r.toLowerCase(Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("//")) {
            remoteCount[0]++;
            String h = r.replaceFirst("^(?i)(https?:)?//", "");
            int end = h.length();
            for (char c : new char[]{'/', '?', '#'}) { int i = h.indexOf(c); if (i >= 0 && i < end) end = i; }
            hosts.add(h.substring(0, end));
            return null;
        }
        if (low.matches("^[a-z][a-z0-9+.\\-]*:.*")) return null;     // data:, mailto:, javascript: ...
        int cut = r.length();
        for (char c : new char[]{'?', '#'}) { int i = r.indexOf(c); if (i >= 0 && i < cut) cut = i; }
        String path = r.substring(0, cut);
        if (path.isEmpty()) return null;
        try {
            path = URLDecoder.decode(path.replace("+", "%2B"), "UTF-8");
        } catch (IllegalArgumentException ex) {
            return null;
        }
        boolean abs = path.startsWith("/");
        File target = new File(abs ? webRoot : from.getParentFile(), abs ? path.substring(1) : path);
        String canon = target.getCanonicalPath();
        if (!canon.equals(rootCanon) && !canon.startsWith(rootCanon + File.separator)) return "OUTSIDE_ROOT:" + ref;
        if (target.exists()) return null;
        return resolveIgnoreCase(abs ? webRoot : from.getParentFile(), abs ? path.substring(1) : path)
                ? "CASE_MISMATCH:" + ref : "MISSING_REF:" + ref;
    }

    /** True when the path exists if every segment is matched ignoring case. */
    private static boolean resolveIgnoreCase(File base, String path) {
        File cur = base;
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) { cur = cur.getParentFile(); if (cur == null) return false; continue; }
            String[] names = cur.list();
            if (names == null) return false;
            File next = null;
            for (String n : names) if (n.equalsIgnoreCase(seg)) { next = new File(cur, n); break; }
            if (next == null) return false;
            cur = next;
        }
        return true;
    }
}
