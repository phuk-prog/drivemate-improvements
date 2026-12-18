package com.drivemate.app;

import android.Manifest;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.text.TextWatcher;
import android.text.Editable;
import android.widget.AutoCompleteTextView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.app.Activity;
import android.content.Intent;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Rect;
import java.text.SimpleDateFormat;
import android.graphics.drawable.GradientDrawable;
import java.io.File;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * The driving screen's panels: the turn card and trip strip at the top, their DriveMate colours, and the round
 * quick buttons (music, mute, quick settings). Moved out of MainActivity; reads activity state through {@code a}.
 */
final class DrivingPanelController {
    private final MainActivity a;
    DrivingPanelController(MainActivity activity) { a = activity; }

    /**
     * High-priority driving information stays at the top of the actual road map,
     * below the DriveMate brand bar. Search and the large bottom guidance pane
     * are reserved for Home / route preview, not live driving.
     */
    LinearLayout createDrivingTopPanel() {
        LinearLayout container = new LinearLayout(a);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setElevation(a.dp(7));

        // Waze-style trip summary: one big arrival time, minutes · distance small underneath.
        LinearLayout metrics = new LinearLayout(a);
        metrics.setOrientation(LinearLayout.VERTICAL);
        metrics.setGravity(Gravity.CENTER);
        metrics.setPadding(a.dp(7), a.dp(3), a.dp(7), a.dp(3));
        metrics.setBackground(null);
        TextView etaCaption = a.text("ETA", 12, Color.rgb(189, 220, 230), true);
        etaCaption.setGravity(Gravity.CENTER);
        etaCaption.setVisibility(View.GONE);   // shown only for PLAN / LAST values
        metrics.addView(etaCaption);
        a.tripMetricCaptions.add(etaCaption);
        // Slim drive bar: the minutes left are the big number; distance and arrival time sit small underneath.
        a.tripMinutesValue = a.text("—", 36, a.DARK, true);
        a.tripMinutesValue.setGravity(Gravity.CENTER);
        a.tripMinutesValue.setSingleLine(true);
        metrics.addView(a.tripMinutesValue);
        LinearLayout small = new LinearLayout(a);
        small.setGravity(Gravity.CENTER);
        small.setOrientation(LinearLayout.VERTICAL); // big text: distance on one line, arrival on the next
        a.tripDistanceValue = a.text("—", 32, a.TEXT_MUTED, false);
        a.tripDistanceValue.setGravity(Gravity.CENTER);
        small.addView(a.tripDistanceValue);
        LinearLayout arriveRow = new LinearLayout(a);
        arriveRow.setGravity(Gravity.CENTER);
        TextView arriveLabel = a.text("arrive ", 32, a.TEXT_MUTED, false);
        arriveRow.addView(arriveLabel);
        a.tripEtaValue = a.text("—", 32, a.DARK, true);
        a.tripEtaValue.setSingleLine(true);
        arriveRow.addView(a.tripEtaValue);
        small.addView(arriveRow);
        // Press and hold the time left or the arrival time to share it (a passenger can do this; a tap would be too easy to hit by accident).
        a.tripMinutesValue.setOnLongClickListener(v -> { a.shareEta(); return true; });
        a.tripEtaValue.setOnLongClickListener(v -> { a.shareEta(); return true; });
        metrics.addView(small);
        a.tripTimingNote=a.text("",12,Color.rgb(189,220,230),false);
        a.tripTimingNote.setGravity(Gravity.CENTER);
        a.tripTimingNote.setMaxLines(2);
        metrics.addView(a.tripTimingNote);
        // Captions for minutes and distance are not shown; kept so labels can still be set.
        a.tripMetricCaptions.add(a.text("MIN LEFT", 12, Color.WHITE, true));
        a.tripMetricCaptions.add(a.text("DISTANCE LEFT", 12, Color.WHITE, true));
        a.tripMetricsRow = metrics;

        LinearLayout turnCard = new LinearLayout(a);
        turnCard.setOrientation(LinearLayout.VERTICAL);
        turnCard.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        turnCard.setOnClickListener(v -> a.showUpcomingManoeuvres());
        turnCard.setBackground(drivingCard(28));
        a.drivingTurnCard = turnCard;
        LinearLayout.LayoutParams turnCardPos = new LinearLayout.LayoutParams(-2, -2);
        turnCardPos.gravity = Gravity.CENTER_HORIZONTAL;
        turnCardPos.topMargin = a.dp(6);
        container.addView(turnCard, turnCardPos);

        a.topTurnTitle = a.text("NEXT TURN", 24, a.CYAN, true);
        a.topTurnTitle.setLetterSpacing(0.08f);
        a.topTurnTitle.setSingleLine(true);
        a.topTurnTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Shown only for status (GPS lost etc.); a manoeuvre needs no category label.
        a.topTurnTitle.setVisibility(View.GONE);
        turnCard.addView(a.topTurnTitle);

        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        a.topTurnArrow = new TurnArrowView(a);
        LinearLayout.LayoutParams arrow = new LinearLayout.LayoutParams(a.dp(68), a.dp(68));
        arrow.rightMargin = a.dp(11);
        content.addView(a.topTurnArrow, arrow);
        // Distance first and largest, then the road or action on its own line
        // so the road name is not cut off behind a long sentence.
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        a.topDistanceText = a.text("", 38, Color.WHITE, true);
        a.topDistanceText.setSingleLine(true);
        a.topDistanceText.setVisibility(View.GONE);
        words.addView(a.topDistanceText);
        a.topInstructionText = a.text("Preparing next instruction…", 32, Color.WHITE, true);
        a.topInstructionText.setMaxLines(2);
        a.topInstructionText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(a.topInstructionText);
        a.topRoadText = a.text("", 24, Color.rgb(201,231,239), true);
        a.topRoadText.setMaxLines(2);
        a.topRoadText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.topRoadText.setVisibility(View.GONE);
        words.addView(a.topRoadText);
        content.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams contentPos = new LinearLayout.LayoutParams(-1, -2);
        contentPos.topMargin = a.dp(2);
        turnCard.addView(content, contentPos);
        a.junctionPathView = new JunctionManeuverView(a);
        a.junctionPathView.setVisibility(View.GONE);
        a.junctionPathView.setNightMode(true);
        a.junctionPathView.setContentDescription("Calculated route path only; other roads are not shown");
        LinearLayout.LayoutParams pathParams = new LinearLayout.LayoutParams(-1,a.dp(92));
        pathParams.topMargin=a.dp(4);
        turnCard.addView(a.junctionPathView,pathParams);

        a.topNextTurnText = a.text("", 24, Color.rgb(201, 231, 239), true);
        a.topNextTurnText.setBackground(a.rounded(0xff17394c,8));a.topNextTurnText.setPadding(a.dp(8),a.dp(3),a.dp(8),a.dp(3));
        a.topNextTurnText.setMaxLines(2);
        a.topNextTurnText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams thenPos = new LinearLayout.LayoutParams(-1, -2);
        thenPos.topMargin = a.dp(6);
        turnCard.addView(a.topNextTurnText, thenPos);
        a.verifiedJunctionRoad = a.text("", 24, a.CYAN, true);
        a.verifiedJunctionRoad.setMaxLines(2);
        a.verifiedJunctionRoad.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.verifiedJunctionRoad.setVisibility(View.GONE);
        a.verifiedJunctionRoad.setContentDescription("TomTom mapped junction signpost or exit road");
        turnCard.addView(a.verifiedJunctionRoad);

        a.laneGuidanceText = new LaneGuidanceView(a);
        a.laneGuidanceText.setContentDescription("Verified route lane recommendations");
        a.laneGuidanceText.setVisibility(View.GONE);
        // The lane bar sits at the top of the card (above the distance and road), as the lane bar does in Waze.
        LinearLayout.LayoutParams lanePos = new LinearLayout.LayoutParams(-1, a.dp(56));
        lanePos.bottomMargin = a.dp(4);
        turnCard.addView(a.laneGuidanceText, 1, lanePos);
        a.lanePromptText = a.text("", 15, Color.rgb(201,231,239), true);
        a.lanePromptText.setGravity(Gravity.CENTER);
        a.lanePromptText.setVisibility(View.GONE);
        turnCard.addView(a.lanePromptText);

        // Solid amber bar with dark text (owner report: orange on navy was hard to read at a glance).
        a.trafficNoticeText = a.text("", 14, Color.rgb(28, 24, 8), true);
        a.trafficNoticeText.setBackground(a.rounded(Color.rgb(255, 193, 7),8));
        a.trafficNoticeText.setContentDescription("Traffic notice. Tap for details");
        a.trafficNoticeText.setPadding(a.dp(8),0,a.dp(8),0);
        a.trafficNoticeText.setGravity(Gravity.CENTER_VERTICAL);
        a.trafficNoticeText.setSingleLine(false);
        a.trafficNoticeText.setMaxLines(3);
        a.trafficNoticeText.setMinimumHeight(a.dp(48));
        a.trafficNoticeText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.trafficNoticeText.setVisibility(View.GONE);
        a.trafficNoticeText.setOnClickListener(v -> a.showTrafficTimeline());
        LinearLayout.LayoutParams trafficPos = new LinearLayout.LayoutParams(-1, -2);
        trafficPos.topMargin = a.dp(3);
        container.addView(a.trafficNoticeText, trafficPos);
        a.upcomingSpeedText = a.text("", 14, Color.WHITE, true);
        a.upcomingSpeedText.setBackground(a.rounded(a.DARK, 8));
        a.upcomingSpeedText.setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(4));
        a.upcomingSpeedText.setMaxLines(2);
        a.upcomingSpeedText.setVisibility(View.GONE);
        container.addView(a.upcomingSpeedText, new LinearLayout.LayoutParams(-1, -2));
        a.upcomingRoadsideText=a.text("",13,Color.WHITE,true);
        a.upcomingRoadsideText.setBackground(a.rounded(a.DARK,8));
        a.upcomingRoadsideText.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
        a.upcomingRoadsideText.setVisibility(View.GONE);
        container.addView(a.upcomingRoadsideText,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout arrivalRow = new LinearLayout(a);
        arrivalRow.setGravity(Gravity.CENTER_VERTICAL);
        arrivalRow.setBackground(a.rounded(a.DARK, 12));
        arrivalRow.setPadding(a.dp(9), a.dp(4), a.dp(7), a.dp(4));
        a.arrivalHintText = a.text("", 12, Color.WHITE, true);
        a.arrivalHintText.setMaxLines(2);
        arrivalRow.addView(a.arrivalHintText, new LinearLayout.LayoutParams(0, -2, 1));
        a.findParkingButton = a.chip("🅿 Parking");
        // Full colour like Waze's: it should never look disabled.
        a.findParkingButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(a.CYAN));
        a.findParkingButton.setTextColor(a.DARK);
        a.findParkingButton.setContentDescription("Find parking near the destination");
        a.findParkingButton.setOnClickListener(v -> a.findNearbyParking());
        arrivalRow.addView(a.findParkingButton, new LinearLayout.LayoutParams(a.dp(98), -2));
        arrivalRow.setTag("arrival");
        arrivalRow.setVisibility(View.GONE);
        arrivalRow.setMinimumHeight(a.dp(48));
        container.addView(arrivalRow, new LinearLayout.LayoutParams(-1, -2));
        a.arrivalHintText.setTag(arrivalRow);
        return container;
    }

    GradientDrawable drivingCard(int radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff3d1a78,0xff2a0e4f});
        d.setCornerRadius(a.dp(radius));d.setStroke(a.dp(1),0xff5a3a92);return d;
    }

    /** The trip strip: a plum card with white text, the same by day and night. */
    void applyDriveBarColours(boolean night){
        night=true; // trip strip is plum in both day and night for a consistent DriveMate look
        if(a.navigationPanel!=null)a.navigationPanel.setBackground(drivingCard(20));
        if(a.tripMetricsRow!=null)a.tripMetricsRow.setBackground(null);
        int ink=night?Color.WHITE:a.DARK,muted=night?Color.rgb(191,225,236):a.TEXT_MUTED;
        for(TextView caption:a.tripMetricCaptions)caption.setTextColor(muted);
        if(a.tripTimingNote!=null)a.tripTimingNote.setTextColor(muted);
        if(a.tripMinutesValue!=null)a.tripMinutesValue.setTextColor(ink);
        if(a.tripEtaValue!=null)a.tripEtaValue.setTextColor(ink);
        if(a.tripDistanceValue!=null)a.tripDistanceValue.setTextColor(muted);
        if(a.tripDistanceValue!=null&&a.tripDistanceValue.getParent() instanceof LinearLayout){
            LinearLayout row=(LinearLayout)a.tripDistanceValue.getParent();
            for(int i=0;i<row.getChildCount();i++){View c=row.getChildAt(i);if(c!=a.tripEtaValue&&c instanceof TextView)((TextView)c).setTextColor(muted);if(c instanceof LinearLayout){LinearLayout in=(LinearLayout)c;for(int k=0;k<in.getChildCount();k++)if(in.getChildAt(k)!=a.tripEtaValue&&in.getChildAt(k) instanceof TextView)((TextView)in.getChildAt(k)).setTextColor(muted);}}
        }
    }

    void addQuickButtons(FrameLayout frame, View top) {
        a.quickButtons = new LinearLayout(a);
        a.quickButtons.setOrientation(LinearLayout.VERTICAL);
        Button music = roundQuickButton("♫", "Music: play, pause or open your music app");
        music.setOnClickListener(v -> {
            if (a.musicControl == null) return;
            if (!a.musicControl.hasSession()) { a.musicIdleTap(); return; }
            a.musicControl.playPause();
        });
        music.setOnLongClickListener(v -> { a.homeScreen.pickMusicApp(); return true; });
        a.quickMute = roundQuickButton("🔊", "Mute or unmute voice guidance");
        a.quickMute.setOnClickListener(v -> {
            a.setVoiceMode(a.voiceMode == DrivingVoicePolicy.SILENT ? DrivingVoicePolicy.NORMAL : DrivingVoicePolicy.SILENT);
            a.updateQuickMute();
        });
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(a.dp(a.DRIVE_TARGET_DP), a.dp(a.DRIVE_TARGET_DP));
        gap.bottomMargin = a.dp(10);
        a.quickButtons.addView(music, gap);
        a.quickButtons.addView(a.quickMute, new LinearLayout.LayoutParams(a.dp(a.DRIVE_TARGET_DP), a.dp(a.DRIVE_TARGET_DP)));
        a.quickSettings = roundQuickButton("⚙", "Quick settings: camera, sound, theme, 3D buildings, traffic, speed circle");
        a.quickSettings.setOnClickListener(v -> a.showQuickSheet());
        // On the left, under the compass, so it never sits over the recentre button on the right.
        FrameLayout.LayoutParams qsPos = new FrameLayout.LayoutParams(a.dp(a.DRIVE_TARGET_DP), a.dp(a.DRIVE_TARGET_DP), Gravity.TOP | Gravity.LEFT);
        qsPos.leftMargin = a.dp(12); qsPos.topMargin = a.dp(200);
        frame.addView(a.quickSettings, qsPos);
        a.quickSettings.setVisibility(View.GONE);
        FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        pos.rightMargin = a.dp(12); pos.topMargin = a.dp(200);
        frame.addView(a.quickButtons, pos);
        a.quickButtons.setVisibility(View.GONE);
        // Just under the instruction card, whatever its height.
        top.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            int wanted = b + a.dp(28);
            if (pos.topMargin != wanted) { pos.topMargin = wanted; a.quickButtons.requestLayout(); }
            int qsWanted = b + a.dp(64);
            if (qsPos.topMargin != qsWanted) { qsPos.topMargin = qsWanted; a.quickSettings.requestLayout(); }
        });
    }

    Button roundQuickButton(String label, String description) {
        Button b = new Button(a);
        b.setText(label); b.setTextSize(18); b.setAllCaps(false); b.setPadding(0, 0, 0, 0);
        b.setMinWidth(a.dp(a.DRIVE_TARGET_DP)); b.setMinimumWidth(a.dp(a.DRIVE_TARGET_DP)); b.setMinHeight(a.dp(a.DRIVE_TARGET_DP)); b.setMinimumHeight(a.dp(a.DRIVE_TARGET_DP));
        GradientDrawable shape = new GradientDrawable(); shape.setShape(GradientDrawable.OVAL); shape.setColor(a.PLUM);
        b.setBackground(shape); b.setTextColor(Color.WHITE); b.setElevation(a.dp(6));
        b.setContentDescription(description);
        return b;
    }
}
