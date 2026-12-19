package com.drivemate.app;

import android.app.Application;
import android.content.SharedPreferences;

import java.io.File;

/** Installs the opt-in crash log. Off until the driver turns it on in Settings; never sends anything. */
public final class DriveMateApplication extends Application {
    static File crashFile(android.content.Context c) { return new File(c.getFilesDir(), "crash-log.txt"); }

    @Override public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                SharedPreferences p = getSharedPreferences("drivemate_settings", MODE_PRIVATE);
                if (p.getBoolean(CrashLog.PREF_ENABLED, false)) {
                    String version = "unknown";
                    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
                    CrashLog.append(crashFile(this), CrashLog.format(error, version, System.currentTimeMillis()));
                }
            } catch (Throwable ignored) { }
            // Test builds only: a heap picture at the moment memory runs out, so the cause can be read afterwards.
            if (error instanceof OutOfMemoryError && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                try { android.os.Debug.dumpHprofData(new File(getFilesDir(), "oom.hprof").getPath()); } catch (Throwable ignored) { }
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }
}
