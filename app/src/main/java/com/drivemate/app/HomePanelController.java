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
 * The home screen panel: shortcut tiles, showing and refreshing the panel, and the music bar.
 * Moved out of MainActivity; reads activity state through {@code a}.
 */
final class HomePanelController {
    private final MainActivity a;
    HomePanelController(MainActivity activity) { a = activity; }

    Button quickTile(int iconRes, String label, String detail) {
        Button button = new Button(a);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(a.DARK);
        button.setPadding(a.dp(4), a.dp(6), a.dp(4), a.dp(6));
        button.setMinWidth(a.dp(AccessibilityPolicy.MIN_TARGET_DP));
        button.setMinimumWidth(a.dp(AccessibilityPolicy.MIN_TARGET_DP));
        button.setMinHeight(a.dp(AccessibilityPolicy.MIN_TARGET_DP));
        button.setMinimumHeight(a.dp(AccessibilityPolicy.MIN_TARGET_DP));
        button.setCompoundDrawablePadding(a.dp(3));
        android.graphics.drawable.Drawable icon = a.getDrawable(iconRes).mutate();
        icon.setTint(a.CYAN_DEEP);   // cyan is for navy surfaces; on white the deeper shade keeps 4.5:1
        button.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
        button.setMaxLines(4);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setBackground(a.rounded(Color.rgb(241, 245, 247), 14));
        setTileText(button, label, detail);
        return button;
    }

    /** Bold label on the first line, smaller destination name (or hint) below. */
    void setTileText(Button tile, String label, String detail) {
        SpannableString content = new SpannableString(label + "\n" + detail);
        content.setSpan(new android.text.style.RelativeSizeSpan(0.85f),
                label.length() + 1, content.length(), 0);
        tile.setText(content);
        tile.setContentDescription(label+": "+detail);
    }

