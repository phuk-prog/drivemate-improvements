package com.drivemate.app;

import java.util.Locale;

/** Plain-English route messages for drivers; technical detail stays in diagnostics. Pure Java. */
final class RouteMessages {
    private RouteMessages() { }

    static final String OUTSIDE_COVERAGE =
            "No installed routing area covers this journey. Download an area covering the whole route in Settings → Offline maps. A visual map alone does not enable routing.";
    static final String AVOIDANCE_UNAVAILABLE =
            "This routing map cannot apply road avoidance. Use a regional map with road tags, or clear the avoidance choices and review a new route.";
    static final String AVOIDANCE_NO_ROUTE =
            "No route satisfies your road avoidance choices within installed coverage. Review those choices or choose another destination.";
    static final String NO_ROAD_NEAR =
            "Couldn't find a road near that place. Try a nearby street or a postcode.";
    static final String ALREADY_THERE = "You're already at this destination.";
    static final String GENERIC = "Couldn't plan a route just now. Check the destination and try again.";

    /** Message for a failed route; {@code coverage} when the engine reported it is outside its map. */
    static String friendly(String raw, boolean coverage, boolean online) {
        String m = raw == null ? "" : raw.toLowerCase(Locale.UK);
        if(m.contains("route avoidance needs")||m.contains("cannot apply avoidance"))return AVOIDANCE_UNAVAILABLE;
        if(m.contains("selected road avoidance")||m.contains("road avoidance choices"))return AVOIDANCE_NO_ROUTE;
        if (m.contains("same snapped junction")) return ALREADY_THERE;
        if (m.contains("too far from") || m.contains("no snap") || m.contains("nearest")) return NO_ROAD_NEAR;
        if (coverage || m.contains("coverage") || m.contains("regional") || m.contains("pilot limits")
                || m.contains("boundary") || m.contains("outside"))
            return OUTSIDE_COVERAGE;
        if (m.contains("internet") || m.contains("network") || m.contains("timeout") || m.contains("unable to resolve"))
            return "No internet connection. Connect and try again.";
        return GENERIC;
    }

    /** Closer than this is simply the road outside the place. */
    static final double SHORT_METRES = 150;

    /** A warning for a route that cannot legally get to one of its ends; empty when it can. */
    static String stopsShort(double startMetres, double endMetres) {
        String out = "";
        if (endMetres > SHORT_METRES)
            out = "Route stops " + distance(endMetres) + " short: no legal road closer to your destination";
        if (startMetres > SHORT_METRES)
            out += (out.isEmpty() ? "" : ". ") + "Route starts " + distance(startMetres) + " away: no legal road closer to you";
        return out;
    }

    /** Set from the Units setting. Miles and yards unless the driver chose kilometres. */
    static volatile boolean metric = false;

    private static String distance(double metres) {
        if (!metric) return NavigationUnits.displayDistance(metres, false);
        return metres < 950 ? Math.round(metres / 50) * 50 + " m" : String.format(Locale.UK, "%.1f km", metres / 1000);
    }

    /** Short traffic note for the route summary. */
    static String traffic(boolean live,long fetched,long now){
        return " · "+TrafficTimingPolicy.label(live,fetched,now);
    }
    static String traffic(boolean live) { return live ? " · live traffic" : " · no live traffic"; }
}
