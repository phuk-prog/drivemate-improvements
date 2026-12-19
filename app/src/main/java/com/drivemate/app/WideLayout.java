package com.drivemate.app;

/** Comparison item 3.7: on a tablet or a phone on its side the cards keep a readable width instead of stretching across the screen. */
final class WideLayout {
    private WideLayout() {}

    static final int WIDE_FROM_DP = 600, CARD_MAX_DP = 520;

    /** Card width in dp, or -1 (fill the width) on a narrow screen. */
    static int cardWidthDp(int screenWidthDp) { return screenWidthDp >= WIDE_FROM_DP ? CARD_MAX_DP : -1; }
}
