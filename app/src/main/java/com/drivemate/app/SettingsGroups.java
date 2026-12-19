package com.drivemate.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Which settings item belongs to which group on the settings screen. Indices are those of
 * MainActivity.settingsLabels() / runSetting(). Pure Java so the grouping is unit tested.
 */
final class SettingsGroups {
    private SettingsGroups() { }

    static final class Group {
        final String title;
        final int[] items;
        final boolean developer;
        Group(String title, boolean developer, int... items) { this.title = title; this.items = items; this.developer = developer; }
    }

    /** Seven groups (was ten): fewer, clearer categories, in the way Google Maps and Waze group their settings. */
    static final Group[] GROUPS = {
            new Group("Voice, sound and music", false, 1, 2, 3, 33, 34, 35, 31, 43, 54, 60, 36),
            new Group("Navigation", false, 39, 17, 4, 0, 55, 59, 61, 10, 11, 20, 21, 12),
            new Group("Alerts", false, 16, 18, 15, 50, 51, 58),
            new Group("Map, display and units", false, 38, 6, 7, 14, 23, 30, 52, 53, 56, 57, 5),
            new Group("Offline maps", false, 49, 40, 32, 28, 27, 9, 62, 63),
            new Group("About and diagnostics", false, 13, 22, 41, 42, 44, 45, 46, 47, 48),
            new Group("Developer", true, 37, 8, 19, 24, 25, 26, 29),
    };

    /** Number of items the activity provides; every index 0..TOTAL-1 is in exactly one group. */
    static final int TOTAL = 64;

    /** Items that act on the map (find parked car, free driving, pilot screen): the settings screen closes first. */
    static final int[] CLOSES_SCREEN = {21, 29, 30};

    static boolean closesScreen(int index) {
        for (int i : CLOSES_SCREEN) if (i == index) return true;
        return false;
    }

    /** Plain on/off items that flip with one tap: shown as a switch, not a row that opens something. */
    static final int[] TOGGLES = {7, 15, 16, 23, 31, 37, 43, 50, 52, 53, 54, 56, 60, 62};

    static boolean isToggle(int index) {
        for (int i : TOGGLES) if (i == index) return true;
        return false;
    }

    /** True for a value that reads "On" (any of the toggle values start with it, e.g. "On"). */
    static boolean isOn(String value) { return value != null && value.trim().equals("On"); }

    /** Taps on the title that reveal the Developer group. */
    static final int DEVELOPER_TAPS = 7;

    /** "Voice volume · 80%" → {"Voice volume", "80%"}; no separator → {label, ""}. */
    static String[] split(String label) {
        String l = label == null ? "" : label.trim();
        int at = l.lastIndexOf(" · ");
        if (at <= 0) return new String[] {l, ""};
        return new String[] {l.substring(0, at).trim(), l.substring(at + 3).trim()};
    }

    /** Items of a group that match the search text (case-insensitive, title or value). */
    static List<Integer> matching(Group g, String[] labels, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.UK);
        List<Integer> out = new ArrayList<>();
        for (int index : g.items) {
            if (index < 0 || index >= labels.length) continue;
            if (q.isEmpty() || labels[index].toLowerCase(Locale.UK).contains(q)
                    || g.title.toLowerCase(Locale.UK).contains(q)) out.add(index);
        }
        return out;
    }
}
