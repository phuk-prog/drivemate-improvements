package com.drivemate.app;

import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * One kind of downloaded data on the phone, seen the same way whichever downloader fetched it: its name, whether it is
 * installed, how much space it takes, and whether the owner may delete it from a storage screen. The downloaders
 * themselves (CoreDownload, NativeRegionPacks, MapPacks, LocalRoutingPack) still install it, each through the one gate
 * in {@link Installs}; this is the common view.
 */
interface OfflineData {
    /** Folder names under the app's files folder; the downloaders use these too. */
    String MAP_AREAS = "map-packs", REGIONAL_ROUTING = "native-regions", FULL_UK_MAP = "offline-routing";

    String name();
    /** Folder holding this data under the app's files folder. */
    File folder();
    boolean installed();
    /** Bytes on disk, including anything half-downloaded in its folder. */
    default long installedBytes() { return StorageSummary.size(folder()); }
    /** False for data the app cannot plan routes without. */
    boolean removable();

    /** Every kind of offline data, in the order the storage screen lists them. */
    static List<OfflineData> all(File filesDir) {
        return Arrays.asList(routingCore(filesDir), mapAreas(filesDir), regionalRouting(filesDir), fullUkMap(filesDir));
    }

    static OfflineData routingCore(File filesDir) {
        File folder = new File(filesDir, CoreRouter.FOLDER);
        return simple("UK route files", folder, () -> CoreDownload.installed(folder), false);
    }

    static OfflineData mapAreas(File filesDir) {
        File folder = new File(filesDir, MAP_AREAS);
        return simple("Map areas", folder, () -> {
            File[] f = folder.listFiles((d, n) -> n.endsWith(".pmtiles"));
            return f != null && f.length > 0;
        }, true);
    }

    static OfflineData regionalRouting(File filesDir) {
        File folder = new File(filesDir, REGIONAL_ROUTING);
        return simple("Regional routing areas", folder, () -> {
            File[] d = folder.listFiles(File::isDirectory);
            if (d != null) for (File x : d) if (new File(x, "manifest.json").isFile()) return true;
            return false;
        }, true);
    }

    static OfflineData fullUkMap(File filesDir) {
        File folder = new File(filesDir, FULL_UK_MAP);
        return simple("Full UK offline map", folder, () -> StorageSummary.size(folder) > 0, true);
    }

    interface Check { boolean test(); }

    static OfflineData simple(String name, File folder, Check installed, boolean removable) {
        return new OfflineData() {
            @Override public String name() { return name; }
            @Override public File folder() { return folder; }
            @Override public boolean installed() { return installed.test(); }
            @Override public boolean removable() { return removable; }
        };
    }
}
