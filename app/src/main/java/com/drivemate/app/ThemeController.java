package com.drivemate.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.widget.TextView;

/**
 * Day, night and automatic theme: choosing the mode and applying its colours to the screen.
 * Moved out of MainActivity; reads activity state through {@code a}.
 */
final class ThemeController {
    private final MainActivity a;
    ThemeController(MainActivity activity) { a = activity; }

    void cycleTheme() {
        int[] order = DrivingDisplayPolicy.THEME_MENU;
        int at = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == a.themePreference) at = i;
        a.themePreference = order[(at + 1) % order.length];
        a.settingsRepository.preferences().edit().putInt("map_theme", a.themePreference).apply();
        applyTheme();
    }

    String themeModeName() {
        return DrivingDisplayPolicy.themeName(a.themePreference);
    }

    void selectThemeMode() {
        int[] order = DrivingDisplayPolicy.THEME_MENU;
        int checked = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == a.themePreference) checked = i;
        new AlertDialog.Builder(a).setTitle("Map colours")
                .setSingleChoiceItems(new String[]{
                        "Light", "Dark", "Automatic · follow phone light/dark setting"
                }, checked, (dialog, which) -> {
                    a.themePreference = order[which];
                    a.settingsRepository.preferences().edit()
                            .putInt("map_theme", a.themePreference).apply();
                    applyTheme();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    void applyTheme() {
        boolean systemNight = (a.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        boolean night = TunnelTheme.night(DrivingDisplayPolicy.night(a.themePreference, systemNight), a.inTunnelNow);
        if (a.themeApplied && night == a.nightDisplay
                && (a.vectorMap == null || a.vectorMap.nightMode() == night)) return;
        a.nightDisplay = night;
        a.themeApplied = true;
        if (a.speedCluster != null) a.speedCluster.setNight(night);
        boolean vectorStyleChanging = a.vectorMap != null && a.vectorMap.nightMode() != night;
        if (vectorStyleChanging) {
            // Day/night colours change; never present an unverified empty road surface.
            a.vectorRoadsReady = false;
            a.vectorMap.setNightMode(night);
        }
        // Only DriveMate-owned style changes with theme.
        int panel = night ? a.DARK : Color.WHITE;
        int themeInk = night ? Color.WHITE : Color.rgb(25, 48, 62);
        int subdued = night ? Color.rgb(191, 225, 236) : Color.rgb(55, 80, 96);
        if (a.navigationPanel != null) a.navigationPanel.setBackground(a.active?a.drivingPanel.drivingCard(20):a.rounded(panel, 22));
        if (a.tripMetricsRow != null)
            a.tripMetricsRow.setBackground(a.active?null:a.rounded(night ? a.DARK : Color.rgb(232, 242, 247), 14));
        // The turn card always uses the DriveMate plum with white text and cyan
        // accents, in Light and Dark alike, so it matches the header.
        if (a.drivingTurnCard != null)
            a.drivingTurnCard.setBackground(a.drivingPanel.drivingCard(28));
        for (TextView caption : a.tripMetricCaptions) caption.setTextColor(subdued);
        if(a.tripTimingNote!=null)a.tripTimingNote.setTextColor(subdued);
        for (TextView value : new TextView[]{a.tripEtaValue, a.tripMinutesValue,
                a.tripDistanceValue, a.instructionText,
                a.distanceText, a.journeyTimeText, a.etaText}) {
            if (value != null) value.setTextColor(themeInk);
        }
        if (a.active) a.drivingPanel.applyDriveBarColours(night);
        for (TextView value : new TextView[]{a.topInstructionText, a.topDistanceText}) {
            if (value != null) value.setTextColor(Color.WHITE);
        }
        if (a.topNextTurnText != null) a.topNextTurnText.setTextColor(Color.rgb(201, 231, 239));
        for (TextView value : new TextView[]{a.nextTurnText,
                a.routeSummary, a.gpsAccuracyText}) {
            if (value != null) value.setTextColor(subdued);
        }
        if (a.topTurnTitle != null) a.topTurnTitle.setTextColor(a.CYAN);
        if (a.banner != null) a.banner.setTextColor(
                night ? a.CYAN : Color.rgb(0, 96, 130));
        // LaneGuidanceView uses a fixed high-contrast navy-card palette.
        if (a.trafficNoticeText != null) a.trafficNoticeText.setTextColor(
                night ? Color.rgb(245, 200, 116) : Color.rgb(132, 65, 0));
        if (a.topTurnArrow != null) a.topTurnArrow.setNightMode(true);   // on the navy card
        if (a.maneuverIcon != null) a.maneuverIcon.setNightMode(night);
        if (a.verifiedJunctionRoad != null) a.verifiedJunctionRoad.setTextColor(a.CYAN);
        if (vectorStyleChanging && !a.apiKey.isEmpty()) a.updateMapVisibility();
    }
}
