package com.drivemate.app;

import android.widget.ArrayAdapter;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import java.io.File;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The search screen (typed search, suggestions, search along the route, Home/Work quick destinations, local-first search
 * with the optional online fallback) and the quick-settings sheet opened from the same top bar.
 * Moved out of MainActivity; reads activity state through {@code a}.
 */
final class SearchController {
    private final MainActivity a;
    SearchController(MainActivity activity) { a = activity; }

    List<Destination> providerSearch(String query,GeoMath.Point near)throws Exception{
        List<Destination> found=NativeFirst.choose(()->localSearch(query,near),
                ()->OnlineFirst.search(a.onlineKey(),query,near,a.hasNetwork()));
        return found==null?new ArrayList<>():found;
    }

    List<Destination> localSearch(String query,GeoMath.Point near)throws Exception{
        // Addresses use the address index first, avoiding a large tile-name scan for every keystroke.
        boolean addressLike=query.matches(".*[0-9].*");
        List<Destination> named=addressLike?new ArrayList<>():packSearch(query,near,new int[]{2,5,9});
        List<Destination> addresses;
        try{addresses=new NativeRegionalRouter(a).search(query,near);}catch(Exception e){addresses=new ArrayList<>();if(named.isEmpty())throw e;}
        // Anything with a digit is more likely an address or postcode, so that index goes first.
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Search cancelled");
        if (addressLike && addresses.isEmpty()) named=packSearch(query,near,new int[]{2,5,9});
        List<Destination> merged=new ArrayList<>(addressLike?addresses:named);
        for(Destination d:(addressLike?named:addresses)){
            boolean duplicate=false;
            for(Destination m:merged)if(GeoMath.distance(m.point,d.point)<30){duplicate=true;break;}
            if(!duplicate)merged.add(d);
        }
        return merged.size()>8?new ArrayList<>(merged.subList(0,8)):merged;
    }

    /** Offline name search (places, streets, towns, stops) over the installed map areas. */
    List<Destination> packSearch(String query,GeoMath.Point near,int[] rings){
        MapPacks store=new MapPacks(a);
        List<java.io.File> files=store.installedFiles();
        if(near==null||files.isEmpty())return new ArrayList<>();
        PackTiles tiles=new PackTiles();
        try{
            for(java.io.File f:files)try{tiles.add(f);}catch(java.io.IOException ignored){}
            return PackSearch.search(tiles,query,near,rings);
        }finally{tiles.close();}
    }

