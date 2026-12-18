package com.drivemate.app;

import android.graphics.Color;
import android.text.SpannableString;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.Date;

/**
 * The route preview card shown before driving: route options (fastest and alternatives), the summary line and detail text.
 * Moved out of MainActivity; reads activity state through {@code a}.
 */
final class RoutePreviewController {
    private final MainActivity a;
    RoutePreviewController(MainActivity activity) { a = activity; }

    String previewDetails(NavRoute calculated) {
        String via = RouteVia.via(calculated.instructions, calculated.lengthMetres);
        String detail = (via.isEmpty() ? "" : "Via " + via + " · ")
                + NavigationUnits.displayDistance(calculated.lengthMetres, a.metricUnits)
                + " · " + NavigationUnits.duration(calculated.timeSeconds);
        if (calculated.trafficDelaySeconds > 0 && calculated.trafficFresh(System.currentTimeMillis())) {
            detail += " · traffic +" + NavigationUnits.duration(calculated.trafficDelaySeconds);
        } else {
            detail += RouteMessages.traffic(calculated.live(),calculated.trafficFetchedAtMs,System.currentTimeMillis());
        }
        if (!calculated.shortNotice.isEmpty()) detail += "\n" + calculated.shortNotice;
        if (calculated == a.previewFastest && a.previewAlt != null)
            detail += "\n" + WhyThisRoute.line(calculated.timeSeconds, calculated.lengthMetres, a.previewAlt.timeSeconds, a.previewAlt.lengthMetres, a.metricUnits);
        else if (calculated == a.previewFastest) detail += "\n" + WhyThisRoute.line(calculated.timeSeconds, calculated.lengthMetres, Double.NaN, 0, a.metricUnits);
        return detail;
    }

    Button previewTile(String label, int iconRes) {
        Button tile = new Button(a);
        tile.setAllCaps(false);
        tile.setText(label);
        tile.setTextSize(12);
        tile.setTypeface(tile.getTypeface(), android.graphics.Typeface.BOLD);
        tile.setTextColor(a.DARK);
        tile.setPadding(a.dp(2), a.dp(6), a.dp(2), a.dp(6));
        tile.setMinHeight(a.dp(56)); tile.setMinimumHeight(a.dp(56));
        tile.setMinWidth(0); tile.setMinimumWidth(0);
        android.graphics.drawable.Drawable icon = a.getDrawable(iconRes).mutate();
        icon.setTint(a.CYAN_DEEP);
        tile.setCompoundDrawablePadding(a.dp(2));
        tile.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
        tile.setBackground(a.rounded(Color.rgb(241, 245, 247), 14));
        return tile;
    }

    Button previewOption(boolean fastest) {
        Button option = new Button(a);
        option.setAllCaps(false);
        option.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        option.setPadding(a.dp(12), a.dp(6), a.dp(8), a.dp(6));
        option.setMinHeight(a.dp(56)); option.setMinimumHeight(a.dp(56));
        option.setOnClickListener(v -> {
            NavRoute target = fastest ? a.previewFastest : (v == a.previewAlt2Button ? a.previewAlt2 : a.previewAlt);
            if (target == null || target == a.route || a.active) return;
            a.cancelCountdown();
            a.installCalculatedRoute(target, true);
        });
        return option;
    }

