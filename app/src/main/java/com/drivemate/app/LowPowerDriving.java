package com.drivemate.app;

/** Category 14 (Q34): how often the driving screen redraws when the phone is short of battery or the driver asks for low power. */
final class LowPowerDriving {
    private LowPowerDriving() {}

    static final int NORMAL_MS = 33;   // about 30 frames a second
    static final int LOW_POWER_MS = 100; // about 10 frames a second

    static boolean active(boolean userChoice, int batteryPercent, boolean charging) {
        return userChoice || (!charging && batteryPercent >= 0 && batteryPercent <= 15);
    }

    static int frameIntervalMs(boolean userChoice, int batteryPercent, boolean charging) {
        return active(userChoice, batteryPercent, charging) ? LOW_POWER_MS : NORMAL_MS;
    }
}
