package com.drivemate.app;

/** Comparison item 4.7: what a reroute costs or saves, in plain words, shown before the driver switches. */
final class RerouteCost {
    private RerouteCost() {}

    static String line(double oldSecondsLeft, double newSecondsLeft) {
        double saved = oldSecondsLeft - newSecondsLeft;
        long mins = Math.round(Math.abs(saved) / 60);
        if (mins < 1) return "Same arrival time.";
        return saved > 0 ? mins + " min quicker." : mins + " min slower, but the old way is blocked or unreachable.";
    }
}
