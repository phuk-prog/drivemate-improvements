package com.drivemate.app;

/** Comparison item 4.6: inside a tunnel the screen goes dark so it does not glare; back to normal at the exit. */
final class TunnelTheme {
    private TunnelTheme() {}

    static boolean night(boolean normalNight, boolean inTunnel) { return normalNight || inTunnel; }
}
