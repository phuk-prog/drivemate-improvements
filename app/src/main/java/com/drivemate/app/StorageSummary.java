package com.drivemate.app;

import java.io.File;
import java.util.Locale;

/** What DriveMate's downloaded data uses on this phone, for the "Storage used by maps" screen. Read-only. */
final class StorageSummary {
    private StorageSummary() {}

    static long size(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) total += size(c);
        return total;
    }

    static String mb(long bytes) {
        if (bytes >= 1_000_000_000L) return String.format(Locale.UK, "%.2f GB", bytes / 1e9);
        return String.format(Locale.UK, "%d MB", Math.round(bytes / 1e6));
    }

    private static String pretty(String id) {
        StringBuilder out = new StringBuilder();
        for (String w : id.split("-")) {
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return out.toString();
    }

    /** A plain-text summary: each item and its size, the total, and free space. */
    static String describe(File filesDir, File cacheDir) {
        StringBuilder s = new StringBuilder();
        long total = 0;
        File core = OfflineData.routingCore(filesDir).folder();
        long coreFile = size(new File(core, CoreRouter.CORE)), ways = size(new File(core, CoreRouter.WAYS));
        long coreOther = size(core) - coreFile - ways;
        total += line(s, "UK route files (needed for routes)", coreFile);
        total += line(s, "UK road names for routes", ways);
        total += line(s, "Route files being downloaded", coreOther);
        File packs = OfflineData.mapAreas(filesDir).folder();
        File[] files = packs.listFiles();
        long packOther = size(packs);
        if (files != null) for (File f : files) {
            if (!f.getName().endsWith(".pmtiles")) continue;
            String id = f.getName().substring(0, f.getName().length() - ".pmtiles".length());
            total += line(s, "Map area · " + pretty(id), f.length());
            packOther -= f.length();
        }
        total += line(s, "Map area downloads in progress", packOther);
        total += line(s, "Regional routing areas", OfflineData.regionalRouting(filesDir).installedBytes());
        total += line(s, "Full UK offline map and routing", OfflineData.fullUkMap(filesDir).installedBytes());
        long known = total;
        long everything = size(filesDir);
        total += line(s, "Other app data", Math.max(0, everything - known));
        total += line(s, "Temporary cache (cleared by Android when needed)", size(cacheDir));
        s.append("\nTotal: ").append(mb(total));
        s.append("\nFree on this phone: ").append(mb(filesDir.getUsableSpace()));
        s.append("\n\nTo delete a map area, use Manage map areas. The UK route files are needed to plan routes, so they are not offered for deletion here.");
        return s.toString();
    }

    private static long line(StringBuilder s, String name, long bytes) {
        if (bytes <= 0) return 0;
        s.append(name).append(": ").append(mb(bytes)).append('\n');
        return bytes;
    }
}
