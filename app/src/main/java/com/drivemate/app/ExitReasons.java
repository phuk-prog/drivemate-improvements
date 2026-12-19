package com.drivemate.app;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Why DriveMate last closed, from Android's own record (Android 11 and later). A Java crash shows a dialog and is
 * caught by the crash log, but Android ending the app for memory, a native/graphics crash or a freeze closes it
 * silently. This reads those records on the next launch, keeps a short note on this phone (reason, time, memory, and
 * for native crashes or freezes the first lines of Android's trace, which hold code names only) and nothing is sent.
 */
final class ExitReasons {
    private static final String PREF_SEEN = "exit_reasons_seen_until";

    private ExitReasons() {}

    static File file(Context c) { return new File(c.getFilesDir(), "exit-reasons.txt"); }

    /** Plain words for Android's exit reason. */
    static String describe(int reason) {
        switch (reason) {
            case 1: return "the app closed itself";
            case 2: return "Android ended it for a signal";
            case 3: return "Android ended it to free memory";
            case 4: return "a Java crash";
            case 5: return "a native or graphics crash";
            case 6: return "it stopped responding (freeze)";
            case 7: return "it failed to start";
            case 8: return "a permission was changed";
            case 9: return "it used too much battery or CPU";
            case 10: return "the user asked to stop it";
            case 11: return "the user stopped it";
            case 12: return "a component it depends on closed";
            case 13: return "other";
            case 14: return "it was frozen by Android";
            case 15: return "a package state change";
            case 16: return "a package was updated";
            default: return "unknown (" + reason + ")";
        }
    }

    /** Endings a driver would call a crash: not closed by the user, the app, an update or a settings change. */
    static boolean unexpected(int reason) {
        return reason == 2 || reason == 3 || reason == 4 || reason == 5 || reason == 6 || reason == 7 || reason == 9 || reason == 13 || reason == 14;
    }

    /**
     * Reads new exit records since the last check and saves the unexpected ones.
     * @return a one-line notice for the newest unexpected ending, or null if there was none.
     */
    static String check(Context c) {
        if (Build.VERSION.SDK_INT < 30) return null;
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            SharedPreferences p = c.getSharedPreferences("drivemate_settings", Context.MODE_PRIVATE);
            long seen = p.getLong(PREF_SEEN, 0L), newest = seen;
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 8);
            String notice = null;
            for (int i = list.size() - 1; i >= 0; i--) {   // oldest first
                ApplicationExitInfo e = list.get(i);
                if (e.getTimestamp() <= seen) continue;
                newest = Math.max(newest, e.getTimestamp());
                if (!unexpected(e.getReason())) continue;
                String when = new SimpleDateFormat("d MMM HH:mm", Locale.UK).format(new Date(e.getTimestamp()));
                StringBuilder r = new StringBuilder();
                r.append(when).append(" · closed: ").append(describe(e.getReason()))
                        .append(" · ").append(e.getImportance() <= 100 ? "on screen" : "in background")
                        .append(" · memory ").append(e.getPss() / 1024).append(" MB (RSS ").append(e.getRss() / 1024).append(" MB)");
                String d = e.getDescription();
                if (d != null && !d.isEmpty()) r.append(" · ").append(d.length() > 160 ? d.substring(0, 160) : d);
                String trace = trace(e);
                if (!trace.isEmpty()) r.append(" · trace: ").append(trace);
                CrashLog.append(file(c), r.toString().replace('\n', ' '));
                notice = "DriveMate closed unexpectedly at " + when + ": " + describe(e.getReason()) + " · saved in Settings → Crash reports";
            }
            if (newest != seen) p.edit().putLong(PREF_SEEN, newest).apply();
            return notice;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** The first lines of Android's trace that name code (native frames, the abort message, Java frames). */
    private static String trace(ApplicationExitInfo e) {
        int reason = e.getReason();
        if (reason != 5 && reason != 6) return "";
        StringBuilder out = new StringBuilder();
        try (InputStream in = e.getTraceInputStream()) {
            if (in == null) return "";
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            int kept = 0, read = 0;
            for (String line; (line = r.readLine()) != null && kept < 24 && read < 4000; read++) {
                String t = line.trim();
                if (t.startsWith("signal ") || t.startsWith("Abort message") || t.startsWith("Cause:")
                        || t.startsWith("#") || (t.startsWith("at ") && kept < 24) || t.startsWith("\"main\"")) {
                    if (out.length() > 0) out.append(" | ");
                    out.append(t.length() > 200 ? t.substring(0, 200) : t);
                    kept++;
                }
            }
        } catch (Throwable ignored) { }
        return out.toString();
    }

    static List<String> read(Context c) { return CrashLog.read(file(c)); }

}
