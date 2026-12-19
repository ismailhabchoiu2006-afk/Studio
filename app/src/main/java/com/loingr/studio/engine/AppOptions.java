package com.loingr.studio.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Everything the user can customise for the generated app. */
public final class AppOptions {
    public String appName = "";
    public String packageName = "";
    public String versionName = "1.0.0";
    public int versionCode = 1;
    /** portrait | landscape | auto */
    public String orientation = "auto";
    public boolean fullscreen = false;
    public boolean showStatusBar = true;
    public boolean showNavBar = true;
    public boolean keepScreenOn = false;
    public boolean allowInternet = true;
    /** history | exit | disabled | double */
    public String backMode = "history";
    public String exitMessage = "Press back again to exit";
    /** density (mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi) -> PNG bytes; null keeps the template icon. */
    public Map<String, byte[]> icons = null;

    private static final Pattern PKG = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");
    private static final Pattern VERSION = Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._+\\-]{0,29}$");

    /** Returns the list of problems (empty when valid). Codes: NAME, PACKAGE, VERSION_NAME, VERSION_CODE. */
    public List<String> validate() {
        List<String> errs = new ArrayList<>();
        if (appName == null || appName.trim().isEmpty() || appName.length() > 60 || hasControl(appName)) errs.add("NAME");
        if (packageName == null || packageName.length() > 150 || !PKG.matcher(packageName).matches()) errs.add("PACKAGE");
        else if (packageName.startsWith("com.loingr.runner.template")) errs.add("PACKAGE");
        if (versionName == null || !VERSION.matcher(versionName).matches()) errs.add("VERSION_NAME");
        if (versionCode < 1) errs.add("VERSION_CODE");
        return errs;
    }

    private static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 0x20) return true;
        return false;
    }

    /** Runtime configuration read by the runner app from assets/loingr_config.json. */
    public String toRunnerJson(String entry) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"entry\":").append(js(entry)).append(',');
        sb.append("\"orientation\":").append(js(orientation)).append(',');
        sb.append("\"fullscreen\":").append(fullscreen).append(',');
        sb.append("\"statusBar\":").append(showStatusBar).append(',');
        sb.append("\"navBar\":").append(showNavBar).append(',');
        sb.append("\"keepScreenOn\":").append(keepScreenOn).append(',');
        sb.append("\"backMode\":").append(js(backMode)).append(',');
        sb.append("\"exitMessage\":").append(js(exitMessage));
        return sb.append('}').toString();
    }

    private static String js(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
