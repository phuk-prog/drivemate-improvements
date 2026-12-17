package com.drivemate.app;

import java.util.ArrayList;
import java.util.List;

/** Comparison item 3.6: find places along the rest of the route, not just around the car. */
final class AlongRoute {
    private AlongRoute() {}

    static final double MAX_OFF_ROUTE_METRES = 1500, MAX_LOOKAHEAD_METRES = 80000;

    /** Points on the remaining route to search around: spaced out, within the look-ahead, never more than five. */
    static List<GeoMath.Point> samples(List<GeoMath.Point> route, double alongMetres) {
        List<GeoMath.Point> out = new ArrayList<>();
        if (route == null || route.size() < 2) return out;
        double[] d = new double[route.size()];
        for (int i = 1; i < d.length; i++) d[i] = d[i - 1] + GeoMath.distance(route.get(i - 1), route.get(i));
        double end = Math.min(d[d.length - 1], alongMetres + MAX_LOOKAHEAD_METRES);
        double step = Math.max(5000, (end - alongMetres) / 5);
        double next = alongMetres + Math.min(3000, step / 2);
        for (int i = 0; i < d.length && out.size() < 5; i++) {
            if (d[i] >= next && d[i] <= end) { out.add(route.get(i)); next = d[i] + step; }
        }
        return out;
    }

    static final class Hit {
        final TomTomApi.Destination place; final double aheadMetres, offRouteMetres;
        Hit(TomTomApi.Destination p, double a, double o) { place = p; aheadMetres = a; offRouteMetres = o; }
        /** Rough extra driving: there and back from the route at town speed. Labelled "about". */
        int detourMinutes() { return (int) Math.max(1, Math.round(2 * offRouteMetres / 500.0)); }
    }

    static List<Hit> filter(List<GeoMath.Point> route, double alongMetres, List<TomTomApi.Destination> found) {
        List<Hit> hits = new ArrayList<>();
        if (route == null || route.size() < 2 || found == null) return hits;
        for (TomTomApi.Destination d : found) {
            if (d == null || d.point == null) continue;
            GeoMath.Progress p = GeoMath.project(route, d.point);
            if (p.offRouteMetres > MAX_OFF_ROUTE_METRES || p.alongMetres < alongMetres) continue;
            boolean dup = false;
            for (Hit h : hits) if (GeoMath.distance(h.place.point, d.point) < 30) dup = true;
            if (!dup) hits.add(new Hit(d, p.alongMetres - alongMetres, p.offRouteMetres));
        }
        hits.sort((a, b) -> Double.compare(a.aheadMetres, b.aheadMetres));
        return hits;
    }
}
