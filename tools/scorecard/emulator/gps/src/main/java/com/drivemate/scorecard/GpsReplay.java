package com.drivemate.scorecard;

import android.app.Activity;
import android.app.Instrumentation;
import android.location.Location;
import android.location.LocationManager;
import android.location.provider.ProviderProperties;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.file.Files;
import java.util.ArrayList;

/** Play an artificial 1 Hz route on the API 34 test emulator, independent of host-side diagnostics. */
public final class GpsReplay extends Instrumentation {
    private int limit;
    private static final String GPS = LocationManager.GPS_PROVIDER;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        limit = Integer.parseInt(args.getString("limit"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        LocationManager manager = getContext().getSystemService(LocationManager.class);
        boolean installed = false;
        int status = Activity.RESULT_CANCELED;
        try {
            ArrayList<String[]> rows = new ArrayList<>();
            try (BufferedReader in = new BufferedReader(new FileReader(new File(getContext().getFilesDir(), "trace.csv")))) {
                String s;
                while ((s = in.readLine()) != null && rows.size() < limit) rows.add(s.split(","));
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("Empty GPS trace");
            manager.addTestProvider(GPS, new ProviderProperties.Builder()
                    .setHasSatelliteRequirement(true).setHasBearingSupport(true).setHasSpeedSupport(true)
                    .setAccuracy(ProviderProperties.ACCURACY_FINE).build());
            installed = true;
            manager.setTestProviderEnabled(GPS, true);
            long start = SystemClock.elapsedRealtime();
            int fixes = 0;
            long maxLag = 0;
            for (int i = 0; i < rows.size(); i++) {
                String[] r = rows.get(i);
                long due = start + i * 1000L;
                SystemClock.sleep(Math.max(0L, due - SystemClock.elapsedRealtime()));
                maxLag = Math.max(maxLag, SystemClock.elapsedRealtime() - due);
                if ("0".equals(r[6])) continue;  // No stale provider repeats while inside a tunnel.
                Location loc = new Location(GPS);
                loc.setLatitude(Double.parseDouble(r[1]));
                loc.setLongitude(Double.parseDouble(r[2]));
                loc.setAccuracy(Float.parseFloat(r[3]));
                loc.setSpeed(Float.parseFloat(r[4]));
                loc.setBearing(Float.parseFloat(r[5]));
                loc.setTime(System.currentTimeMillis());
                loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                manager.setTestProviderLocation(GPS, loc);
                fixes++;
            }
            SystemClock.sleep(1000);
            File dir = getContext().getFilesDir();
            Files.write(new File(dir, "finished").toPath(), "ready".getBytes());
            File release = new File(dir, "release");
            long deadline = SystemClock.elapsedRealtime() + 45000;
            while (!release.exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
            if (!release.exists()) throw new IllegalStateException("No final emulator position");
            result.putString("replay", rows.size() + "," + fixes + "," + maxLag);
            status = Activity.RESULT_OK;
        } catch (Exception e) {
            result.putString("error", e.toString());
        } finally {
            if (installed) manager.removeTestProvider(GPS);
            finish(status, result);
        }
    }
}
