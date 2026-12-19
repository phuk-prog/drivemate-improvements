package com.drivemate.app;

/**
 * The map box sent when asking for nearby traffic incidents. The box is centred on a coarse grid
 * square, not on the exact position, so the request does not say where the phone is to better than
 * about 2 km. The box is widened by half a square so everything near the real position is still inside.
 */
final class IncidentArea {
    private IncidentArea() { }

    /** Grid squares, in degrees (about 2.2 km north-south, about 2 km east-west in the UK). */
    static final double GRID_LAT = 0.02, GRID_LON = 0.03;
    /** What the driver needs around the real position (unchanged from before). */
    static final double NEED_LAT = 0.028, NEED_LON = 0.045;

    /** Returns {minLon, minLat, maxLon, maxLat}. */
    static double[] box(double lat, double lon) {
        double cLat = (Math.floor(lat / GRID_LAT) + 0.5) * GRID_LAT;
        double cLon = (Math.floor(lon / GRID_LON) + 0.5) * GRID_LON;
        double hLat = NEED_LAT + GRID_LAT / 2, hLon = NEED_LON + GRID_LON / 2;
        return new double[] {cLon - hLon, cLat - hLat, cLon + hLon, cLat + hLat};
    }
}
