package android.os;
/** Plain-Java stand-in so the tile engine compiles for the scorecard. */
public final class SystemClock { public static long elapsedRealtime() { return System.nanoTime() / 1_000_000L; } }
