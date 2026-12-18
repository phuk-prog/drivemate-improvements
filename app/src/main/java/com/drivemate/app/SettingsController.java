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
 * The settings screen: the grouped list, each setting's label, what each setting does when tapped, and the map storage summary.
 * Moved out of MainActivity; reads activity state through {@code a}.
 */
final class SettingsController {
    private final MainActivity a;
    SettingsController(MainActivity activity) { a = activity; }

    /** Every setting's label, in the order {@link #runSetting} handles them. */
    String[] settingsLabels() {
        return new String[] {
                "Online traffic key · " + (a.onlineKey().isEmpty() ? "Off" : "On"),
                a.voiceMode == DrivingVoicePolicy.SILENT ? "Enable voice guidance" : "Mute voice guidance",
                "Voice guidance · " + a.voiceModeName(),
                "Voice volume · " + Math.round(a.guidanceVolume * 100) + "%",
                "Online traffic and routing · "+(a.trafficEnabled?"On":"Off"),
                "Units · " + (a.metricUnits ? "Kilometres, km/h" : "Miles, mph"),
                "Camera · " + a.cameraModeName(),
                a.closeZoom ? "Zoom in at junctions · On" : "Zoom in at junctions · Off",
                "Map · "+(a.vectorMap!=null?a.vectorMap.geometryDescription():"DriveMate local vector"),
                "Saved map data and downloads",
                "Set or change Home",
                "Set or change Work",
                "Clear recent destinations",
                "Help and about DriveMate",
                "Map theme · " + a.themeModeName(),
                "Hazard alerts · " + (a.hazardWarningEnabled ? "On" : "Off"),
                "Speed limit alerts · " + (a.speedWarningEnabled ? "On" : "Off"),
                "Faster routes · " + (a.rerouteMode == 0 ? "Automatic" : "Ask first"),
                "Warn me when over the limit by · " + SpeedDisplayPolicy.toleranceName(a.speedToleranceMph, a.speedTolerancePct),
                "DriveMate map renderer",
                "Save where I parked",
                a.places != null && a.places.parkedCar() != null
                        ? "Find my parked car" : "Find my parked car · none saved",
                "Share diagnostics (no location included)",
                "3D buildings · " + (a.buildings3d ? "On" : "Off"),
                "DriveMate routing and search",
                "Journey map review · " + a.mapReview.snapshot().size() + " findings",
                "Independent map survey drafts",
                "Route areas on this phone",
                "Full UK map for offline use",
                "DriveMate original stack · Wells pilot",
                "Free driving · "+(a.freeDriving?"On":"Off"),
                "Advance speed-limit voice · "+(a.advanceSpeedVoice?"On":"Off"),
                "Download map areas · faster, works offline",
                "Play navigation voice through · " + VoiceRouting.label(a.voiceOutputMode()),
                "While the voice speaks · " + (a.voicePausesMusic ? "Pause music" : "Lower music"),
                "Test navigation voice",
                "Music controls · " + (MusicControl.accessGranted(a) ? "On" : "Off · allow notification access"),
                "Map debug overlay · " + (a.mapDebug ? "On" : "Off"),
                "Auto-zoom · " + NavigationCamera.autoZoomName(a.autoZoom),
                "Avoid roads · " + a.settingsRepository.routePreferences().summary(),
                a.mapAgeLabel(),
                "Crash reports · " + (a.settingsRepository.preferences().getBoolean(CrashLog.PREF_ENABLED, false) ? "On (kept on this phone)" : "Off"),
                "Report a problem · " + ProblemReport.read(a.problemFile()).size() + " saved",
                "All voice warnings · " + (a.allWarningsEnabled ? "On" : "Off"),
                "Drive trace for bug reports · " + (a.driveTraceEnabled ? "On" : "Off"),
                "Share last drive trace",
                "Record my drive · " + (DriveRecorderService.isRecording() ? "Recording · tap to stop" : "Start"),
                "Share drive recording (video, app voice, trace)",
                "Recording size · " + (a.recordSmall ? "Small (480p)" : "Clear (720p)"),
                "UK long-distance routes · " + (CoreDownload.installed(a.coreFolder()) ? "Installed" : "Not installed"),
                "Speed circle · " + (a.showSpeedCircle ? "On" : "Off"),
                "Speed limit sign · " + SpeedDisplayPolicy.modeName(a.speedLimitMode),
                "Traffic colours on the map · " + (a.trafficOnMap ? "On" : "Off"),
                "Keep screen on while driving · " + (a.keepScreenOnDriving ? "On" : "Off"),
                "Less chatty voice · " + (DrivingVoicePolicy.lessChatty ? "On" : "Off"),
                "Top speed of your vehicle · " + VehicleSpeedCap.label(VehicleSpeedCap.capKmh, a.metricUnits),
                "Low power driving screen · " + (a.lowPowerDriving ? "On" : "Off"),
                "Car icon · " + CarIcons.NAMES[CarIcons.indexOf(a.carIconId)],
                "Alert types · " + a.alertTypesSummary(),
                "Our time estimates on your trips",
                "Pocket mode (screen can switch off) · " + (a.pocketMode ? "On" : "Off"),
                "Vehicle height for low bridges · " + (LowBridge.vehicleHeightM > 0 ? LowBridge.vehicleHeightM + " m" : "Off"),
                "Download maps on Wi-Fi only · " + (MapNetworkPolicy.wifiOnly(a) ? "On" : "Off · mobile data allowed"),
                "Storage used by maps"
        };
    }

