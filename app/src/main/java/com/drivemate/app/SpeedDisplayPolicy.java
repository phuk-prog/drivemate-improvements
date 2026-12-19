package com.drivemate.app;

/**
 * Pure rules for what the speed cluster shows and how far over the limit counts as speeding.
 * Display choices only: they never change the mapped limit or any route.
 */
final class SpeedDisplayPolicy {
    private SpeedDisplayPolicy() { }

    static final int LIMIT_ALWAYS = 0, LIMIT_WHEN_OVER = 1, LIMIT_NEVER = 2;
    static final int MODES = 3;

    static int clampMode(int mode) { return mode < 0 || mode >= MODES ? LIMIT_ALWAYS : mode; }

    static int nextMode(int mode) { return (clampMode(mode) + 1) % MODES; }

    static String modeName(int mode) {
        switch (clampMode(mode)) {
            case LIMIT_WHEN_OVER: return "Only when over";
            case LIMIT_NEVER: return "Never";
            default: return "Always";
        }
    }

    /** True when the posted-limit sign is drawn. An unknown limit is hidden by the view itself. */
    static boolean showLimit(int mode, SpeedClusterPolicy.Level level) {
        switch (clampMode(mode)) {
            case LIMIT_NEVER: return false;
            case LIMIT_WHEN_OVER: return level != null && level != SpeedClusterPolicy.Level.NORMAL;
            default: return true;
        }
    }

    /** Allowed percentages above the limit; 0 means "use the fixed mph value". */
    static final int[] PERCENTS = {5, 10, 15};

    static int clampPercent(int percent) {
        for (int p : PERCENTS) if (p == percent) return p;
        return 0;
    }

    /** Tolerance in mph for a road with the given limit in mph. */
    static double toleranceMph(int fixedMph, int percent, double limitMph) {
        int p = clampPercent(percent);
        if (p > 0 && Double.isFinite(limitMph) && limitMph > 0) return limitMph * p / 100.0;
        return Math.max(0, fixedMph);
    }

    static String toleranceName(int fixedMph, int percent) {
        int p = clampPercent(percent);
        return p > 0 ? "+" + p + "%" : fixedMph + " mph";
    }
}
