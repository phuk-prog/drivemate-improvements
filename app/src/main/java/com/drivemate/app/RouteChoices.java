package com.drivemate.app;

/** Category 5 (Q21): a plain one-line difference between a route and the main route, e.g. "+3 min, 1.2 km shorter". */
final class RouteChoices {
    private RouteChoices() {}

    static String difference(double mainSeconds, double mainMetres, double altSeconds, double altMetres, boolean metric) {
        String time = AlternativeRoutes.slowerLabel(mainSeconds, altSeconds);
        double delta = altMetres - mainMetres;
        if (Math.abs(delta) < 200) return time;
        String dist = NavigationUnits.displayDistance(Math.abs(delta), metric);
        return time + ", " + dist + (delta < 0 ? " shorter" : " longer");
    }
}
