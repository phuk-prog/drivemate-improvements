package com.drivemate.app;

/** Comparison item 3.5: when to leave to arrive by a chosen time. Uses today's estimate, not a forecast of traffic. */
final class ArriveBy {
    private ArriveBy() {}

    static final int BUFFER_MINUTES = 5;

    /** Minutes from now to leave by; negative means the time has already passed. */
    static long leaveInMinutes(long nowMs, long arriveByMs, double routeSeconds) {
        long leaveAt = arriveByMs - Math.round(routeSeconds * 1000) - BUFFER_MINUTES * 60000L;
        return Math.floorDiv(leaveAt - nowMs, 60000L);
    }

    static String line(long nowMs, long arriveByMs, double routeSeconds, java.text.DateFormat clock) {
        long mins = leaveInMinutes(nowMs, arriveByMs, routeSeconds);
        long leaveAt = arriveByMs - Math.round(routeSeconds * 1000) - BUFFER_MINUTES * 60000L;
        String when = clock.format(new java.util.Date(leaveAt));
        if (mins < 0) return "Too late: to arrive by " + clock.format(new java.util.Date(arriveByMs)) + " you needed to leave at " + when + ". Leave now and arrive about " + clock.format(new java.util.Date(nowMs + Math.round(routeSeconds * 1000))) + ".";
        return "Leave by " + when + " (in " + mins + " min), with " + BUFFER_MINUTES + " min spare. Based on today's estimate; traffic can change it.";
    }
}
