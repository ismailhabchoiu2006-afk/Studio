package com.loingr.runner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JsResult;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Generic runner: shows the embedded site (assets/www) in a WebView served from a virtual
 * https origin, so fetch(), ES modules, localStorage and relative URLs behave like on a real server.
 * Behaviour is driven by assets/loingr_config.json written by STUDIO LOIN GR.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.loingr.local";
    private static final int REQ_FILE = 4242;

    private WebView web;
    private String entry = "index.html";
    private String orientation = "auto";
    private boolean fullscreen = false, statusBar = true, navBar = true, keepOn = false;
    private String backMode = "history";
    private String exitMessage = "Press back again to exit";
    private long lastBack = 0;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        loadConfig();
        applyOrientation();
        if (keepOn) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        setupWebView();
        applySystemBars();
        web.loadUrl("https://" + HOST + "/" + Uri.encode(entry, "/"));
    }

    // ---------------------------------------------------------------------------------- config

    private void loadConfig() {
        try (InputStream in = getAssets().open("loingr_config.json")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            JSONObject j = new JSONObject(bo.toString("UTF-8"));
            entry = j.optString("entry", entry);
            orientation = j.optString("orientation", orientation);
            fullscreen = j.optBoolean("fullscreen", fullscreen);
            statusBar = j.optBoolean("statusBar", statusBar);
            navBar = j.optBoolean("navBar", navBar);
            keepOn = j.optBoolean("keepScreenOn", keepOn);
            backMode = j.optString("backMode", backMode);
            exitMessage = j.optString("exitMessage", exitMessage);
        } catch (Exception ignored) {
            // defaults are fine
        }
    }

    private void applyOrientation() {
        switch (orientation) {
            case "portrait":
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                break;
            case "landscape":
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                break;
            default:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        }
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars() {
        boolean hideStatus = fullscreen || !statusBar;
        boolean hideNav = fullscreen || !navBar;
        if (Build.VERSION.SDK_INT >= 28 && (hideStatus || hideNav)) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (hideStatus) c.hide(WindowInsets.Type.statusBars()); else c.show(WindowInsets.Type.statusBars());
            if (hideNav) c.hide(WindowInsets.Type.navigationBars()); else c.show(WindowInsets.Type.navigationBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            int f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (hideStatus) f |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            if (hideNav) f |= View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (hideStatus || hideNav) f |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            getWindow().getDecorView().setSystemUiVisibility(f);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applySystemBars();
    }

    // ---------------------------------------------------------------------------------- webview

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return openExternally(r.getUrl());
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(p.createIntent(), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public boolean onJsAlert(WebView v, String url, String msg, final JsResult res) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                        .setPositiveButton(android.R.string.ok, (d, i) -> res.confirm())
                        .setOnCancelListener(d -> res.cancel()).show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String url, String msg, final JsResult res) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                        .setPositiveButton(android.R.string.ok, (d, i) -> res.confirm())
                        .setNegativeButton(android.R.string.cancel, (d, i) -> res.cancel())
                        .setOnCancelListener(d -> res.cancel()).show();
                return true;
            }
        });

        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url.startsWith("http") && !url.contains(HOST)) openExternally(Uri.parse(url));
        });
    }

    /** @return true when the navigation was handled (leave the WebView alone). */
    private boolean openExternally(Uri u) {
        String scheme = u.getScheme();
        if (HOST.equals(u.getHost())) return false;
        if (scheme == null || scheme.equals("about") || scheme.equals("data") || scheme.equals("blob") || scheme.equals("javascript")) return false;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
            // nothing can open it
        }
        return true;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    // ---------------------------------------------------------------------- virtual origin server

    private InputStream openAsset(String path) {
        try {
            return getAssets().open(path, AssetManager.ACCESS_STREAMING);
        } catch (IOException e) {
            return null;
        }
    }

    private WebResourceResponse serve(WebResourceRequest req) {
        Uri u = req.getUrl();
        if (!HOST.equals(u.getHost())) return null;           // real network request
        String path = u.getPath();
        if (path == null || path.isEmpty() || path.equals("/")) path = "/" + entry;
        String rel = path.substring(1);
        for (String seg : rel.split("/")) if (seg.equals("..")) return notFound();
        InputStream is = openAsset("www/" + rel);
        if (is == null && rel.endsWith("/")) {
            rel = rel + "index.html";
            is = openAsset("www/" + rel);
        }
        if (is == null) return notFound();

        String mime = mimeFor(rel);
        String enc = (mime.startsWith("text/") || mime.endsWith("json") || mime.endsWith("xml")) ? "utf-8" : null;
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Accept-Ranges", "bytes");
        h.put("Cache-Control", "no-cache");

        String range = req.getRequestHeaders().get("Range");
        if (range != null && range.startsWith("bytes=")) {
            try {
                long total = is.available();
                String[] p = range.substring(6).split("-", 2);
                long start, end;
                if (p[0].isEmpty()) {
                    start = Math.max(0, total - Long.parseLong(p[1]));
                    end = total - 1;
                } else {
                    start = Long.parseLong(p[0]);
                    end = (p.length > 1 && !p[1].isEmpty()) ? Math.min(Long.parseLong(p[1]), total - 1) : total - 1;
                }
                if (start >= total || start > end) {
                    is.close();
                    h.put("Content-Range", "bytes */" + total);
                    return new WebResourceResponse(mime, null, 416, "Range Not Satisfiable", h, new ByteArrayInputStream(new byte[0]));
                }
                long skipped = 0;
                while (skipped < start) {
                    long n = is.skip(start - skipped);
                    if (n <= 0) break;
                    skipped += n;
                }
                h.put("Content-Range", "bytes " + start + "-" + end + "/" + total);
                h.put("Content-Length", String.valueOf(end - start + 1));
                return new WebResourceResponse(mime, null, 206, "Partial Content", h, new Bounded(is, end - start + 1));
            } catch (Exception e) {
                try { is.close(); } catch (IOException ignored) { /* reopen below */ }
                is = openAsset("www/" + rel);
                if (is == null) return notFound();
            }
        }
        return new WebResourceResponse(mime, enc, 200, "OK", h, is);
    }

    private static WebResourceResponse notFound() {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new ByteArrayInputStream("Not found".getBytes()));
    }

    private static String mimeFor(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "html": case "htm": return "text/html";
            case "js": case "mjs": return "text/javascript";
            case "css": return "text/css";
            case "json": case "map": return "application/json";
            case "webmanifest": return "application/manifest+json";
            case "wasm": return "application/wasm";
            case "svg": return "image/svg+xml";
            case "xml": return "application/xml";
            case "txt": return "text/plain";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            case "webp": return "image/webp";
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "ogg": case "oga": case "opus": return "audio/ogg";
            case "wav": return "audio/wav";
            case "mp4": return "video/mp4";
            case "webm": return "video/webm";
            default:
                String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return m != null ? m : "application/octet-stream";
        }
    }

    /** Stream limited to {@code left} bytes (for HTTP range responses). */
    private static final class Bounded extends FilterInputStream {
        private long left;

        Bounded(InputStream in, long left) {
            super(in);
            this.left = left;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int b = super.read();
            if (b >= 0) left--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    // --------------------------------------------------------------------------------- lifecycle

    @Override
    public void onBackPressed() {
        switch (backMode) {
            case "disabled":
                return;
            case "exit":
                finish();
                return;
            case "double":
                long now = SystemClock.elapsedRealtime();
                if (now - lastBack < 2000) {
                    finish();
                } else {
                    lastBack = now;
                    Toast.makeText(this, exitMessage, Toast.LENGTH_SHORT).show();
                }
                return;
            default:
                if (web.canGoBack()) web.goBack(); else finish();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
