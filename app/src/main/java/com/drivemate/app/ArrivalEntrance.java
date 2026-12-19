package com.drivemate.app;

import java.util.List;

/** Category 12 (Q37): picks the entrance (or car park) nearest the destination, only when one is close enough to be the same place. */
final class ArrivalEntrance {
    private ArrivalEntrance() {}

    static final double MAX_METRES = 150;

    static GeoMath.Point nearest(GeoMath.Point destination, List<GeoMath.Point> entrances) {
        if (destination == null || entrances == null) return null;
        GeoMath.Point best = null;
        double bestMetres = MAX_METRES;
        for (GeoMath.Point p : entrances) {
            if (p == null) continue;
            double d = GeoMath.distance(destination, p);
            if (d < bestMetres) { bestMetres = d; best = p; }
        }
        return best;
    }
}
