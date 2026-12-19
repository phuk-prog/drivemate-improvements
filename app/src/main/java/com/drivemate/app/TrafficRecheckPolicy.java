package com.drivemate.app;

/**
 * When to ask the traffic provider again about the route being driven (category 5, ETA update).
 * Pure rules, no Android calls. The check only refreshes the ETA and the traffic along the route; a different route is
 * offered only through {@link RouteIntelligence#meaningfulSaving}, never switched silently while driving.
 */
public final class TrafficRecheckPolicy {
    private TrafficRecheckPolicy(){}
    /** Normal gap between checks: about 60 per hour of driving, well inside the 8-minute freshness limit. */
    public static final long INTERVAL_MS=60000;
    /** Longest gap after failures; kept below {@link TrafficTimingPolicy#MAX_AGE_MS} so a recovered check lands before the label goes stale. */
    public static final long MAX_BACKOFF_MS=240000;
    /** Under this many seconds left a new ETA is no use to the driver. */
    public static final long MIN_REMAINING_S=180;

    /** @return milliseconds to wait before the next check, or -1 for no check now. */
    public static long delayMs(boolean navigating,boolean foreground,boolean dataAllowed,long remainingS,int consecutiveFailures){
        if(!navigating||!foreground||!dataAllowed||remainingS<MIN_REMAINING_S)return -1;
        long d=INTERVAL_MS;
        for(int i=0;i<consecutiveFailures&&d<MAX_BACKOFF_MS;i++)d*=2;
        return Math.min(d,MAX_BACKOFF_MS);
    }
}
