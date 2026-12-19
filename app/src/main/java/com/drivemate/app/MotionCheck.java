package com.drivemate.app;

/**
 * A second opinion before calling the car off its route: where do the car's own speed and course say it went since
 * it was last matched? In streets with tall buildings GPS positions jump tens of metres while speed and course,
 * which come from a different measurement, stay good. A real turn changes the course, so it is not held back.
 * Pure Java so it can be tested.
 */
final class MotionCheck {
    /** How long the car's motion is trusted on its own after the last matched position. */
    static final long TRUST_MS = 15_000L;
    /** Motion counts as "still on the route" only well inside the 40 m that counts as off it. */
    static final double ON_ROUTE_METRES = 18;
    private GeoMath.Point anchor;
    private long anchoredAt, lastAt;
    private double east, north;

    /** A confident match: the motion starts again from the matched place on the route. */
    void matched(GeoMath.Point onRoute, long time) {
        anchor = onRoute; anchoredAt = lastAt = time; east = north = 0;
    }

    /** One fix that was not a confident match. Course is in degrees, NaN when the phone gave none. */
    void moved(long time, float speed, double course) {
        if (anchor == null) return;
        double seconds = (time - lastAt) / 1000.0;
        lastAt = time;
        // A gap, or movement in an unknown direction: the motion says nothing any more.
        if (seconds < 0 || seconds > 3 || !Float.isFinite(speed) || speed < 0 || speed >= 2 && !Double.isFinite(course)) {
            anchor = null; return;
        }
        if (speed < 2 && !Double.isFinite(course)) return;
        east += speed * seconds * Math.sin(Math.toRadians(course));
        north += speed * seconds * Math.cos(Math.toRadians(course));
    }

    /** Whether the car's own motion still follows the route. False whenever it cannot tell. */
    boolean stillOnRoute(RouteProjectionIndex route, long time) {
        if (anchor == null || time - anchoredAt > TRUST_MS) return false;
        GeoMath.Point reckoned = new GeoMath.Point(anchor.lat + north / 111195,
                anchor.lon + east / (111195 * Math.cos(Math.toRadians(anchor.lat))));
        return route.project(reckoned).offRouteMetres <= ON_ROUTE_METRES;
    }
}
