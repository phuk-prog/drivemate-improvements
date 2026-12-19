package com.drivemate.app;

/** Category 13 (Q17, Q32): the traffic delay on the route, in plain words for the arrival bar. */
final class DelayTotal {
    private DelayTotal() {}

    /** "+4 min traffic", or empty when the delay is under a minute. */
    static String label(int trafficDelaySeconds) {
        long minutes = Math.round(trafficDelaySeconds / 60.0);
        return minutes < 1 ? "" : "+" + minutes + " min traffic";
    }

    /** Share of the journey time that is delay, 0 to 1, for the width of the delay part of the route bar. */
    static double share(int trafficDelaySeconds, int totalSeconds) {
        if (totalSeconds <= 0 || trafficDelaySeconds <= 0) return 0;
        return Math.min(1.0, trafficDelaySeconds / (double) totalSeconds);
    }
}
