package com.drivemate.app;

/** Comparison item 4.2 and 4.4: map age, GPS and traffic age in one line, plus a clear no-signal note. */
final class ConfidenceLine {
    private ConfidenceLine() {}

    static String line(String mapAge, String gps, long trafficAgeMinutes, boolean online) {
        StringBuilder b = new StringBuilder();
        if (mapAge != null && !mapAge.isEmpty()) b.append(mapAge.replace("Map data is", "Map").trim());
        if (gps != null && !gps.isEmpty()) { if (b.length() > 0) b.append(" · "); b.append("GPS ").append(gps); }
        if (!online) { if (b.length() > 0) b.append(" · "); b.append("works with no signal, no live traffic"); }
        else if (trafficAgeMinutes >= 0) { if (b.length() > 0) b.append(" · "); b.append("incidents checked ").append(trafficAgeMinutes <= 0 ? "just now" : trafficAgeMinutes + " min ago"); }
        return b.toString();
    }
}
