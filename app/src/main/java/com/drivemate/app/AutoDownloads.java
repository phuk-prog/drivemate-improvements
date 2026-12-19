package com.drivemate.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/**
 * The downloads nobody has to ask for: the detailed map of the area the phone is in, newer versions of the areas
 * already on it, and then the UK route files. Wi-Fi only by default (the owner can allow mobile data), never while roaming. Runs on its own thread for
 * the life of the process, so planning and driving are never held up; a stopped download carries on next time.
 */
final class AutoDownloads {
    /** Stands for the UK route files among the items being downloaded or switched off. */
    static final String ROUTES = "uk-routes";
    /** Set by the tests that drive the app, so they do not fetch a gigabyte. */
    static final String ALL = "everything";
    static final double AGAIN_METRES = 10_000;
    static final long AGAIN_MS = 30 * 60_000L, RETRY_MS = 60_000L;
    private static final String PREFS = "auto-downloads";
    static final String ITEM_AREA = "area", ITEM_ROUTES = "routes";

    /** How far the downloads have got, for the screens that show it. */
    static final class State {
        /** True once it is known which area map, if any, goes with this position. */
        boolean areaKnown;
        String areaName, item, itemName, problem;
        long areaBytes, areaDone, routesDone, routesBytes = CoreDownload.DOWNLOAD_BYTES;
        boolean running, failed;
    }

    private static final State STATE = new State();

    static synchronized State state() {
        State s = new State();
        s.areaKnown = STATE.areaKnown; s.areaName = STATE.areaName; s.item = STATE.item; s.itemName = STATE.itemName;
        s.problem = STATE.problem; s.areaBytes = STATE.areaBytes; s.areaDone = STATE.areaDone;
        s.routesDone = STATE.routesDone; s.routesBytes = STATE.routesBytes; s.running = running; s.failed = failed;
        return s;
    }

    interface Listener { void status(String text); }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dm-auto-downloads");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Set<String> BUSY = new HashSet<>();
    private static volatile Listener listener;
    private static boolean running, failed;
    private static long lastRun;
    private static GeoMath.Point lastPlace;

    private AutoDownloads() {}

    static void listen(Listener l) { listener = l; }
    static void forget(Listener l) { if (listener == l) listener = null; }

    /** One download of an item at a time, whether it was asked for or not. */
    static synchronized boolean claim(String id) { return BUSY.add(id); }
    static synchronized void release(String id) { BUSY.remove(id); }

