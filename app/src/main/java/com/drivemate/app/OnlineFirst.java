package com.drivemate.app;

import java.util.List;

/**
 * Optional online fallback (TomTom by default, see {@link OnlineServices}) after DriveMate has no local result and the owner has consented. Every method returns
 * null on any failure, never throws. Callers use NativeFirst to avoid unnecessary network requests.
 */
final class OnlineFirst {
    private OnlineFirst() { }

    /** Last failure text for the status line; empty when the last call worked. */
    static volatile String lastProblem = "";

    /** The outside service in use. DriveMate's own search and routing never depend on it. */
    static volatile OnlineServices services = new OnlineServices.TomTom();

    static boolean usable(String key) { return key != null && !key.trim().isEmpty() && key.length() <= 256; }

    static List<Destination> search(String key, String query, GeoMath.Point near, boolean online) {
        if (!online || !usable(key)) return null;
        try {
            List<Destination> found = services.search(key, query, near, false, 0);
            lastProblem = "";
            return found == null || found.isEmpty() ? null : found;
        } catch (Exception e) {
            lastProblem = String.valueOf(e.getMessage());
            return null;
        }
    }

    static NavRoute route(String key, GeoMath.Point start, GeoMath.Point end, boolean online) {
        if (!online || !usable(key)) return null;
        try {
            NavRoute r = services.route(key, start, end);
            lastProblem = "";
            return r;
        } catch (Exception e) {
            lastProblem = String.valueOf(e.getMessage());
            return null;
        }
    }

    /** Live traffic incidents around a point; null on any failure or with no key. */
    static List<LiveTrafficIncidents.Event> incidents(String key, GeoMath.Point centre) {
        if (!usable(key)) return null;
        try { return services.liveIncidents(key, centre); } catch (Exception e) { return null; }
    }

    /** Live suggestions for a partly typed query; null on any failure. */
    static List<Destination> suggest(String key, String query, GeoMath.Point near) {
        if (!usable(key)) return null;
        try {
            List<Destination> found = services.search(key, query, near, true, 6);
            return found == null || found.isEmpty() ? null : found;
        } catch (Exception e) {
            return null;
        }
    }
}
