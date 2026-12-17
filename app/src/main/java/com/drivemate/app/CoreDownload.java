package com.drivemate.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Downloads and installs the two files of the long-distance core (see {@link CoreRouter}). The release is fixed in
 * this class and its manifest is pinned by SHA-256, so only the files published for this app version are accepted.
 * Each part is checked before it is joined on, a stopped download carries on from the last whole part, and the
 * files already installed stay in use until both new ones are complete and checked. Pure Java, so it is unit tested.
 */
final class CoreDownload {
    /** The published release. A new map means a new release and new values here. */
    static final String RELEASE = "routing-core-5-20261202T105716Z-7d3fb1d7c0d7";
    static final String MANIFEST_SHA256 = "6ef47a7f273ebd48084c4b84d1efd41b4729451410e2c3091939f76b236a139d";
    static final long DOWNLOAD_BYTES = 859632789L, INSTALLED_BYTES = 2277770762L;
    static final String BASE = "https://github.com/phuk-prog/Drivemate-map/releases/download/" + RELEASE + "/";
    private static final String MARKER = "installed.txt", STAGING = "download";

    static final class Part {
        final String name, sha256;
        final long bytes, raw;
        Part(String name, long bytes, long raw, String sha256) {
            this.name = name; this.bytes = bytes; this.raw = raw; this.sha256 = sha256;
        }
    }

    static final class Item {
        final String name, sha256;
        final long bytes;
        final List<Part> parts = new ArrayList<>();
        Item(String name, long bytes, String sha256) { this.name = name; this.bytes = bytes; this.sha256 = sha256; }
    }

    /** Where parts come from: the release, or a folder in tests. */
    interface Source {
        void fetch(Part part, File target, MapPackDownloader.Progress progress) throws IOException;
    }

    static Source release() {
        MapPackDownloader downloader = new MapPackDownloader();
        return (part, target, progress) -> downloader.download(new MapPackCatalog.Pack(part.name, "routing file", "1",
                part.sha256, new double[4], 0, 0, part.bytes, false, Collections.singletonList(BASE + part.name)),
                target, progress);
    }