    void searchAlongRoute(final String query, final String name) {
        final NavRoute r = a.route;
        final double along = Math.max(0, a.stabilizedAlong);
        final List<GeoMath.Point> spots = AlongRoute.samples(r.points, along);
        if (spots.isEmpty()) { a.showError("Too close to the end of the route to search along it."); return; }
        a.setStatus("Finding " + name.toLowerCase(java.util.Locale.ROOT) + " along your route…");
        a.network.execute(() -> {
            List<Destination> all = new ArrayList<>();
            for (GeoMath.Point p : spots) {
                try { List<Destination> f = providerSearch(query, p); if (f != null) all.addAll(f); } catch (Exception ignored) { }
            }
            final List<AlongRoute.Hit> hits = AlongRoute.filter(r.points, along, all);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (hits.isEmpty()) { a.showError("No " + name.toLowerCase(java.util.Locale.ROOT) + " found close to the rest of your route."); return; }
                final int n = Math.min(8, hits.size());
                String[] labels = new String[n];
                for (int i = 0; i < n; i++) {
                    AlongRoute.Hit h = hits.get(i);
                    labels[i] = h.place.title + " · " + NavigationUnits.displayDistance(h.aheadMetres, a.metricUnits) + " ahead · about " + h.detourMinutes() + " min detour";
                }
                new AlertDialog.Builder(a).setTitle(name + " along your route")
                        .setItems(labels, (d, which) -> a.selectDestination(hits.get(which).place))
                        .setNegativeButton("Close", null).show();
                a.setStatus("Ready to navigate");
            });
        });
    }

    void showQuickSheet() {
        if (a.quickSheet != null && a.quickSheet.isShowing()) return;
        final android.app.Dialog d = new android.app.Dialog(a);
        a.quickSheet = d;
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12));
        col.setBackground(a.rounded(Color.WHITE, 22));
        final java.util.List<Runnable> refresh = new ArrayList<>();
        final Runnable[] acts = new Runnable[]{
                () -> a.applyCameraMode((a.cameraMode + 1) % 4),
                a::cycleVoiceMode,
                a.themeScreen::cycleTheme,
                () -> a.toggleBuildings3d(false),
                a::toggleTrafficOnMap,
                a::toggleSpeedCircle};
        final java.util.concurrent.Callable<String>[] labels = new java.util.concurrent.Callable[6];
        labels[0] = () -> "Camera · " + a.cameraModeName();
        labels[1] = () -> "Sound · " + new String[]{"Full", "Normal", "Alerts only", "Silent"}[a.voiceMode];
        labels[2] = () -> "Theme · " + a.themeScreen.themeModeName();
        labels[3] = () -> "3D buildings · " + (a.buildings3d ? "On" : "Off");
        labels[4] = () -> "Traffic on map · " + (a.trafficOnMap ? "On" : "Off");
        labels[5] = () -> "Speed circle · " + (a.showSpeedCircle ? "On" : "Off");
        final String[] ids = {"camera", "sound", "theme", "buildings", "traffic", "speed"};
        final Button[] rows = new Button[6];
        for (int i = 0; i < 6; i++) {
            final int k = i;
            Button b = new Button(a);
            b.setAllCaps(false); b.setTextSize(24); b.setTextColor(a.DARK); b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            b.setPadding(a.dp(16), 0, a.dp(16), 0);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(221, 235, 255)));
            a.driveSize(b);
            b.setContentDescription("Quick setting " + ids[i]);
            b.setTag("quick_" + ids[i]);
            rows[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = a.dp(8);
            col.addView(b, lp);
            b.setOnClickListener(v -> {
                acts[k].run();
                for (int j = 0; j < 6; j++) try { rows[j].setText(labels[j].call()); } catch (Exception ignored) { }
            });
        }
        for (int j = 0; j < 6; j++) try { rows[j].setText(labels[j].call()); } catch (Exception ignored) { }
        Button along = new Button(a);
        along.setAllCaps(false); along.setTextSize(24); along.setTextColor(a.DARK); along.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        along.setPadding(a.dp(16), 0, a.dp(16), 0); along.setText("Find along my route");
        along.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(221, 235, 255)));
        a.driveSize(along); along.setTag("quick_along"); along.setContentDescription("Find fuel, charging, parking, food or toilets along the route");
        along.setOnClickListener(v -> { d.dismiss(); a.showAlongRoute(); });
        LinearLayout.LayoutParams alongPos = new LinearLayout.LayoutParams(-1, -2); alongPos.bottomMargin = a.dp(8);
        col.addView(along, alongPos);
        Button close = new Button(a);
        close.setAllCaps(false); close.setTextSize(24); close.setText("Done"); close.setTextColor(Color.WHITE);
        close.setBackgroundTintList(android.content.res.ColorStateList.valueOf(a.DARK));
        close.setContentDescription("Close quick settings");
        a.driveSize(close);
        close.setOnClickListener(v -> d.dismiss());
        col.addView(close, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(col);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        d.show();
    }

    void refreshSearchSuggestions() {
        if (a.destinationInput == null || a.places == null) return;
        String text = a.destinationInput.getText().toString().trim().toLowerCase(Locale.UK);
        a.suggestionMatches.clear();
        List<String> labels = new ArrayList<>();
        List<Destination> candidates = new ArrayList<>();
        final int onlineCount = text.equals(a.onlineFor) ? a.onlineSuggestions.size() : 0;
        if (onlineCount > 0) candidates.addAll(a.onlineSuggestions);
        candidates.addAll(a.places.favorites());
        candidates.addAll(a.places.recent());
        int candidateIndex = -1;
        for (Destination candidate : candidates) {
            candidateIndex++;
            if (!text.isEmpty() && candidateIndex >= onlineCount
                    && !candidate.toString().toLowerCase(Locale.UK).contains(text)) continue;
            boolean duplicate = false;
            for (Destination prior : a.suggestionMatches) {
                if (GeoMath.distance(prior.point, candidate.point) < 3) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) continue;
            a.suggestionMatches.add(candidate);
            labels.add(candidate.toString());
            if (labels.size() >= 8) break;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(a,
                android.R.layout.simple_dropdown_item_1line, labels);
        a.destinationInput.setAdapter(adapter);
        a.destinationInput.setOnItemClickListener((parent, view, position, id) -> {
            Object selected = parent.getItemAtPosition(position);
            for (Destination place : new ArrayList<>(a.suggestionMatches)) {
                if (place.toString().equals(selected)) {
                    a.destinationInput.dismissDropDown();
                    a.selectDestination(place);
                    return;
                }
            }
        });
    }

    void openQuickDestination(boolean home) {
        Destination place = home ? a.places.home() : a.places.work();
        if (place == null) {
            configureQuickDestination(home);
        } else {
            a.selectDestination(place);
        }
    }

    void configureQuickDestination(boolean home) {
        String label = home ? "Home" : "Work";
        EditText entry = new EditText(a);
        entry.setSingleLine(true);
        entry.setHint("Enter " + label + " address or postcode");
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        FrameLayout container = new FrameLayout(a);
        container.setPadding(a.dp(18), a.dp(6), a.dp(18), a.dp(4));
        container.addView(entry, new FrameLayout.LayoutParams(-1, a.dp(55)));
        new AlertDialog.Builder(a).setTitle("Set " + label)
                .setMessage("Choose a destination to save as " + label + ".")
                .setView(container)
                .setPositiveButton("Search", (dialog, which) -> {
                    String query = entry.getText().toString().trim();
                    if (query.length() < 2) {
                        a.showError("Enter a complete address or postcode.");
                        return;
                    }
                    if (!a.ownRouting() && a.apiKey.isEmpty()) {
                        a.showKeyDialog();
                        return;
                    }
                    GeoMath.Point near = a.currentLocation == null ? null : a.gpsPoint(a.currentLocation);
                    a.setStatus("Finding " + label + "…");
                    a.network.execute(() -> {
                        try {
                            List<Destination> options =
                                    providerSearch(query, near);
                            a.runOnUiThread(() -> {
                                if (a.isFinishing()) return;
                                if (options.isEmpty()) {
                                    a.showError("No matching addresses. Try a fuller address.");
                                    return;
                                }
                                String[] labels = new String[options.size()];
                                for (int i = 0; i < options.size(); i++) {
                                    labels[i] = options.get(i).toString();
                                }
                                new AlertDialog.Builder(a)
                                        .setTitle("Save " + label + " location")
                                        .setItems(labels, (d, index) -> {
                                            Destination chosen = options.get(index);
                                            // A new Home/Work needs a fresh drive time.
                                            a.quickEtaFetchedAt = 0;
                                            a.homeEtaLabel = null;
                                            a.workEtaLabel = null;
                                            if (home) a.places.setHome(chosen);
                                            else a.places.setWork(chosen);
                                            a.homeScreen.refreshHomePanel();
                                            Toast.makeText(a, label + " saved",
                                                    Toast.LENGTH_SHORT).show();
                                            a.selectDestination(chosen);
                                        })
                                        .setNegativeButton("Cancel", null).show();
                            });
                        } catch (Exception error) {
                            a.runOnUiThread(() -> {
                                if (!a.isFinishing()) a.showError(error.getMessage());
                            });
                        }
                    });
                }).setNegativeButton("Cancel", null).show();
    }

    void searchDestination() {
        a.pinAwaitingFix=null;
        if (!a.ownRouting() && a.apiKey.isEmpty()) {
            a.showKeyDialog();
            return;
        }
        String query = UkSearch.normalize(a.destinationInput.getText().toString());
        if (query.length() < 2) {
            a.destinationInput.setError("Enter an address or postcode");
            return;
        }
        String shortcut = SearchShortcuts.category(query);
        if (!shortcut.isEmpty()) {
            switch (shortcut) {
                case "fuel": a.findNearbyCategory("petrol station", "fuel stations"); return;
                case "parking": a.findNearbyCategory("car park", "car parks"); return;
                case "charging": a.findNearbyCategory("EV charging", "charging points"); return;
                case "repair": a.findNearbyCategory("car repair", "car repairs"); return;
                default: break;
            }
        }
        if (a.searchPending && query.equals(a.submittedSearch)) return;
        a.typeaheadHandler.removeCallbacksAndMessages(null);
        ++a.typeaheadSeq;
        if (a.searchTask != null) a.searchTask.cancel(true);
        a.searchPending=true;a.submittedSearch=query;
        a.destinationInput.dismissDropDown();
        a.destinationInput.clearFocus();
        InputMethodManager keyboard = (InputMethodManager)
                a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(a.destinationInput.getWindowToken(), 0);
        }
        a.setStatus("Finding " + query + "…");
        GeoMath.Point near = a.currentLocation == null ? null : a.gpsPoint(a.currentLocation);
        final int searchId = ++a.requestGeneration;
        a.searchTask = a.suggestWorker.submit(() -> {
            try {
                List<Destination> found = providerSearch(query, near);
                a.runOnUiThread(() -> {
                    if (searchId != a.requestGeneration || a.isFinishing() || a.isDestroyed()) return;
                    a.searchPending=false;
                    if (found == null || found.isEmpty()) {
                        a.showError("No matching destinations. Try a fuller address."+(OnlineFirst.lastProblem.isEmpty()?"":" (Online search: "+OnlineFirst.lastProblem+")"));
                        offerAddressPack(query, near);
                        return;
                    }
                    String[] labels = new String[found.size()];
                    for (int i = 0; i < found.size(); i++) labels[i] = found.get(i).toString();
                    new AlertDialog.Builder(a)
                            .setTitle("Choose destination")
                            .setItems(labels, (d, which) -> a.selectDestination(found.get(which)))
                            .setNegativeButton("Cancel", null)
                            .show();
                    a.setStatus("Select the matching destination.");
                });
            } catch (Throwable error) {
                android.util.Log.w("DriveMate", "search", error);
                a.runOnUiThread(() -> {
                    if (searchId == a.requestGeneration && !a.isFinishing() && !a.isDestroyed()) {
                        a.searchPending=false;
                        a.showError("Search didn't work just now. Try again, or check the internet connection.");
                    }
                });
            }
        });
    }

    /**
     * The UK route files search towns and streets, not house numbers or postcodes: those come from an area's pack,
     * which is no longer downloaded by itself. When a search with a number finds nothing and no pack covers the area,
     * offer that area's pack, then search again.
     */
    void offerAddressPack(String query, GeoMath.Point near) {
        if (near == null || query == null || !query.matches(".*\\d.*") || CoreRouter.installed(a) == null) return;
        final android.content.Context app = a.getApplicationContext();
        a.suggestWorker.submit(() -> {
            try {
                NativeRegionPacks packs = new NativeRegionPacks(app);
                for (NativeRegionPacks.Entry e : packs.installedEntries()) if (e.covers(near)) return;
                NativeRegionPacks.Entry offer = null;
                for (NativeRegionPacks.Entry e : packs.catalog()) if (e.covers(near)) { offer = e; break; }
                if (offer == null) return;
                final NativeRegionPacks.Entry pack = offer;
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.active || a.route != null) return;
                    new AlertDialog.Builder(a).setTitle("Search house numbers and postcodes")
                            .setMessage("The UK route files find towns and streets. House numbers and postcodes here need the "
                                    + pack.id + " area pack (" + (pack.bytes / 1_000_000) + " MB). Download it and search again?")
                            .setPositiveButton("Download", (d, w) -> {
                                if (a.downloadingLocalPack || a.active || a.route != null) return;
                                a.downloadingLocalPack = true;
                                a.packWorker.execute(() -> {
                                    try {
                                        packs.install(pack, message -> a.runOnUiThread(() -> { if (!a.isFinishing()) a.setStatus(message); }));
                                        a.runOnUiThread(() -> { a.downloadingLocalPack = false; if (!a.isFinishing()) { a.destinationInput.setText(query); searchDestination(); } });
                                    } catch (Exception err) {
                                        a.runOnUiThread(() -> { a.downloadingLocalPack = false; if (!a.isFinishing()) a.showError(err.getMessage()); });
                                    }
                                });
                            })
                            .setNegativeButton("Not now", null).show();
                });
            } catch (Exception noCatalog) { /* offline or no catalogue: nothing to offer */ }
        });
    }
}