    void buildPreviewCard(FrameLayout frame) {
        a.previewCard = new LinearLayout(a);
        a.previewCard.setOrientation(LinearLayout.VERTICAL);
        a.previewCard.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(14));
        a.previewCard.setBackground(a.topRounded(Color.WHITE, 24));
        a.previewCard.setElevation(a.dp(9));
        // Any touch on the card stops the auto-start countdown; Start still works.
        a.previewCard.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) a.cancelCountdown();
            return false;
        });
        View handle = new View(a);
        handle.setBackground(a.rounded(Color.rgb(195, 206, 213), 2));
        LinearLayout.LayoutParams handlePos = new LinearLayout.LayoutParams(a.dp(36), a.dp(4));
        handlePos.gravity = Gravity.CENTER_HORIZONTAL;
        handlePos.bottomMargin = a.dp(8);
        a.previewCard.addView(handle, handlePos);

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.BOTTOM);
        a.previewTime = a.text("—", 32, a.DARK, true);
        a.previewTime.setTypeface(null, android.graphics.Typeface.BOLD);
        top.addView(a.previewTime, new LinearLayout.LayoutParams(0, -2, 1));
        a.previewArrive = a.text("", 15, a.DARK, false);
        a.previewArrive.setPadding(0, 0, 0, a.dp(4));
        a.previewArrive.setContentDescription("Tap to choose a time you must arrive by");
        a.previewArrive.setOnClickListener(v -> a.chooseArriveBy());
        top.addView(a.previewArrive);
        a.previewCard.addView(top, new LinearLayout.LayoutParams(-1, -2));
        a.previewSubtitle = a.text("", 13, a.TEXT_MUTED, false);
        a.previewCard.addView(a.previewSubtitle);

        a.previewOptions = new LinearLayout(a);
        a.previewOptions.setOrientation(LinearLayout.HORIZONTAL);
        a.previewFastestButton = previewOption(true);
        a.previewAltButton = previewOption(false);
        a.previewOptions.addView(a.previewFastestButton, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams altPos = new LinearLayout.LayoutParams(0, -2, 1);
        altPos.leftMargin = a.dp(8);
        a.previewOptions.addView(a.previewAltButton, altPos);
        a.previewAlt2Button = previewOption(false);
        LinearLayout.LayoutParams alt2Pos = new LinearLayout.LayoutParams(0, -2, 1);
        alt2Pos.leftMargin = a.dp(8);
        a.previewAlt2Button.setVisibility(View.GONE);
        a.previewOptions.addView(a.previewAlt2Button, alt2Pos);
        a.previewOptions.setVisibility(View.GONE);
        LinearLayout.LayoutParams optionsPos = new LinearLayout.LayoutParams(-1, -2);
        optionsPos.topMargin = a.dp(10);
        a.previewCard.addView(a.previewOptions, optionsPos);

        a.previewStartButton = new Button(a);
        a.previewStartButton.setAllCaps(false);
        a.previewStartButton.setText("Start");
        a.previewStartButton.setTextSize(18);
        a.previewStartButton.setTypeface(a.previewStartButton.getTypeface(), android.graphics.Typeface.BOLD);
        a.previewStartButton.setTextColor(Color.WHITE);
        a.previewStartButton.setBackground(a.rounded(a.DARK, 28));
        a.previewStartButton.setMinHeight(a.dp(56)); a.previewStartButton.setMinimumHeight(a.dp(56));
        a.previewStartButton.setContentDescription("Start navigation");
        a.previewStartButton.setOnClickListener(v -> { a.cancelCountdown(); a.startNavigation(); });
        LinearLayout.LayoutParams startPos = new LinearLayout.LayoutParams(-1, a.dp(56));
        startPos.topMargin = a.dp(12);
        a.previewCard.addView(a.previewStartButton, startPos);

        a.previewHint = a.text("", 12, a.TEXT_MUTED, false);
        a.previewHint.setGravity(Gravity.CENTER);
        a.previewHint.setPadding(0, a.dp(4), 0, a.dp(4));
        a.previewCard.addView(a.previewHint, new LinearLayout.LayoutParams(-1, -2));

        // The tiles hand over to the buttons that already hold the logic (they stay in the hidden navigation panel).
        LinearLayout tiles = new LinearLayout(a);
        a.previewSaveTile = previewTile("Save", R.drawable.ic_quick_star);
        a.previewSaveTile.setOnClickListener(v -> a.saveButton.performClick());
        Button stopTile = previewTile("Add stop", R.drawable.ic_pv_add);
        stopTile.setOnClickListener(v -> a.addStopButton.performClick());
        a.previewParkTile = previewTile("Parking", R.drawable.ic_cat_parking);
        a.previewParkTile.setOnClickListener(v -> a.previewParkingButton.performClick());
        Button shareTile = previewTile("Share ETA", R.drawable.ic_pv_share);
        shareTile.setOnClickListener(v -> a.shareEtaButton.performClick());
        Button cancelTile = previewTile("Cancel", R.drawable.ic_pv_close);
        cancelTile.setContentDescription("Cancel route preview");
        cancelTile.setOnClickListener(v -> a.stopButton.performClick());
        Button[] all = {a.previewSaveTile, stopTile, a.previewParkTile, shareTile, cancelTile};
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams pos = new LinearLayout.LayoutParams(0, -2, 1);
            pos.leftMargin = i == 0 ? 0 : a.dp(6);
            tiles.addView(all[i], pos);
        }
        a.previewCard.addView(tiles, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(a.wideCardWidth(), -2, a.wideCardWidth() > 0 ? Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL : Gravity.BOTTOM);
        frame.addView(a.previewCard, pos);
        a.previewCard.setVisibility(View.GONE);
    }

    void updatePreviewCard(NavRoute calculated) {
        if (a.previewCard == null) return;
        boolean previewOnly = NavigationStartPolicy.previewOnly(calculated.provider);
        a.previewTime.setText(NavigationUnits.duration(calculated.timeSeconds));
        String clock = a.clockFormat().format(new Date(System.currentTimeMillis() + calculated.timeSeconds * 1000L));
        SpannableString arrive = new SpannableString("Arrive " + clock);
        arrive.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 7, arrive.length(), 0);
        a.previewArrive.setText(arrive);
        a.previewSubtitle.setText(previewSubtitleText(calculated));
        a.previewStartButton.setVisibility(previewOnly ? View.GONE : View.VISIBLE);
        a.previewSaveTile.setText(a.places.isFavorite(a.destination) ? "Saved" : "Save");
        a.previewParkTile.setVisibility(previewOnly ? View.GONE : View.VISIBLE);
        renderPreviewOptions();
    }

    /** "8.2 mi · via A34 · live traffic +3 min" */
    String previewSubtitleText(NavRoute calculated) {
        String via = RouteVia.via(calculated.instructions, calculated.lengthMetres);
        String detail = NavigationUnits.displayDistance(calculated.lengthMetres, a.metricUnits)
                + (via.isEmpty() ? "" : " · via " + via);
        if (calculated.trafficDelaySeconds > 0 && calculated.trafficFresh(System.currentTimeMillis()))
            detail += " · traffic +" + NavigationUnits.duration(calculated.trafficDelaySeconds);
        else detail += RouteMessages.traffic(calculated.live(), calculated.trafficFetchedAtMs, System.currentTimeMillis());
        return detail;
    }

    void renderPreviewOptions() {
        if (a.previewOptions == null) return;
        boolean both = a.previewFastest != null && a.previewAlt != null;
        a.previewOptions.setVisibility(both ? View.VISIBLE : View.GONE);
        if (!both) return;
        a.styleOption(a.previewFastestButton, "Main route · " + NavigationUnits.duration(a.previewFastest.timeSeconds),
                a.routeViaLabel(a.previewFastest), a.route == a.previewFastest);
        a.styleOption(a.previewAltButton, NavigationUnits.duration(a.previewAlt.timeSeconds) + " · "
                + RouteChoices.difference(a.previewFastest.timeSeconds, a.previewFastest.lengthMetres, a.previewAlt.timeSeconds, a.previewAlt.lengthMetres, a.metricUnits),
                a.routeViaLabel(a.previewAlt), a.route == a.previewAlt);
        if (a.previewAlt2 != null) {
            a.previewAlt2Button.setVisibility(View.VISIBLE);
            a.styleOption(a.previewAlt2Button, NavigationUnits.duration(a.previewAlt2.timeSeconds) + " · "
                    + RouteChoices.difference(a.previewFastest.timeSeconds, a.previewFastest.lengthMetres, a.previewAlt2.timeSeconds, a.previewAlt2.lengthMetres, a.metricUnits),
                    a.routeViaLabel(a.previewAlt2), a.route == a.previewAlt2);
        } else a.previewAlt2Button.setVisibility(View.GONE);
    }

    void showPreview(NavRoute calculated) {
        a.active = false;
        a.applyHighDetailPolicy();
        if(!a.resumingTrip){a.navigationRuntime.driving(false);NavigationService.stop(a,a.navigationRuntime);}
        a.followLocation=false;a.stopSmoothLoop();a.updateFollowButton();
        a.resubscribeLocationForMode();
        a.previewShowing = true;
        if (calculated != a.previewFastest && calculated != a.previewAlt && calculated != a.previewAlt2) {
            a.previewFastest = calculated; a.previewAlt = null; a.previewAlt2 = null;
            a.requestAlternative(calculated);
        }
        a.homeScreen.setHomeVisible(false);
        a.routeSummary.setText(previewDetails(calculated));
        a.routeSummary.setVisibility(View.VISIBLE);
        a.instructionText.setText(NavigationStartPolicy.previewOnly(calculated.provider)?"Experimental route preview — not for driving.":"Review your route before driving.");
        a.maneuverIcon.setVisibility(View.GONE);
        a.nextTurnText.setVisibility(View.GONE);
        a.distanceText.setText("Distance: " + NavigationUnits.displayDistance(
                calculated.lengthMetres, a.metricUnits));
        a.journeyTimeText.setText("Drive: " + NavigationUnits.duration(calculated.timeSeconds));
        a.etaText.setText("ETA: " + a.clockFormat()
                .format(new Date(System.currentTimeMillis()
                        + calculated.timeSeconds * 1000L)));
        a.startButton.setVisibility(NavigationStartPolicy.previewOnly(calculated.provider)?View.GONE:View.VISIBLE);
        a.saveButton.setVisibility(View.VISIBLE);
        if (a.addStopButton != null) a.addStopButton.setVisibility(View.VISIBLE);
        if (a.shareEtaButton != null) a.shareEtaButton.setVisibility(View.VISIBLE);
        if (a.previewParkingButton != null) a.previewParkingButton.setVisibility(NavigationStartPolicy.previewOnly(calculated.provider)?View.GONE:View.VISIBLE);
        a.saveButton.setText(a.places.isFavorite(a.destination) ? "★ Saved" : "★ Save");
        a.repeatButton.setVisibility(View.GONE);
        a.refreshButton.setVisibility(View.GONE);
        a.stopButton.setText("Cancel");
        a.stopButton.setContentDescription("Cancel route preview");
        a.stopButton.setVisibility(View.VISIBLE);
        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        a.setStatus(NavigationStartPolicy.previewOnly(calculated.provider)?"Offline route preview · NOT FOR DRIVING":"Route ready"
                + (calculated.live() ? " · live traffic" : " · offline route"));
        updatePreviewCard(calculated);
        if (!NavigationStartPolicy.previewOnly(calculated.provider)) a.startCountdown();
    }
}
