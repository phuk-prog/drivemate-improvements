package com.drivemate.app;

import android.content.SharedPreferences;

/** Comparison item 4.8: the car park used last time near a place, kept on the phone only, shown first next time. */
final class ParkingMemory {
    private ParkingMemory() {}

    static String key(double lat, double lon) { return String.format(java.util.Locale.ROOT, "park_%.3f_%.3f", lat, lon); }

    static void remember(SharedPreferences p, GeoMath.Point place, GeoMath.Point park) {
        if (p == null || place == null || park == null) return;
        p.edit().putString(key(place.lat, place.lon), String.format(java.util.Locale.ROOT, "%.6f,%.6f", park.lat, park.lon)).apply();
    }

    static GeoMath.Point recall(SharedPreferences p, GeoMath.Point place) {
        if (p == null || place == null) return null;
        String v = p.getString(key(place.lat, place.lon), null);
        if (v == null) return null;
        try { String[] s = v.split(","); return new GeoMath.Point(Double.parseDouble(s[0]), Double.parseDouble(s[1])); }
        catch (RuntimeException e) { return null; }
    }
}
