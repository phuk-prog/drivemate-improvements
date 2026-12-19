package com.drivemate.app;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the long-distance core's route file leaves out and spoken guidance needs: road names, numbers, lanes and limits
 * per way, and the signals and crossings used for arrival time. Written by tools/routing_core/export.py beside the core.
 *
 * File (little endian): "DMWAYS01", 64 hex characters of the source map's SHA-256, counts (ways, nodes, tag sets), way
 * ids in order, each way's tag set, node ids in order, each node's tag set, where each tag set starts, then the tag
 * sets as JSON. Memory mapped, like the core.
 *
 * "DMWAYS02" adds five more counts after the first three (enforcement relations, relation-node pairs, motorway ends,
 * places, place cells) and, after the tag sets: the enforcement relations as JSON rows [id, tags, [[role, type, ref]..]]
 * (row starts, then text); the relation of each member node (node ids in order, relation numbers); where motorway
 * carriageways end (end node ids in order, lane counts, way id & 0x7fffffff, (0, -1) where two end); and the places as
 * JSON rows [name, lat e6, lon e6, kind] sorted by 0.05 degree cell (cell keys in order, first row of each cell and
 * the end, row starts, then text). A DMWAYS01 file has none of these: no zones, no lane gains, no places.
 */
final class CoreWays {
    private final ByteBuffer file;
    private final int wayCount, nodeCount, setCount, wayIds, waySets, nodeIds, nodeSets, setStarts, blob;
    /** Format 2 sections; counts are 0 in a format 1 file. */
    private int relCount, relPairs, endCount, placeCount, cellCount;
    private int relStarts, relBlob, pairNodes, pairRels, endNodes, endLanes, endWays, cellKeys, cellFirst, placeStarts, placeBlob;
    static final int PLACE_CELL = 50000;
    final String sourceSha;
    private final Map<Integer, JSONObject> parsed = new java.util.concurrent.ConcurrentHashMap<>();

