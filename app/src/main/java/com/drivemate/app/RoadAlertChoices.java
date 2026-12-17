package com.drivemate.app;

import android.content.SharedPreferences;

/** Category 8 (Q23, Q28): each kind of road alert can be shown on the map and spoken while driving, separately. */
final class RoadAlertChoices {
    private RoadAlertChoices() {}

    static final String[] KINDS = {"speed_camera", "school_zone", "crossing", "complex_junction", "roadworks", "hazard"};

    static String mapKey(String kind) { return "alert_map_" + kind; }
    static String voiceKey(String kind) { return "alert_voice_" + kind; }

    static boolean showOnMap(SharedPreferences p, String kind) { return p == null || p.getBoolean(mapKey(kind), true); }
    static boolean speak(SharedPreferences p, String kind) { return p == null || p.getBoolean(voiceKey(kind), true); }

    /** School zones, crossings and complex junctions start switched on but speak only when driving slowly enough to hear them. */
    static boolean speakNow(SharedPreferences p, String kind, double speedMetresPerSecond, boolean speechMuted) {
        return !speechMuted && speak(p, kind) && speedMetresPerSecond >= 0;
    }
}