    void runSetting(int which) {
        switch (which) {
                        case 0: a.showKeyDialog(); break;
                        case 1:
                            a.setVoiceMode(a.voiceMode == DrivingVoicePolicy.SILENT
                                    ? DrivingVoicePolicy.NORMAL : DrivingVoicePolicy.SILENT);
                            break;
                        case 2: a.selectVoiceMode(); break;
                        case 3: a.selectSpeechVolume(); break;
                        case 4:
                            a.configureIncidentEnhancement();
                            break;
                        case 5:
                            a.metricUnits = !a.metricUnits; RouteMessages.metric = a.metricUnits;
                            if(a.vectorMap!=null && a.route!=null)a.vectorMap.setRouteEvents(a.route.speedSections,a.trafficOnMap&&a.route.trafficFresh(System.currentTimeMillis())?a.route.trafficSections:Collections.emptyList(),a.metricUnits,a.route.trafficFetchedAtMs);if(a.vectorMap!=null && a.route!=null)a.vectorMap.setLanes(a.route.laneSections);
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("metric_units", a.metricUnits).apply();
                            if (a.currentLocation != null) {
                                a.speedCluster.setSpeed(a.currentLocation.getSpeed(), a.metricUnits);
                                if (a.active) a.updateGuidance(a.currentLocation);
                            }
                            if (a.route != null && !a.active) a.showPreview(a.route);
                            break;
                        case 6: a.selectCameraMode(); break;
                        case 7:
                            a.closeZoom = !a.closeZoom;
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("close_zoom", a.closeZoom).apply();
                            a.lastCameraUpdate = 0;
                            if (a.active && a.currentLocation != null) a.updateGuidance(a.currentLocation);
                            break;
                        case 8:
                            if (a.vectorMap == null) {
                                Toast.makeText(a,
                                        "DriveMate local map is unavailable on this device",
                                        Toast.LENGTH_LONG).show();
                                break;
                            }
                            if (a.autoFallback && a.useLocalMap) {
                                // A single tap retries DriveMate Map rather than
                                // silently selecting the same TomTom fallback.
                                a.autoFallback = false;
                                a.vectorRoadsReady = false;
                                a.setStatus("Retrying DriveMate streets…");
                            } else {
                                a.useLocalMap = true;
                                a.autoFallback = false;
                                a.vectorRoadsReady = a.vectorMap.hasRenderedRoads();
                            }
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("drivemate_vector_map", a.useLocalMap).apply();
                            a.updateMapVisibility();
                            if (a.useLocalMap && a.currentLocation != null) {
                                a.vectorMap.setCamera(a.gpsPoint(a.currentLocation),
                                        a.vectorMap.currentZoom(), 0);
                                a.vectorMap.prefetch(a.gpsPoint(a.currentLocation));
                            }
                            break;
                        case 9:
                            String stats = a.vectorMap == null ? "Local vector map unavailable"
                                    : a.vectorMap.cacheStats();
                            new AlertDialog.Builder(a).setTitle("DriveMate nearby map cache")
                                    .setMessage(stats + "\n\nMaps are cached privately on your phone (up to 180 MB of street tiles). "
                                            + "An approximately " + (a.metricUnits ? "20–30 km" : "12–19 mile") + " area is prefetched on Wi-Fi or mobile data "
                                            + "around a GPS fix. Online use fetches missing tiles individually. "
                                            + "Native routing uses the verified packaged regional graph. "
                                            + "Map data © OpenStreetMap contributors, ODbL 1.0.")
                                    .setPositiveButton("Prefetch nearby", (d, button) -> {
                                        if (a.vectorMap != null && a.currentLocation != null)
                                            a.vectorMap.prefetch(a.gpsPoint(a.currentLocation));
                                    })
                                    .setNegativeButton("Close", null).show();
                            break;
                        case 10: a.configureQuickDestination(true); break;
                        case 11: a.configureQuickDestination(false); break;
                        case 12:
                            new AlertDialog.Builder(a).setTitle("Clear recent destinations?")
                                    .setMessage("Favourites, Home and Work will be kept.")
                                    .setPositiveButton("Clear", (d, w) -> {
                                        a.places.clearRecent();
                                        a.homeScreen.refreshHomePanel();
                                        a.refreshSearchSuggestions();
                                    }).setNegativeButton("Cancel", null).show();
                            break;
                        case 13:
                            new AlertDialog.Builder(a).setTitle("DriveMate v" + a.installedVersionName())
                                    .setMessage(AppHelp.ABOUT)
                                    .setNeutralButton("Using DriveMate",(helpDialog,helpAction)->new AlertDialog.Builder(a)
                                            .setTitle("Using DriveMate").setMessage(AppHelp.GUIDE)
                                            .setPositiveButton("Close",null).show())
                                    .setPositiveButton("OK", null).show();
                            break;
                        case 14: a.selectThemeMode(); break;
                        case 15:
                            a.hazardWarningEnabled = !a.hazardWarningEnabled;
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("hazard_voice_alerts", a.hazardWarningEnabled).apply();
                            break;
                        case 16:
                            a.speedWarningEnabled = !a.speedWarningEnabled;
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("speed_voice_alerts", a.speedWarningEnabled).apply();
                            break;
                        case 17: a.selectRerouteMode(); break;
                        case 18: a.selectSpeedTolerance(); break;
                        case 19:
                            if(!a.active) a.startActivity(new Intent(a,NativeMapPreviewActivity.class));
                            else Toast.makeText(a,"Stop navigation before opening map preview",Toast.LENGTH_SHORT).show();
                            break;
                        case 20: a.promptSaveParking(); break;
                        case 21: a.showParkedCar(); break;
                        case 22: a.shareDiagnostics(); break;
                        case 23:
                            a.toggleBuildings3d(true);
                            break;
                        case 24: a.configureIndependent(); break;
                        case 25: a.showMapReview(); break;
                        case 26: a.showSurveyNotes(); break;
                        case 27: a.showOfflineRouting(); break;
                        case 28: a.showOfflineDisplay(); break;
                        case 29: if(!a.active) DmPilotScreen.show(a); break;
                        case 30: a.toggleFreeDriving(); break;
                        case 31: a.advanceSpeedVoice=!a.advanceSpeedVoice;
                            a.settingsRepository.preferences().edit().putBoolean("advance_speed_voice",a.advanceSpeedVoice).apply(); break;
                        case 32: a.showMapAreas(); break;
                        case 33: a.selectVoiceOutput(); break;
                        case 34: a.voicePausesMusic = !a.voicePausesMusic;
                            a.settingsRepository.preferences().edit().putBoolean("voice_pauses_music", a.voicePausesMusic).apply(); break;
                        case 35: a.testVoice(); break;
                        case 36: a.homeScreen.openMusicAccess(); break;
                        case 37: a.mapDebug = !a.mapDebug; if (a.vectorMap != null) a.vectorMap.setDebug(a.mapDebug); break;
                        case 38:
                            a.autoZoom = (a.autoZoom + 1) % 3;
                            a.settingsRepository.preferences().edit().putInt("auto_zoom", a.autoZoom).apply();
                            a.lastCameraUpdate = 0;
                            break;
                        case 39: a.showRouteAvoidance(); break;
                        case 40: a.showMapFreshness(); break;
                        case 41: a.showCrashReports(); break;
                        case 42: a.showProblemReport(); break;
                        case 44: a.toggleDriveTrace(); break;
                        case 45: a.shareDriveTrace(); break;
                        case 46: a.toggleDriveRecording(); break;
                        case 47: a.shareDriveRecording(); break;
                        case 48:
                            a.recordSmall = !a.recordSmall;
                            a.settingsRepository.preferences().edit().putBoolean("record_small", a.recordSmall).apply();
                            break;
                        case 49: a.showCoreDownload(); break;
                        case 50:
                            a.toggleSpeedCircle();
                            break;
                        case 51:
                            a.speedLimitMode = SpeedDisplayPolicy.nextMode(a.speedLimitMode);
                            a.settingsRepository.preferences().edit().putInt("speed_limit_mode", a.speedLimitMode).apply();
                            a.applySpeedDisplay();
                            break;
                        case 52:
                            a.toggleTrafficOnMap();
                            break;
                        case 53:
                            a.keepScreenOnDriving = !a.keepScreenOnDriving;
                            a.settingsRepository.preferences().edit().putBoolean("keep_screen_on_driving", a.keepScreenOnDriving).apply();
                            if (a.active) {
                                if (PocketMode.keepScreenOn(a.keepScreenOnDriving, a.pocketMode)) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                                else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                            }
                            break;
                        case 54:
                            DrivingVoicePolicy.lessChatty = !DrivingVoicePolicy.lessChatty;
                            a.settingsRepository.preferences().edit().putBoolean("voice_less_chatty", DrivingVoicePolicy.lessChatty).apply();
                            break;
                        case 55: {
                            final int[] caps = VehicleSpeedCap.choices(a.metricUnits);
                            String[] names = new String[caps.length];
                            int checked = 0;
                            for (int i = 0; i < caps.length; i++) { names[i] = VehicleSpeedCap.label(caps[i], a.metricUnits); if (caps[i] == VehicleSpeedCap.capKmh) checked = i; }
                            new AlertDialog.Builder(a).setTitle("Top speed of your vehicle")
                                    .setSingleChoiceItems(names, checked, (dlg, w) -> {
                                        VehicleSpeedCap.capKmh = caps[w];
                                        a.settingsRepository.preferences().edit().putInt("max_vehicle_speed_kmh", caps[w]).apply();
                                        dlg.dismiss();
                                    }).setNegativeButton("Cancel", null).show();
                            break;
                        }
                        case 60:
                            a.pocketMode = !a.pocketMode;
                            a.settingsRepository.preferences().edit().putBoolean("pocket_mode", a.pocketMode).apply();
                            if (a.active) {
                                if (PocketMode.keepScreenOn(a.keepScreenOnDriving, a.pocketMode)) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                                else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                                a.setVoiceMode(PocketMode.voiceFor(a.voiceMode, a.pocketMode));
                            }
                            break;
                        case 61: {
                            final String[] names = {"Off", "2.0 m", "2.4 m", "2.7 m", "3.0 m", "3.5 m", "4.0 m"};
                            final float[] values = {0f, 2.0f, 2.4f, 2.7f, 3.0f, 3.5f, 4.0f};
                            new AlertDialog.Builder(a).setTitle("Vehicle height for low bridges").setItems(names, (dd, pick) -> {
                                LowBridge.vehicleHeightM = values[pick];
                                a.settingsRepository.preferences().edit().putFloat("vehicle_height_m", values[pick]).apply();
                            }).show();
                            break;
                        }
                        case 59:
                            try {
                                new AlertDialog.Builder(a).setTitle("Our time estimates")
                                        .setMessage(EtaScorecard.summary(EtaAccuracy.read(new java.io.File(a.getFilesDir(), "eta-accuracy.jsonl"))))
                                        .setPositiveButton("Done", null).show();
                            } catch (java.io.IOException e) { a.showError("Could not read the trip log."); }
                            break;
                        case 58:
                            a.showAlertTypes();
                            break;
                        case 56:
                            a.lowPowerDriving = !a.lowPowerDriving;
                            a.settingsRepository.preferences().edit().putBoolean("low_power_driving", a.lowPowerDriving).apply();
                            a.applyLowPower();
                            break;
                        case 57:
                            a.carIconId = CarIcons.next(a.carIconId);
                            CarIcons.style = CarIcons.indexOf(a.carIconId);
                            if (a.vectorMap != null) a.vectorMap.view().postInvalidate();
                            a.settingsRepository.preferences().edit().putString(CarIcons.PREF, a.carIconId).apply();
                            break;
                        case 43:
                            a.allWarningsEnabled = !a.allWarningsEnabled;
                            a.settingsRepository.preferences().edit()
                                    .putBoolean("all_voice_warnings", a.allWarningsEnabled).apply();
                            break;
                        case 62: {
                            boolean on = !MapNetworkPolicy.wifiOnly(a);
                            MapNetworkPolicy.setWifiOnly(a, on);
                            a.setStatus(on ? "Maps download on Wi-Fi only" : "Maps may download on mobile data (not roaming)");
                            break;
                        }
                        case 63: showStorageSummary(); break;
                        default: break;
        }
    }

    /** Sizes of the downloaded map and route data, worked out off the main thread. */
    void showStorageSummary() {
        a.setStatus("Measuring map storage…");
        new Thread(() -> {
            final String text = StorageSummary.describe(a.getFilesDir(), a.getCacheDir());
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                new AlertDialog.Builder(a).setTitle("Storage used by maps").setMessage(text)
                        .setPositiveButton("Manage map areas", (d, w) -> a.showMapAreas())
                        .setNegativeButton("Close", null).show();
            });
        }, "dm-storage-summary").start();
    }

    void showSettings() {
        SettingsScreen.show(a, this::settingsLabels, this::runSetting,
                a.settingsRepository.preferences());
    }
}
