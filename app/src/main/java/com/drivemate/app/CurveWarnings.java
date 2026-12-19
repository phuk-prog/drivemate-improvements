package com.drivemate.app;

import java.util.ArrayList;
import java.util.List;

/**
 * Comparison item 3.2 (Waze sharp-curve warning), worked out from the route's own shape, so it needs no new map data.
 * A bend only counts inside one road (same way id all the way round); a turn onto another road is a manoeuvre, not a bend.
 */
final class CurveWarnings {
    private CurveWarnings() {}

    static final String LABEL = "Sharp bend";
    static final double MIN_TURN_DEGREES = 70, SPAN_METRES = 25, MERGE_METRES = 80;

    static List<RouteRoadsideAwareness.Event> find(List<GeoMath.Point> points, List<Long> ways) {
        List<RouteRoadsideAwareness.Event> out = new ArrayList<>();
        if (points == null || ways == null || points.size() < 3 || ways.size() + 1 != points.size()) return out;
        int n = points.size();
        double[] d = new double[n];
        for (int i = 1; i < n; i++) d[i] = d[i - 1] + GeoMath.distance(points.get(i - 1), points.get(i));
        double bestTurn = 0, bestAt = -1;
        for (int i = 1; i < n - 1; i++) {
            int a = i, c = i;
            while (a > 0 && d[i] - d[a] < SPAN_METRES) a--;
            while (c < n - 1 && d[c] - d[i] < SPAN_METRES) c++;
            if (d[i] - d[a] < SPAN_METRES * 0.6 || d[c] - d[i] < SPAN_METRES * 0.6) continue;
            boolean sameRoad = true;
            for (int s = a; s < c && sameRoad; s++) if (!ways.get(s).equals(ways.get(a))) sameRoad = false;
            if (!sameRoad) continue;
            double b1 = GeoMath.bearingDegrees(points.get(a), points.get(i)), b2 = GeoMath.bearingDegrees(points.get(i), points.get(c));
            double turn = Math.abs(((b2 - b1) % 360 + 540) % 360 - 180);
            if (turn < MIN_TURN_DEGREES) continue;
            if (bestAt >= 0 && d[i] - bestAt > MERGE_METRES) { out.add(new RouteRoadsideAwareness.Event(-1_000_000L - out.size(), bestAt, LABEL)); bestTurn = 0; bestAt = -1; }
            if (turn > bestTurn) { bestTurn = turn; bestAt = d[i]; }
        }
        if (bestAt >= 0) out.add(new RouteRoadsideAwareness.Event(-1_000_000L - out.size(), bestAt, LABEL));
        return out;
    }
}
