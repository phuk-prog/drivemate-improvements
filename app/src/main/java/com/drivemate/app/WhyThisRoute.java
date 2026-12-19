package com.drivemate.app;

/** Comparison item 4.1: one plain line saying why the main route was chosen, from times and lengths we already hold. */
final class WhyThisRoute {
    private WhyThisRoute() {}

    /** @param mainSeconds main route; @param altSeconds the quickest other route, or NaN when none was found. */
    static String line(double mainSeconds, double mainMetres, double altSeconds, double altMetres, boolean metric) {
        if (!(mainSeconds > 0)) return "";
        if (!Double.isFinite(altSeconds) || !(altSeconds > 0)) return "Chosen: the only route found over verified roads.";
        double quicker = altSeconds - mainSeconds;
        String time = quicker >= 60 ? Math.round(quicker / 60) + " min quicker than the next route"
                : "about the same time as the next route";
        double delta = altMetres - mainMetres;
        String dist = Math.abs(delta) < 200 ? ""
                : ", " + NavigationUnits.displayDistance(Math.abs(delta), metric) + (delta > 0 ? " shorter" : " longer");
        return "Chosen: " + time + dist + ".";
    }
}
