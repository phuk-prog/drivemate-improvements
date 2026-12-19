package com.drivemate.app;

/** Short text for the small GPS chip shown above the speed circle while driving. Null means hide it. */
final class GpsChip {
    private GpsChip() { }

    static String text(GpsConfidence.State state) {
        if (state == null) return null;
        switch (state) {
            case LOST: return "GPS lost";
            case ESTIMATED: return "No GPS \u00b7 estimating";
            case LOW_ACCURACY: return "GPS weak";
            default: return null;
        }
    }

    /** Red for lost, amber for the rest. */
    static boolean isSevere(GpsConfidence.State state) { return state == GpsConfidence.State.LOST; }
}