    CoreWays(String path) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(path, "r"); FileChannel channel = f.getChannel()) {
            if (channel.size() < 84 || channel.size() > Integer.MAX_VALUE) throw new IOException("Road facts are incomplete");
            file = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.LITTLE_ENDIAN);
        }
        byte[] head = new byte[72];
        file.duplicate().get(head);
        String format = new String(head, 0, 8, StandardCharsets.US_ASCII);
        boolean two = "DMWAYS02".equals(format);
        if (!two && !"DMWAYS01".equals(format)) throw new IOException("Unsupported road facts");
        if (two && file.capacity() < 104) throw new IOException("Road facts are incomplete");
        sourceSha = new String(head, 8, 64, StandardCharsets.US_ASCII);
        wayCount = file.getInt(72);
        nodeCount = file.getInt(76);
        setCount = file.getInt(80);
        if (two) {
            relCount = file.getInt(84); relPairs = file.getInt(88); endCount = file.getInt(92);
            placeCount = file.getInt(96); cellCount = file.getInt(100);
            if (relCount < 0 || relPairs < 0 || endCount < 0 || placeCount < 0 || cellCount < 0)
                throw new IOException("Road facts are incomplete");
        }
        long at = two ? 104 : 84;
        wayIds = (int) at; at += wayCount * 8L;
        waySets = (int) at; at += wayCount * 4L;
        nodeIds = (int) at; at += nodeCount * 8L;
        nodeSets = (int) at; at += nodeCount * 4L;
        setStarts = (int) at; at += (setCount + 1L) * 4;
        if (wayCount < 0 || nodeCount < 0 || setCount < 0 || at > file.capacity()) throw new IOException("Road facts are incomplete");
        blob = (int) at;
        at += file.getInt(setStarts + setCount * 4);
        if (two) {
            relStarts = (int) check(at); at += (relCount + 1L) * 4;
            relBlob = (int) check(at); at += file.getInt(relStarts + relCount * 4);
            pairNodes = (int) check(at); at += relPairs * 8L;
            pairRels = (int) check(at); at += relPairs * 4L;
            endNodes = (int) check(at); at += endCount * 8L;
            endLanes = (int) check(at); at += endCount * 4L;
            endWays = (int) check(at); at += endCount * 4L;
            cellKeys = (int) check(at); at += cellCount * 8L;
            cellFirst = (int) check(at); at += (cellCount + 1L) * 4;
            placeStarts = (int) check(at); at += (placeCount + 1L) * 4;
            placeBlob = (int) check(at); at += file.getInt(placeStarts + placeCount * 4);
        }
        if (at != file.capacity()) throw new IOException("Road facts are incomplete");
    }

    private long check(long at) throws IOException {
        if (at > file.capacity()) throw new IOException("Road facts are incomplete");
        return at;
    }

    private JSONObject find(long id, int ids, int sets, int count) throws IOException {
        int lo = 0, hi = count - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long k = file.getLong(ids + mid * 8);
            if (k < id) lo = mid + 1;
            else if (k > id) hi = mid - 1;
            else return set(file.getInt(sets + mid * 4));
        }
        return null;
    }

    private JSONObject set(int n) throws IOException {
        JSONObject known = parsed.get(n);
        if (known != null) return known;
        int from = file.getInt(setStarts + n * 4), to = file.getInt(setStarts + n * 4 + 4);
        byte[] text = new byte[to - from];
        ByteBuffer b = file.duplicate();
        b.position(blob + from);
        b.get(text);
        try {
            JSONObject tags = new JSONObject(new String(text, StandardCharsets.UTF_8));
            parsed.put(n, tags);
            return tags;
        } catch (JSONException bad) {
            throw new IOException("Road facts are damaged", bad);
        }
    }

    /** The way's tags; a way the file does not know is an error, never a road with no name. */
    JSONObject way(long id) throws IOException {
        JSONObject tags = find(id, wayIds, waySets, wayCount);
        if (tags == null) throw new IOException("Road facts do not match the routing core");
        return tags;
    }

    /** Tags of a signal or crossing node, or null. */
    JSONObject node(long id) throws IOException { return find(id, nodeIds, nodeSets, nodeCount); }

    private String text(int starts, int blobAt, int n) {
        int from = file.getInt(starts + n * 4), to = file.getInt(starts + n * 4 + 4);
        byte[] text = new byte[to - from];
        ByteBuffer b = file.duplicate();
        b.position(blobAt + from);
        b.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    /** First index in a sorted long table at {@code ids} holding {@code id}, or the insertion point. */
    private int lowerBound(int ids, int count, long id) {
        int lo = 0, hi = count;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (file.getLong(ids + mid * 8) < id) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /**
     * The enforcement relations (average-speed zones, camera sections) with a member node on the route, as rows for
     * {@link NativeRouteIntelligence#match}; at most 1000, as from road packs. Empty for a format 1 file.
     */
    JSONArray enforcement(List<Long> routeNodes) throws IOException {
        JSONArray out = new JSONArray();
        if (relCount == 0) return out;
        TreeSet<Integer> found = new TreeSet<>();
        for (long node : routeNodes) {
            for (int i = lowerBound(pairNodes, relPairs, node); i < relPairs && file.getLong(pairNodes + i * 8) == node; i++)
                found.add(file.getInt(pairRels + i * 4));
        }
        try {
            for (int n : found) {
                if (out.length() >= 1000) break;
                out.put(new JSONArray(text(relStarts, relBlob, n)));
            }
        } catch (JSONException bad) {
            throw new IOException("Road facts are damaged", bad);
        }
        return out;
    }

    /**
     * A motorway carriageway that ends at this node: {lanes, way id & 0x7fffffff}; {0, -1} where two end there; null
     * where none does (or the file is format 1). As DmTileEngine.junctionDetails keys them by the end point.
     */
    int[] motorwayEnd(long node) {
        int i = lowerBound(endNodes, endCount, node);
        if (i >= endCount || file.getLong(endNodes + i * 8) != node) return null;
        return new int[]{file.getInt(endLanes + i * 4), file.getInt(endWays + i * 4)};
    }

    boolean hasPlaces() { return placeCount > 0; }

    private java.lang.ref.SoftReference<RegionPlaceIndex> places;
    private long placesKey = Long.MIN_VALUE;

    /**
     * Towns, villages and streets within about {@code radiusMetres} of a point, as one search index (rows deduplicated
     * by name and position, as the road packs do). Held softly and reused while the point stays in the same cell.
     */
    /** The most names one place search keeps in memory. */
    static final int MAX_PLACES = 50_000;

    synchronized RegionPlaceIndex placesNear(GeoMath.Point near, double radiusMetres) throws IOException {
        int lat = (int) Math.round(near.lat * 1e6), lon = (int) Math.round(near.lon * 1e6);
        long key = cell(lat, lon) * 31 + Math.round(radiusMetres);
        RegionPlaceIndex have = places == null || placesKey != key ? null : places.get();
        if (have != null) return have;
        int dy = (int) Math.ceil(radiusMetres / 111_320.0 * 1e6 / PLACE_CELL);
        double cos = Math.max(0.2, Math.cos(Math.toRadians(near.lat)));
        int dx = (int) Math.ceil(radiusMetres / (111_320.0 * cos) * 1e6 / PLACE_CELL);
        long cy = (lat + 90_000_000L) / PLACE_CELL, cx = (lon + 180_000_000L) / PLACE_CELL;
        ArrayList<String> names = new ArrayList<>(), kinds = new ArrayList<>(), codes = new ArrayList<>();
        ArrayList<int[]> at = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            // Rows of cells outward from the point, and at most MAX_PLACES names, so a dense city cannot fill a
            // 192 MB heap: the nearest places are always the ones kept.
            outer:
            for (int step = 0; step <= 2 * dy; step++) {
                long y = cy + ((step & 1) == 0 ? step / 2 : -(step + 1) / 2);
                long from = (y << 32) | Math.max(0, cx - dx), to = (y << 32) | (cx + dx);
                for (int c = lowerBound(cellKeys, cellCount, from); c < cellCount && file.getLong(cellKeys + c * 8) <= to; c++) {
                    for (int r = file.getInt(cellFirst + c * 4), end = file.getInt(cellFirst + c * 4 + 4); r < end; r++) {
                        JSONArray row = new JSONArray(text(placeStarts, placeBlob, r));
                        String n = row.getString(0);
                        int la = row.getInt(1), lo = row.getInt(2);
                        if (!seen.add(n + "|" + la + "|" + lo)) continue;
                        if (names.size() >= MAX_PLACES) break outer;
                        names.add(n); at.add(new int[]{la, lo});
                        kinds.add(row.optString(3, "Mapped place")); codes.add(row.length() > 4 ? row.optString(4) : null);
                    }
                }
            }
        } catch (JSONException bad) {
            throw new IOException("Road facts are damaged", bad);
        }
        int n = names.size();
        int[] la = new int[n], lo = new int[n];
        for (int i = 0; i < n; i++) { la[i] = at.get(i)[0]; lo[i] = at.get(i)[1]; }
        have = new RegionPlaceIndex(names.toArray(new String[0]), la, lo, kinds.toArray(new String[0]), codes.toArray(new String[0]));
        places = new java.lang.ref.SoftReference<>(have);
        placesKey = key;
        return have;
    }

    private static long cell(int lat, int lon) {
        return ((lat + 90_000_000L) / PLACE_CELL) << 32 | ((lon + 180_000_000L) / PLACE_CELL);
    }
}