    /** Deleting an item by hand stops it coming back by itself; asking for it again allows that once more. */
    static void setOff(Context app, String id, boolean off) { prefs(app).edit().putBoolean("off_" + id, off).apply(); }
    static boolean off(Context app, String id) { return prefs(app).getBoolean("off_" + id, false); }
    private static SharedPreferences prefs(Context app) { return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean due(long now, long lastRun, boolean failed, double movedMetres) {
        if (lastRun == 0) return true;
        if (failed) return now - lastRun >= RETRY_MS;
        return movedMetres >= AGAIN_METRES || now - lastRun >= AGAIN_MS;
    }

    /**
     * The areas to fetch now: the smallest one around {@code here} if it is not on the phone, then any installed area
     * the catalog has a newer version of. {@code installed} maps area id to installed version.
     */
    static List<MapPackCatalog.Pack> wanted(MapPackCatalog catalog, Map<String, String> installed, GeoMath.Point here) {
        List<MapPackCatalog.Pack> out = new ArrayList<>();
        List<MapPackCatalog.Pack> near = catalog.forPoint(here.lat, here.lon);
        boolean covered = false;
        for (MapPackCatalog.Pack p : near) covered |= installed.containsKey(p.id);
        if (!covered && !near.isEmpty()) out.add(near.get(0));
        for (MapPackCatalog.Pack p : catalog.packs)
            if (!p.bundled && installed.containsKey(p.id) && MapPackCatalog.needsUpdate(p, installed.get(p.id))) out.add(p);
        return out;
    }

    /** For tests that play a new phone in a process that has downloaded before. */
    static synchronized void startAfresh() {
        lastRun = 0;
        lastPlace = null;
        failed = false;
        STATE.areaKnown = false;
        STATE.areaName = STATE.item = STATE.itemName = STATE.problem = null;
        STATE.areaBytes = STATE.areaDone = STATE.routesDone = 0;
    }

    /** Call with each position fix; does something only when it is time to look again. */
    static synchronized void at(Context context, GeoMath.Point here) {
        if (running || here == null) return;
        if (off(context.getApplicationContext(), ALL)) return;
        long now = System.currentTimeMillis();
        double moved = lastPlace == null ? Double.MAX_VALUE : GeoMath.distance(lastPlace, here);
        if (!due(now, lastRun, failed, moved)) return;
        Context app = context.getApplicationContext();
        if (!MapNetworkPolicy.downloadAllowedNow(app)) {
            String wait = MapNetworkPolicy.waitingForWifi(app);
            if (wait != null) problem(wait);
            return;
        }
        running = true;
        lastRun = now;
        lastPlace = here;
        STATE.problem = null;
        WORKER.execute(() -> run(app, here));
    }

    private static void run(Context app, GeoMath.Point here) {
        boolean ok = true;
        try {
            ok = areas(app, here);
            ok &= routes(app);
        } finally {
            synchronized (AutoDownloads.class) { running = false; failed = !ok; STATE.item = null; }
        }
    }

    private static boolean areas(Context app, GeoMath.Point here) {
        try {
            MapPacks store = new MapPacks(app);
            MapPackCatalog catalog = store.catalog();
            Map<String, String> installed = new HashMap<>();
            for (MapPackCatalog.Pack p : catalog.packs)
                if (store.installed(p.id)) installed.put(p.id, store.installedVersion(p.id));
            boolean ok = true;
            List<MapPackCatalog.Pack> wanted = wanted(catalog, installed, here);
            here(catalog, installed, wanted, here);
            for (MapPackCatalog.Pack p : wanted) {
                if (off(app, p.id)) continue;
                if (app.getFilesDir().getUsableSpace() < p.bytes * 2) {
                    problem("Not enough free storage for the " + p.name + " map.");
                    continue;
                }
                if (!claim(p.id)) continue;
                try {
                    store.install(p, progress(app, p.name, ITEM_AREA));
                    areaFinished(p.name);
                    say(p.name + " map downloaded");
                } catch (Exception e) {
                    ok = false;
                    android.util.Log.w("DriveMateDownload", "Area not downloaded: " + p.id, e);
                } finally { release(p.id); }
            }
            return ok;
        } catch (Exception e) {
            android.util.Log.w("DriveMateDownload", "No area catalog", e);
            synchronized (AutoDownloads.class) { STATE.areaKnown = true; }
            return false;
        }
    }

    /** Records the area shown on screen: the one being fetched for this position, else the one already here. */
    private static synchronized void here(MapPackCatalog catalog, Map<String, String> installed,
                                          List<MapPackCatalog.Pack> wanted, GeoMath.Point here) {
        STATE.areaName = null;
        STATE.areaBytes = STATE.areaDone = 0;
        for (MapPackCatalog.Pack p : catalog.forPoint(here.lat, here.lon)) {
            boolean has = installed.containsKey(p.id);
            if (!has && !wanted.contains(p)) continue;
            STATE.areaName = p.name;
            STATE.areaBytes = p.bytes;
            STATE.areaDone = has ? p.bytes : 0;
            break;
        }
        STATE.areaKnown = true;
    }

    private static synchronized void areaFinished(String name) {
        if (name.equals(STATE.areaName)) STATE.areaDone = STATE.areaBytes;
    }

    private static synchronized void problem(String text) { STATE.problem = text; }

    private static synchronized void moved(String item, String name, long done, long total) {
        STATE.item = item;
        STATE.itemName = name;
        if (ITEM_ROUTES.equals(item)) { STATE.routesDone = done; STATE.routesBytes = total; }
        else if (name.equals(STATE.areaName)) STATE.areaDone = done;
    }

    private static boolean routes(Context app) {
        File folder = new File(app.getFilesDir(), CoreRouter.FOLDER);
        if (off(app, ROUTES) || CoreDownload.installed(folder) || !claim(ROUTES)) return true;
        try {
            List<CoreDownload.Item> items = CoreDownload.parse(
                    new MapPackDownloader().fetchText(CoreDownload.BASE + "routing-core.json"), CoreDownload.MANIFEST_SHA256);
            MapPackDownloader.Progress progress = progress(app, "UK route files", ITEM_ROUTES);
            CoreDownload.install(folder, items, CoreDownload.MANIFEST_SHA256, CoreDownload.release(), progress);
            say("UK route files downloaded");
            return true;
        } catch (Exception e) {
            android.util.Log.w("DriveMateDownload", "Route files not downloaded", e);
            if (e.getMessage() != null && e.getMessage().startsWith("Not enough free storage")) problem(e.getMessage() + ".");
            return false;
        } finally { release(ROUTES); }
    }

    /** Shows how far a download is, and stops it if the connection starts roaming, drops, or leaves Wi-Fi when that is required. */
    private static MapPackDownloader.Progress progress(Context app, String name, String item) {
        final long[] last = {0};
        return (done, total) -> {
            moved(item, name, done, total);
            long now = System.currentTimeMillis();
            if (now - last[0] < 1000) return true;
            last[0] = now;
            say("Downloading " + name + " · " + (done * 100 / Math.max(1, total)) + "%");
            return MapNetworkPolicy.downloadAllowedNow(app);
        };
    }

    private static void say(String text) {
        Listener l = listener;
        if (l != null) l.status(text);
    }

    /**
     * Regional routing packs, after the daily map catalog has been checked: newer builds of installed areas wait until
     * the phone is not driving; an area with nothing on the phone for where it is gets fetched at once (with its
     * neighbours, within NativeRegionPacks' limits and the Wi-Fi rule). Runs on the caller's thread.
     * @return how many areas were installed or updated
     */
    static int refreshRegionalPacks(android.content.Context app, boolean driving,
                                    java.util.function.Supplier<GeoMath.Point> where) {
        NativeRegionPacks packs = new NativeRegionPacks(app);
        int refreshed = driving ? 0 : packs.updateInstalled(message -> {});
        // Where the phone is now, read after any update above (which can take a while).
        GeoMath.Point here = where.get();
        // With the UK route files installed a regional pack adds only house numbers and postcodes to search, so it
        // is no longer fetched by itself: the driver can still download one (or search offers it for an address).
        if (here != null && CoreRouter.installed(app) == null) refreshed += packs.autoDownload(here, message -> {});
        return refreshed;
    }
}