    void setHomeVisible(boolean show) {
        a.homeMode = show;
        if(!show&&a.freeDriving){a.freeDriving=false;a.resubscribeLocationForMode();a.freeDriveBearing=Double.NaN;a.clearFreeRoadContext();a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
        if (a.homePanel == null || a.navigationPanel == null) return;
        if (a.arrivalShowing && !show) { a.arrivalShowing = false; if (a.arrivalCard != null) a.arrivalCard.setVisibility(View.GONE); }
        a.homePanel.setVisibility(show && !a.keyboardOpen && !a.freeDriving && !a.arrivalShowing ? View.VISIBLE : View.GONE);
        if (show) a.previewShowing = false;
        a.navigationPanel.setVisibility(!show && !a.keyboardOpen && !a.previewShowing ? View.VISIBLE : View.GONE);
        if (a.previewCard != null)
            a.previewCard.setVisibility(!show && !a.keyboardOpen && a.previewShowing ? View.VISIBLE : View.GONE);
        if (a.speedBadgeView != null) {
            // Speed only while actually navigating: not on home or route preview.
            a.speedBadgeView.setVisibility(a.keyboardOpen || (!a.active&&!a.freeDriving) || (show&&!a.freeDriving)
                    ? View.GONE : View.VISIBLE);
        }
        if (a.currentRoadPill != null && (a.keyboardOpen || !a.active || show))
            a.currentRoadPill.setVisibility(View.GONE);
        if (a.followButton != null) {
            a.followButton.setVisibility(a.keyboardOpen ? View.GONE : View.VISIBLE);
            a.updateFollowButton();
        }
        if (a.speedBadgePos != null && a.gpsButtonPos != null) {
            // During navigation the compact control row is only ~60dp tall.
            // Keep GPS speed and recenter reachable without hiding the road.
            // Off the home screen, sit just above the bottom panel (its own
            // 9 dp margin plus a 10 dp gap). Before its first layout, fall back
            // to the previous estimates.
            int navHeight = a.bottomPanel().getHeight();
            int above = navHeight > 0 ? navHeight + a.dp(19) : a.dp(a.active ? 100 : 225);
            a.speedBadgePos.bottomMargin = a.freeDriving ? a.dp(16) : show ? a.dp(320) : above;
            a.gpsButtonPos.bottomMargin = a.freeDriving ? a.dp(16) : show ? a.dp(327) : above;
            a.syncGpsChip();
            if(a.speedBadgeView!=null)a.speedBadgeView.requestLayout();
            if(a.followButton!=null)a.followButton.requestLayout();
        }
        a.applyNavigationChrome();
        updateMusicBars();
        if (show && !a.keyboardOpen) refreshHomePanel();
    }

    void refreshHomePanel() {
        if (a.places == null || a.recentList == null) return;
        Destination home = a.places.home();
        Destination work = a.places.work();
        a.homeTile.setContentDescription(home == null ? "Set Home" : "Navigate Home to " + home);
        a.workTile.setContentDescription(work == null ? "Set Work" : "Navigate Work to " + work);
        // Real drive time from TomTom when available, otherwise the place name.
        setTileText(a.homeTile, "Home", home == null ? "Not set"
                : a.homeEtaLabel != null ? a.homeEtaLabel : home.title);
        setTileText(a.workTile, "Work", work == null ? "Not set"
                : a.workEtaLabel != null ? a.workEtaLabel : work.title);
        a.maybeFetchQuickEtas();
        a.recentList.removeAllViews();
        List<Destination> recents = a.places.recent();
        if (recents.isEmpty()) {
            TextView empty = a.text("No recent journeys yet. Find a destination to begin.",
                    12, a.TEXT_MUTED, false);
            empty.setPadding(a.dp(2), a.dp(18), a.dp(2), a.dp(8));
            a.recentList.addView(empty);
        } else {
            for (Destination item : recents) {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(a.dp(7), 0, a.dp(6), 0);
                TextView name = a.text(item.title, 15, a.DARK, false);
                name.setMaxLines(3);

                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                if (a.currentLocation != null && item.point != null) {
                    // Straight-line distance from the live GPS fix, shown on the right; "Here" when there.
                    double away = GeoMath.distance(a.gpsPoint(a.currentLocation), item.point);
                    TextView distance = a.text(away < 80 ? "Here" : NavigationUnits.displayDistance(away, a.metricUnits),
                            13, a.TEXT_MUTED, false);
                    distance.setPadding(a.dp(8), 0, 0, 0);
                    row.addView(distance);
                }
                // Remove just this entry; "Clear recent destinations" in
                // Settings still clears them all.
                TextView remove = a.text("×", 22, a.TEXT_MUTED, false);
                remove.setGravity(Gravity.CENTER);
                remove.setContentDescription("Remove " + item.title + " from recent destinations");
                remove.setOnClickListener(v -> {
                    a.places.removeRecent(item);
                    refreshHomePanel();
                    a.refreshSearchSuggestions();
                });
                row.addView(remove, new LinearLayout.LayoutParams(a.dp(48), a.dp(48)));
                row.setMinimumHeight(a.dp(48));
                row.setFocusable(true);
                row.setContentDescription("Navigate to "+item.title);
                row.setOnClickListener(v -> a.selectDestination(item));
                a.recentList.addView(row, new LinearLayout.LayoutParams(-1, -2));
                View line = new View(a);
                line.setBackgroundColor(Color.rgb(226, 232, 236));
                a.recentList.addView(line, new LinearLayout.LayoutParams(-1, a.dp(1)));
            }
        }
    }

    void updateMusicBars() {
        if (a.musicControl == null) return;
        boolean granted = MusicControl.accessGranted(a);
        boolean session = a.musicControl.hasSession();
        String text = session ? a.musicControl.line() : "";
        if (session && text.isEmpty()) text = a.musicControl.appName();
        if (!session) text = MusicPolicy.idleText(a.musicControl.labelFor(a.musicControl.preferredApp()), granted);
        for (LinearLayout bar : new LinearLayout[]{a.musicHomeBar, a.musicDriveBar}) {
            if (bar == null) continue;
            ((TextView) bar.getTag()).setText((session && a.musicControl.playing() ? "♪  " : "") + text);
            // Children: 0 cover art, 1 track line, 2 previous, 3 play, 4 next. Idle shows only play (previous and next
            // need a running player); media keys still work either way.
            for (int i = 2; i < bar.getChildCount(); i++) bar.getChildAt(i).setVisibility(session || i == 3 ? View.VISIBLE : View.GONE);
            android.widget.ImageView art = (android.widget.ImageView) bar.getChildAt(0);
            android.graphics.Bitmap cover = session ? a.musicControl.art() : null;
            art.setImageBitmap(cover);
            art.setVisibility(cover != null ? View.VISIBLE : View.GONE);
        }
        // The strip is always there on the home screen, so music can be started without any set-up.
        if (a.musicHomeBar != null) a.musicHomeBar.setVisibility(View.VISIBLE);
        if (a.musicDriveBar != null)
            a.musicDriveBar.setVisibility(a.active && MusicPolicy.showWhileDriving(session, a.musicUntilTurn) ? View.VISIBLE : View.GONE);
    }

    /** Choose which music app the strip and the music button open; also where track info is switched on. */
    void pickMusicApp() {
        if (a.musicControl == null) return;
        List<String[]> apps = a.musicControl.installedApps();
        boolean granted = MusicControl.accessGranted(a);
        List<String> labels = new ArrayList<>();
        for (String[] a : apps) labels.add(a[1]);
        if (!granted) labels.add("Show track names (allow notification access)");
        if (labels.isEmpty()) {
            Toast.makeText(a, "No music app found. Install Spotify, YouTube Music or another player.", Toast.LENGTH_LONG).show();
            return;
        }
        new android.app.AlertDialog.Builder(a)
                .setTitle("Music app")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which < apps.size()) {
                        a.musicControl.saveApp(apps.get(which)[0]);
                        a.musicControl.openApp(a, apps.get(which)[0]);
                    } else openMusicAccess();
                })
                .show();
    }

    void openMusicAccess() {
        if (MusicControl.accessGranted(a)) {
            Toast.makeText(a, "Music controls are on. Turn off in Android's notification access settings.", Toast.LENGTH_LONG).show();
        }
        try { a.startActivity(MusicControl.accessIntent()); }
        catch (Exception e) { a.showError("Open Android Settings › Notifications › Device and app notifications to allow DriveMate."); }
    }
}
