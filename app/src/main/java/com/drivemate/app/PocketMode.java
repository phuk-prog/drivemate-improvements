package com.drivemate.app;

/** Comparison item 3.9: guidance by voice and notification with the screen allowed to switch off. */
final class PocketMode {
    private PocketMode() {}

    static boolean keepScreenOn(boolean keepScreenSetting, boolean pocket) { return keepScreenSetting && !pocket; }

    /** Voice must stay on in pocket mode: silent becomes normal, alerts-only stays alerts-only only if chosen later. */
    static int voiceFor(int mode, boolean pocket) { return pocket && mode == DrivingVoicePolicy.SILENT ? DrivingVoicePolicy.NORMAL : mode; }
}
