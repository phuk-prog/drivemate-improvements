package com.drivemate.app;

/** Category 5 (Q16): a driver's top speed (a van, a trailer, a speed limiter) lengthens the estimated journey time. 0 = no cap. */
final class VehicleSpeedCap {
    private VehicleSpeedCap() {}

    /** Top speed in km/h set by the driver; 0 means off. */
    static volatile int capKmh = 0;

    /** Text for a cap held in km/h: "No limit", kilometres per hour, or whole miles per hour. */
    static String label(int kmh, boolean metric) {
        if (kmh <= 0) return "No limit";
        return metric ? kmh + " km/h" : Math.round(kmh / 1.609344) + " mph";
    }

    /** Choices offered for the cap, in km/h: round km/h values, or round mph values converted. */
    static int[] choices(boolean metric) {
        if (metric) return new int[] {0, 50, 60, 70, 80, 90, 100, 110};
        int[] mph = {0, 30, 40, 50, 60, 70, 80};
        int[] out = new int[mph.length];
        for (int i = 0; i < mph.length; i++) out[i] = (int) Math.round(mph[i] * 1.609344);
        return out;
    }

    /** The journey can never be quicker than the distance at the cap speed. */
    static int adjust(int seconds, double lengthMetres) {
        return adjust(seconds, lengthMetres, capKmh);
    }

    static int adjust(int seconds, double lengthMetres, int cap) {
        if (cap <= 0 || lengthMetres <= 0 || seconds < 0) return seconds;
        double floor = lengthMetres / (cap / 3.6);
        return (int) Math.max(seconds, Math.round(floor));
    }
}