    static String sha256(byte[] data) { return hex(digest().digest(data)); }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte b : bytes) s.append(String.format(Locale.ROOT, "%02x", b));
        return s.toString();
    }

    /** The manifest's files, only if it is the pinned one and names nothing but the two core files. */
    static List<Item> parse(String text, String pinnedSha256) throws IOException {
        if (!sha256(text.getBytes(StandardCharsets.UTF_8)).equals(pinnedSha256))
            throw new IOException("Routing file list is not the one this app expects");
        try {
            JSONObject manifest = new JSONObject(text);
            if (manifest.getInt("format") != 1) throw new IOException("Update DriveMate to use these routing files");
            List<Item> items = new ArrayList<>();
            JSONArray files = manifest.getJSONArray("files");
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                Item item = new Item(f.getString("name"), f.getLong("bytes"), f.getString("sha256"));
                JSONArray parts = f.getJSONArray("parts");
                for (int k = 0; k < parts.length(); k++) {
                    JSONObject p = parts.getJSONObject(k);
                    String name = p.getString("name");
                    if (!name.equals(item.name + String.format(Locale.ROOT, ".%03d.gz", k)))
                        throw new IOException("Unexpected routing file part");
                    item.parts.add(new Part(name, p.getLong("bytes"), p.getLong("raw"), p.getString("sha256")));
                }
                items.add(item);
            }
            if (items.size() != 2 || !items.get(0).name.equals(CoreRouter.CORE) || !items.get(1).name.equals(CoreRouter.WAYS))
                throw new IOException("Unexpected routing files");
            return items;
        } catch (JSONException bad) {
            throw new IOException("Routing file list is damaged", bad);
        }
    }

    /** True when the files of this app version's release are installed in {@code folder}. */
    static boolean installed(File folder) {
        return new File(folder, CoreRouter.CORE).isFile() && new File(folder, CoreRouter.WAYS).isFile()
                && MANIFEST_SHA256.equals(read(new File(folder, MARKER)));
    }

    private static String read(File file) {
        try { return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : ""; }
        catch (IOException unreadable) { return ""; }
    }

    private static void write(File file, String text) throws IOException {
        File next = new File(file.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!next.renameTo(file)) throw new IOException("Cannot save download progress");
    }

    static void delete(File folder) {
        File staging = new File(folder, STAGING);
        File[] left = staging.listFiles();
        if (left != null) for (File f : left) f.delete();
        staging.delete();
        new File(folder, MARKER).delete();
        new File(folder, CoreRouter.CORE).delete();
        new File(folder, CoreRouter.WAYS).delete();
    }

    static void install(File folder, List<Item> items, String manifestSha, Source source,
                        MapPackDownloader.Progress progress) throws IOException {
        File staging = new File(folder, STAGING);
        if (!staging.isDirectory() && !staging.mkdirs()) throw new IOException("Cannot create routing folder");
        long total = 0, done = 0, needed = 0, largest = 0;
        for (Item item : items) {
            needed += item.bytes - Math.min(item.bytes, new File(staging, item.name + ".partial").length());
            for (Part p : item.parts) { total += p.bytes; largest = Math.max(largest, p.bytes); }
        }
        if (folder.getUsableSpace() < needed + 2 * largest + 100_000_000L)
            throw new IOException("Not enough free storage: about " + (needed / 100_000_000L + 3) / 10.0 + " GB needed");
        for (Item item : items) {
            File out = new File(staging, item.name + ".partial"), state = new File(staging, item.name + ".state");
            int have = 0;
            long length = 0;
            String[] saved = read(state).split(" ");
            if (saved.length == 3 && saved[0].equals(manifestSha)) {
                have = Integer.parseInt(saved[1]);
                length = Long.parseLong(saved[2]);
            }
            if (out.length() < length || have > item.parts.size()) { have = 0; length = 0; }
            try (RandomAccessFile to = new RandomAccessFile(out, "rw")) {
                to.setLength(length);
                to.seek(length);
                for (int k = 0; k < item.parts.size(); k++) {
                    Part part = item.parts.get(k);
                    if (k < have) { done += part.bytes; continue; }
                    File packed = new File(staging, part.name);
                    final long before = done, all = total;
                    source.fetch(part, packed, (n, of) -> progress == null || progress.update(before + n, all));
                    long raw = 0;
                    try (InputStream in = new GZIPInputStream(new FileInputStream(packed), 1 << 16)) {
                        byte[] block = new byte[1 << 16];
                        for (int n; (n = in.read(block)) > 0; ) {
                            raw += n;
                            if (raw > part.raw) break;
                            to.write(block, 0, n);
                        }
                    }
                    if (raw != part.raw) { packed.delete(); throw new IOException("Routing file part is damaged"); }
                    to.getFD().sync();
                    write(state, manifestSha + " " + (k + 1) + " " + to.getFilePointer());
                    packed.delete();
                    done += part.bytes;
                    if (progress != null && !progress.update(done, total)) throw new MapPackDownloader.Cancelled();
                }
            }
            if (out.length() != item.bytes || !matches(out, item.sha256)) {
                out.delete();
                state.delete();
                throw new IOException("Routing file did not pass its check, please download again");
            }
        }
        // The core is taken out first, so a half-finished swap can never pair new road facts with an old core.
        new File(folder, MARKER).delete();
        File core = new File(folder, CoreRouter.CORE);
        if (core.exists() && !core.delete()) throw new IOException("Cannot replace the old routing files");
        for (int i = items.size() - 1; i >= 0; i--) {
            File target = new File(folder, items.get(i).name);
            if (target.exists() && !target.delete()) throw new IOException("Cannot replace the old routing files");
            if (!new File(staging, items.get(i).name + ".partial").renameTo(target))
                throw new IOException("Cannot install the routing files");
            new File(staging, items.get(i).name + ".state").delete();
        }
        write(new File(folder, MARKER), manifestSha);
        staging.delete();
    }

    private static boolean matches(File file, String sha256) throws IOException {
        MessageDigest digest = digest();
        try (InputStream in = new FileInputStream(file)) {
            byte[] block = new byte[1 << 20];
            for (int n; (n = in.read(block)) > 0; ) digest.update(block, 0, n);
        }
        return hex(digest.digest()).equals(sha256);
    }
}
