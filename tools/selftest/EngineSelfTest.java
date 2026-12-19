import com.loingr.studio.engine.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import java.util.zip.*;

public class EngineSelfTest {
    static int fails = 0, passes = 0;
    static void check(boolean ok, String what) { if (ok) passes++; else fails++; System.out.println((ok ? "PASS  " : "FAIL  ") + what); }

    static byte[] zip(String[][] files) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (String[] f : files) { z.putNextEntry(new ZipEntry(f[0])); z.write(f[1].getBytes(StandardCharsets.UTF_8)); z.closeEntry(); }
        }
        return bo.toByteArray();
    }
    static boolean has(ProjectImporter.Result r, String code) { for (ProjectImporter.Issue i : r.issues) if (i.code.equals(code)) return true; return false; }
    static boolean hasDetail(ProjectImporter.Result r, String code, String part) { for (ProjectImporter.Issue i : r.issues) if (i.code.equals(code) && i.detail.contains(part)) return true; return false; }

    public static void main(String[] a) throws Exception {
        File out = new File(a[1]); ProjectImporter.deleteRecursive(out); out.mkdirs();

        // ---- certificate
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA"); g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        long now = System.currentTimeMillis();
        byte[] der = CertificateBuilder.selfSigned(kp, "STUDIO LOIN GR", "LOIN GR", now - 86400000L, now + 30L * 365 * 86400000L);
        Files.write(new File(out, "cert.der").toPath(), der);
        X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        c.verify(kp.getPublic());
        check(c.getSubjectX500Principal().getName().contains("STUDIO LOIN GR"), "cert parses, self-signature verifies, subject ok: " + c.getSubjectX500Principal());
        check(c.getNotAfter().getTime() > now + 29L * 365 * 86400000L, "cert validity ~30y (GeneralizedTime path): " + c.getNotAfter());

        // ---- importer: nested site
        byte[] z1 = zip(new String[][]{
            {"mysite/index.html", "<html><head><title> My &amp; Site </title><link rel=stylesheet href='css/style.css'></head><body>"
                + "<img src=\"img/logo.png\"><img src=\"IMG/Logo.png\"><script src=\"missing.js\"></script>"
                + "<script src=\"https://cdn.example.com/x.js\"></script><a href=\"#top\">t</a><a href=\"data:text/plain,hi\">d</a>"
                + "<img src=\"/img/logo.png\"><img src=\"../escape.png\"><img src=\"my%20pic.png\"></body></html>"},
            {"mysite/css/style.css", "body{background:url(../img/logo.png)} @font-face{src:url('font.woff2')} @import 'other.css';"},
            {"mysite/img/logo.png", "PNG"}, {"mysite/my pic.png", "PNG"},
            {"readme.txt", "x"}, {"__MACOSX/mysite/._index.html", "junk"}, {"mysite/.DS_Store", "junk"}});
        ProjectImporter.Result r = ProjectImporter.importZip(new ByteArrayInputStream(z1), new File(out, "w1"));
        check(!r.hasErrors() && "index.html".equals(r.entry) && r.webRoot.getName().equals("mysite"), "nested site: entry+webRoot detected");
        check(r.fileCount == 4, "file count 4 (junk dropped, readme outside root) -> " + r.fileCount);
        check("My & Site".equals(r.title), "title decoded -> " + r.title);
        check(hasDetail(r, "MISSING_REF", "missing.js") && hasDetail(r, "MISSING_REF", "font.woff2") && hasDetail(r, "MISSING_REF", "other.css"), "missing refs reported (html + css)");
        check(has(r, "CASE_MISMATCH"), "case mismatch reported");
        check(has(r, "REMOTE_REF") && hasDetail(r, "REMOTE_REF", "cdn.example.com"), "remote ref reported");
        check(hasDetail(r, "OUTSIDE_ROOT", "../escape.png"), "outside-root ref reported");
        check(!hasDetail(r, "MISSING_REF", "my%20pic") && !hasDetail(r, "MISSING_REF", "logo.png\n"), "percent-encoded + absolute refs resolve");
        check(has(r, "FILES_OUTSIDE_ROOT"), "files outside root reported");

        // ---- importer: attacks / failures
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"../evil.html", "x"}})), new File(out, "w2"));
        check(has(r, "UNSAFE_PATH") && r.hasErrors(), "zip-slip '../' rejected");
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"a/../../evil.html", "x"}})), new File(out, "w2"));
        check(has(r, "UNSAFE_PATH"), "zip-slip 'a/../../' rejected");
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"C:/evil.html", "x"}})), new File(out, "w2"));
        check(has(r, "UNSAFE_PATH"), "drive-letter path rejected");
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"a.txt", "x"}})), new File(out, "w3"));
        check(has(r, "NO_HTML") && r.hasErrors(), "zip without html -> NO_HTML");
        r = ProjectImporter.importZip(new ByteArrayInputStream("hello this is not a zip".getBytes()), new File(out, "w4"));
        check(has(r, "BAD_ZIP"), "garbage -> BAD_ZIP");
        r = ProjectImporter.importZip(new ByteArrayInputStream(new byte[0]), new File(out, "w4"));
        check(has(r, "BAD_ZIP"), "empty stream -> BAD_ZIP");
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"b/z.html", "<p>"}, {"a.html", "<p>"}})), new File(out, "w5"));
        check(!r.hasErrors() && has(r, "NO_INDEX") && "a.html".equals(r.entry), "no index.html -> shallowest html chosen + warning");
        r = ProjectImporter.importZip(new ByteArrayInputStream(zip(new String[][]{{"deep/x/index.html", "<p>"}, {"index.HTM", "<p>"}})), new File(out, "w6"));
        check("index.HTM".equals(r.entry), "shallowest index wins (case-insensitive)");
        r = ProjectImporter.importHtml(new ByteArrayInputStream("<html><img src=nope.png></html>".getBytes()), new File(out, "w7"));
        check(!r.hasErrors() && "index.html".equals(r.entry) && r.fileCount == 1, "single HTML import");
        r = ProjectImporter.importHtml(new ByteArrayInputStream(new byte[0]), new File(out, "w7"));
        check(has(r, "EMPTY"), "empty html -> EMPTY");

        // ---- assembler on both pool encodings
        for (String enc : new String[]{"utf8", "utf16"}) {
            File tpl = new File(a[0], "tpl_" + enc + ".apk");
            ProjectImporter.Result pr = ProjectImporter.importZip(new ByteArrayInputStream(z1), new File(out, "p_" + enc));
            // add a large-ish file + unicode name to exercise streaming/deflate/utf-8 flag
            Files.write(new File(pr.webRoot, "big.txt").toPath(), new String(new char[300000]).replace('\0', 'a').getBytes());
            Files.write(new File(pr.webRoot, "\u0645\u0644\u0641 \u0639\u0631\u0628\u064a.png").toPath(), new byte[]{1, 2, 3});
            AppOptions o = new AppOptions();
            o.appName = "\u062a\u0637\u0628\u064a\u0642 \u0627\u062e\u062a\u0628\u0627\u0631"; o.packageName = "com.loingr.app.my_site"; o.versionName = "2.5.1"; o.versionCode = 1234567;
            o.orientation = "landscape"; o.fullscreen = true; o.keepScreenOn = true; o.allowInternet = enc.equals("utf8");
            o.icons = new HashMap<>(); for (String d : new String[]{"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"}) o.icons.put(d, ("ICON-" + d).getBytes());
            File apk = new File(out, "out_" + enc + ".apk");
            int n = ApkAssembler.assemble(tpl, pr.webRoot, pr.entry, o, apk, new File(out, "tmp"), (p, s) -> {});
            check(n == 6, enc + ": assembled, embedded web files = " + n);
            byte[] mf = readEntry(apk, "AndroidManifest.xml");
            List<String> strs = Axml.readStrings(mf);
            check(strs.contains("com.loingr.app.my_site") && strs.contains("2.5.1") && strs.contains(o.appName) && !strs.contains("LOINGR_LABEL_PLACEHOLDER"), enc + ": manifest strings patched");
            check(Axml.readVersionCode(mf) == 1234567, enc + ": versionCode patched in place");
            check(strs.contains("android.permission.INTERNET") == o.allowInternet, enc + ": INTERNET permission " + (o.allowInternet ? "kept" : "neutralised"));
            ApkInspector.requireInstallable(apk);
            Map<String, ApkInspector.Entry> m = ApkInspector.read(apk);
            check(!m.containsKey("META-INF/CERT.RSA") && !m.containsKey("assets/www/OLD.html"), enc + ": old signature + stale assets dropped");
            check(new String(readEntry(apk, "res/mipmap-xhdpi-v4/ic_launcher.png")).equals("ICON-xhdpi"), enc + ": icons replaced");
            check(new String(readEntry(apk, "assets/loingr_config.json")).contains("\"orientation\":\"landscape\""), enc + ": runner config embedded");
            boolean aligned = true; for (ApkInspector.Entry e : m.values()) if (e.method == 0 && e.dataOffset % 4 != 0) aligned = false;
            check(aligned, enc + ": every STORED entry 4-byte aligned");
        }
        // template with missing placeholder -> explicit error
        try {
            Axml.patchManifest(readEntry(new File(a[0], "tpl_utf8.apk"), "AndroidManifest.xml"), Map.of("NOT_THERE", "x"), 1);
            check(false, "missing placeholder must throw");
        } catch (ApkException e) { check(e.code.equals("MANIFEST_PLACEHOLDER"), "missing placeholder -> " + e.code); }
        try { Axml.patchManifest("garbage garbage garbage".getBytes(), Map.of(), 1); check(false, "garbage manifest must throw"); }
        catch (ApkException e) { check(e.code.equals("MANIFEST_PARSE"), "garbage manifest -> " + e.code); }
        AppOptions bad = new AppOptions(); bad.appName = ""; bad.packageName = "Com.Bad"; bad.versionCode = 0;
        check(bad.validate().containsAll(List.of("NAME", "PACKAGE", "VERSION_CODE")), "option validation: " + bad.validate());

        System.out.println("\n" + passes + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    static byte[] readEntry(File apk, String name) throws IOException {
        try (ZipFile z = new ZipFile(apk)) { return z.getInputStream(z.getEntry(name)).readAllBytes(); }
    }
}
