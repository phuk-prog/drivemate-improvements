package com.drivemate.app;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.*;

/**
 * DriveMate's long-distance routing core (used by the app only when its files are on the phone; see {@link CoreRouter}).
 *
 * Reads the file built by lab/core/build_core.cpp: a contraction hierarchy over road segments, so a search visits a
 * few thousand segments whatever the distance. A state is one direction of one segment between junctions, so turn
 * bans and the no-U-turn rule hold exactly; a ban that runs through connecting roads is followed in copy states. The file is memory mapped: only the pages a search touches are read.
 *
 * File (little endian): "DMCORE03" or "DMCORE04", counts (segments, points, ways, up arcs, down arcs, grid cells, grid entries,
 * cell size, copies), then the segment table (first point, way, search ms, real ms, directions | avoid flags), the points
 * (lat, lon, node id), way ids, the segment direction each copy state stands on, strongly connected part of each state and part sizes, the two arc tables
 * (first-arc index per state, then target, ms, middle state, flags — in format 4 the middle state + 1 and the flags share
 * one int: low 25 bits and top 7 bits; format 4 also stores a base latitude and longitude after the counts and each point
 * as 24-bit offsets from it plus a 48-bit node id, 12 bytes, then a flags int whose bit 0 says segment-flag bit 2 marks a
 * segment stored against its way's mapped order), the moves allowed out of each state (target, search ms including the turn), and a grid
 * of the segments near each place.
 */
public final class DmCoreEngine {
    private static final int SEGMENT = 20;
    /** Bytes per point: 16 in format 3 (lat, lon, node id); 12 in format 4 (24-bit offsets from a base, 48-bit id). */
    private final int pointBytes;
    private int baseLat, baseLon;
    /** Format 4 built with the way order: segment bit 2 says the stored order runs against the way's mapped order. */
    private boolean mapOrderKnown;
    /** 1: the segment is stored in its way's mapped order, -1: against it, 0: not known. */
    private int mapOrder(int segment) {
        if (!mapOrderKnown) return 0;
        return (segments.getInt(segment * SEGMENT + 16) & 4) != 0 ? -1 : 1;
    }
    int pointLat(int i) {
        return pointBytes == 12 ? baseLat + (int) (points.getLong(i * pointBytes) & 0xFFFFFF) : points.getInt(i * pointBytes);
    }
    int pointLon(int i) {
        return pointBytes == 12 ? baseLon + (int) ((points.getLong(i * pointBytes) >>> 24) & 0xFFFFFF) : points.getInt(i * pointBytes + 4);
    }
    /** Bytes per arc: 16 in format 3; 12 in format 4, where (middle + 1) and the avoid flags share one int. */
    private final int arcBytes;
    private final boolean packedArcs;
    int arcTo(ByteBuffer a, int i) { return a.getInt(i * arcBytes); }
    int arcWeight(ByteBuffer a, int i) { return a.getInt(i * arcBytes + 4); }
    /** The middle state of a shortcut, or -1 for an original arc. */
    int arcMid(ByteBuffer a, int i) { return packedArcs ? (a.getInt(i * arcBytes + 8) & 0x1FFFFFF) - 1 : a.getInt(i * arcBytes + 8); }
    int arcFlags(ByteBuffer a, int i) { return packedArcs ? a.getInt(i * arcBytes + 8) >>> 25 : a.getInt(i * arcBytes + 12); }
    static final double SNAP_RADIUS_METRES = DmTileEngine.SNAP_RADIUS_METRES;
    /** An alternative may be this much slower than the best route, and share this much of its length. */
    static final double ALTERNATIVE_STRETCH = 1.25, ALTERNATIVE_SHARED = .7;
    private static final int GATE = 16;
    /** A private road: used to leave from or get to a place on it, never to pass through. */
    private static final int PRIVATE = 32;
    /** Set beside PRIVATE on a private road proper, as against one signed "access only". */
    private static final int OWNERS = 64;
    /** Added for turning into someone's private road, so it is used only when there is no other way. */
    private static final long OWNERS_MS = 3_600_000;
    /** A public road this little further than a private one is taken instead: the request was most likely for it. */
    private static final double PRIVATE_SLACK_METRES = 25;
    private static final int PRIVATE_SETTLE_LIMIT = 20000;

    private final ByteBuffer segments, points, wayIds, parts, partSizes, upArcs, downArcs, moveArcs, cellKeys, cellFirst, cellSegments;
    private final ByteBuffer upFirst, downFirst, moveFirst;
    private final ByteBuffer copyBase;
    private final Map<Integer, List<Integer>> copies = new HashMap<>();
    private final int segmentCount, cellCount, cellSize;

    public static final class Route {
        public final List<GeoMath.Point> points = new ArrayList<>();
        public final List<Long> ways = new ArrayList<>(), nodeIds = new ArrayList<>();
        public final List<Double> elapsedSeconds = new ArrayList<>();
        /** Ways out other than the one taken, by the index of the junction's point. */
        public final Map<Integer, List<Exit>> exits = new HashMap<>();
        /** Legal moves at each point of the route, the one taken included. */
        public final Map<Integer, Integer> choices = new HashMap<>();
        public double metres, seconds;
        public int settled;
        /** How far this route starts and stops from the places asked for: large only when they cannot be reached. */
        public double startShortMetres, endShortMetres;
    }

    public static final class Exit {
        public final long way;
        public final double bearing;
        Exit(long way, double bearing) { this.way = way; this.bearing = bearing; }
    }

    public DmCoreEngine(String path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path, "r"); FileChannel channel = file.getChannel()) {
            ByteBuffer head = channel.map(FileChannel.MapMode.READ_ONLY, 0, 44).order(ByteOrder.LITTLE_ENDIAN);
            byte[] magic = new byte[8];
            head.get(magic);
            String format = new String(magic, java.nio.charset.StandardCharsets.US_ASCII);
            if ("DMCORE04".equals(format)) { packedArcs = true; arcBytes = 12; pointBytes = 12; }
            else if ("DMCORE03".equals(format)) { packedArcs = false; arcBytes = 16; pointBytes = 16; }
            else throw new IOException("Unsupported routing core");
            segmentCount = head.getInt();
            int pointCount = head.getInt(), wayCount = head.getInt(), up = head.getInt(), down = head.getInt();
            cellCount = head.getInt();
            int cellEntries = head.getInt();
            cellSize = head.getInt();
            int copyCount = head.getInt();
            int states = segmentCount * 2 + copyCount;
            long[] at = {44};
            if (packedArcs) {
                ByteBuffer base = channel.map(FileChannel.MapMode.READ_ONLY, 44, 12).order(ByteOrder.LITTLE_ENDIAN);
                baseLat = base.getInt(0);
                baseLon = base.getInt(4);
                mapOrderKnown = (base.getInt(8) & 1) != 0;
                at[0] = 56;
            }
            segments = map(channel, at, (segmentCount + 1L) * SEGMENT);
            points = map(channel, at, (long) pointCount * pointBytes);
            wayIds = map(channel, at, wayCount * 8L);
            copyBase = map(channel, at, copyCount * 4L);
            for (int i = 0; i < copyCount; i++)
                copies.computeIfAbsent(copyBase.getInt(i * 4), k -> new ArrayList<>()).add(segmentCount * 2 + i);
            parts = map(channel, at, states * 4L);
            int partCount = map(channel, at, 4).getInt(0);
            partSizes = map(channel, at, partCount * 4L);
            upFirst = map(channel, at, (states + 1L) * 4);
            upArcs = map(channel, at, (long) up * arcBytes);
            downFirst = map(channel, at, (states + 1L) * 4);
            downArcs = map(channel, at, (long) down * arcBytes);
            moveFirst = map(channel, at, (states + 1L) * 4);
            moveArcs = map(channel, at, moveFirst.getInt(states * 4) * 8L);
            cellKeys = map(channel, at, cellCount * 8L);
            cellFirst = map(channel, at, (cellCount + 1L) * 4);
            cellSegments = map(channel, at, cellEntries * 4L);
            if (at[0] != channel.size()) throw new IOException("Routing core is incomplete");
        }
    }

    private static ByteBuffer map(FileChannel channel, long[] at, long bytes) throws IOException {
        if (bytes < 0 || bytes > Integer.MAX_VALUE || at[0] + bytes > channel.size())
            throw new IOException("Routing core is incomplete");
        ByteBuffer b = channel.map(FileChannel.MapMode.READ_ONLY, at[0], bytes).order(ByteOrder.LITTLE_ENDIAN);
        at[0] += bytes;
        return b;
    }

    // ------------------------------------------------------------------ the file
    private int firstPoint(int segment) { return segments.getInt(segment * SEGMENT); }
    private int length(int segment) { return firstPoint(segment + 1) - firstPoint(segment); }
    private long way(int segment) { return wayIds.getLong(segments.getInt(segment * SEGMENT + 4) * 8); }
    private int cost(int segment) { return segments.getInt(segment * SEGMENT + 8); }
    private int realMs(int segment) { return segments.getInt(segment * SEGMENT + 12); }
    /** A copy state stands on the same road, in the same direction, as the state it copies. */
    private int base(int state) { return state < segmentCount * 2 ? state : copyBase.getInt((state - segmentCount * 2) * 4); }
    private int segmentOf(int state) { return base(state) >>> 1; }
    private boolean open(int state) { return (segments.getInt((state >>> 1) * SEGMENT + 16) >> (state & 1) & 1) != 0; }
    private int avoidFlags(int segment) { return segments.getInt(segment * SEGMENT + 16) >>> 8; }
    /** Point index of the k-th point of a state, in the direction of travel. */
    private int pointOf(int state, int k) {
        int segment = segmentOf(state);
        return firstPoint(segment) + ((base(state) & 1) != 0 ? length(segment) - 1 - k : k);
    }
    private GeoMath.Point point(int index) {
        return new GeoMath.Point(pointLat(index) / 1e6, pointLon(index) / 1e6);
    }
    long nodeId(int index) {
        if (pointBytes == 16) return points.getLong(index * 16 + 8);
        return (points.getLong(index * 12) >>> 48) | ((points.getInt(index * 12 + 8) & 0xFFFFFFFFL) << 16);
    }

    // ------------------------------------------------------------------ finding the road at each end
    /** A road point near a requested position, on one direction of travel. */
    private static final class Snap {
        final int state, k;
        final double metres, done;   // distance from the request; share of the state's length before this point
        Snap(int state, int k, double metres, double done) { this.state = state; this.k = k; this.metres = metres; this.done = done; }
    }

    /** One road segment (between junctions) from the core: its way and, per point, latitude/longitude e6 and node id. */
    static final class Road {
        final long way; final int[] lat, lon; final long[] nodes;
        /** Whether a car may drive the segment in its stored point order (forward) and against it (back). */
        final boolean forward, back;
        /** 1: points are in the way's mapped order, -1: against it, 0: not known (format 3, or built without it). */
        final int mapOrder;
        Road(long way, int[] lat, int[] lon, long[] nodes, boolean forward, boolean back) {
            this(way, lat, lon, nodes, forward, back, 0);
        }
        Road(long way, int[] lat, int[] lon, long[] nodes, boolean forward, boolean back, int mapOrder) {
            this.way = way; this.lat = lat; this.lon = lon; this.nodes = nodes; this.forward = forward; this.back = back;
            this.mapOrder = mapOrder;
        }
        Road reversed() {
            int n = nodes.length;
            int[] la = new int[n], lo = new int[n];
            long[] ids = new long[n];
            for (int k = 0; k < n; k++) { la[k] = lat[n - 1 - k]; lo[k] = lon[n - 1 - k]; ids[k] = nodes[n - 1 - k]; }
            return new Road(way, la, lo, ids, back, forward, -mapOrder);
        }
        boolean twoWay() { return forward && back; }
    }

    /**
     * Road segments with at least one point inside the box {west, south, east, north}, in the way's own point order,
     * for free-drive road context when no road pack covers the area. At most {@code max} segments.
     */
    List<Road> roadsIn(double[] box, int max) throws IOException {
        long y0 = (Math.round(box[1] * 1e6) + 90_000_000L) / cellSize - 1, y1 = (Math.round(box[3] * 1e6) + 90_000_000L) / cellSize + 1;
        long x0 = (Math.round(box[0] * 1e6) + 180_000_000L) / cellSize - 1, x1 = (Math.round(box[2] * 1e6) + 180_000_000L) / cellSize + 1;
        int west = (int) Math.round(box[0] * 1e6), south = (int) Math.round(box[1] * 1e6), east = (int) Math.round(box[2] * 1e6), north = (int) Math.round(box[3] * 1e6);
        Set<Integer> seen = new HashSet<>();
        List<Road> out = new ArrayList<>();
        for (long cy = y0; cy <= y1; cy++) for (long cx = x0; cx <= x1; cx++) {
            int c = cell(cy << 32 | cx);
            if (c < 0) continue;
            for (int i = cellFirst.getInt(c * 4), end = cellFirst.getInt(c * 4 + 4); i < end; i++) {
                int segment = cellSegments.getInt(i * 4);
                if (!seen.add(segment)) continue;
                int n = length(segment), first = firstPoint(segment);
                int[] la = new int[n], lo = new int[n];
                long[] ids = new long[n];
                boolean inside = false;
                for (int k = 0; k < n; k++) {
                    la[k] = pointLat(first + k); lo[k] = pointLon(first + k); ids[k] = nodeId(first + k);
                    if (la[k] >= south && la[k] <= north && lo[k] >= west && lo[k] <= east) inside = true;
                }
                if (!inside) continue;
                if (out.size() >= max) throw new IOException("Too many roads in the area");
                out.add(new Road(way(segment), la, lo, ids, open(segment * 2), open(segment * 2 + 1), mapOrder(segment)));
            }
        }
        return out;
    }

    private int cell(long key) {
        int lo = 0, hi = cellCount - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long k = cellKeys.getLong(mid * 8);
            if (k < key) lo = mid + 1; else if (k > key) hi = mid - 1; else return mid;
        }
        return -1;
    }

    private double[] along(int segment) {
        int n = length(segment), first = firstPoint(segment);
        double[] d = new double[n];
        GeoMath.Point previous = point(first);
        for (int i = 1; i < n; i++) {
            GeoMath.Point p = point(first + i);
            d[i] = d[i - 1] + GeoMath.distance(previous, p);
            previous = p;
        }
        return d;
    }

    /** Road points within the snap radius, nearest first: for a start those with road ahead, for an end with road behind. */
    private List<Snap> snaps(GeoMath.Point p, boolean origin, int avoid) throws IOException {
        return snaps(p, origin, avoid, SNAP_RADIUS_METRES);
    }

    private List<Snap> snaps(GeoMath.Point p, boolean origin, int avoid, double radius) throws IOException {
        long y = (Math.round(p.lat * 1e6) + 90_000_000L) / cellSize, x = (Math.round(p.lon * 1e6) + 180_000_000L) / cellSize;
        int reachY = (int) (radius / (cellSize * .111)) + 1;
        int reachX = (int) (radius / (cellSize * .111 * Math.cos(Math.toRadians(p.lat)))) + 1;
        Set<Integer> seen = new HashSet<>();
        List<Snap> out = new ArrayList<>();
        for (long cy = y - reachY; cy <= y + reachY; cy++) for (long cx = x - reachX; cx <= x + reachX; cx++) {
            int c = cell(cy << 32 | cx);
            if (c < 0) continue;
            for (int i = cellFirst.getInt(c * 4), end = cellFirst.getInt(c * 4 + 4); i < end; i++) {
                int segment = cellSegments.getInt(i * 4);
                if (!seen.add(segment) || (avoidFlags(segment) & avoid) != 0) continue;
                for (int direction = 0; direction < 2; direction++) {
                    int state = segment * 2 + direction, n = length(segment);
                    if (!open(state)) continue;
                    int best = -1;
                    double nearest = radius;
                    for (int k = origin ? 0 : 1; k < (origin ? n - 1 : n); k++) {
                        double d = GeoMath.distance(p, point(pointOf(state, k)));
                        if (d < nearest) { nearest = d; best = k; }
                    }
                    if (best < 0) continue;
                    double[] d = along(segment);
                    double done = d[n - 1] <= 0 ? 0 : ((direction != 0 ? d[n - 1] - d[n - 1 - best] : d[best]) / d[n - 1]);
                    out.add(new Snap(state, best, nearest, done));
                }
            }
        }
        out.sort(Comparator.comparingDouble((Snap s) -> s.metres).thenComparingInt(s -> s.state));
        if (out.isEmpty()) throw new IOException("No road within " + Math.round(radius) + " m");
        return out;
    }

    private boolean isPrivate(int state) { return (avoidFlags(segmentOf(state)) & PRIVATE) != 0; }

    private boolean isOwners(int state) { return (avoidFlags(segmentOf(state)) & OWNERS) != 0; }

    /** Drops the private snaps when a public road that leads somewhere is about as near. */
    private List<Snap> preferPublic(List<Snap> all) {
        for (Snap s : all) {
            if (s.metres > all.get(0).metres + PRIVATE_SLACK_METRES) break;
            if (isPrivate(s.state) || !mainRoad(s)) continue;
            List<Snap> open = new ArrayList<>();
            for (Snap o : all) if (!isPrivate(o.state)) open.add(o);
            return open;
        }
        return all;
    }

    /** How far a junction may be further than the nearest one and still be taken because it lies the right way. */
    private static final double HEADING_SLACK_METRES = 40;

    /** The starts that set off the way the car is pointing, when one is about as near as the nearest road. */
    private List<Snap> ahead(List<Snap> starts, double heading) {
        List<Snap> out = new ArrayList<>();
        for (Snap s : starts) {
            if (s.metres > starts.get(0).metres + HEADING_SLACK_METRES) break;
            double bearing = GeoMath.bearingDegrees(point(pointOf(s.state, s.k)), point(pointOf(s.state, s.k + 1)));
            if (Math.abs((bearing - heading + 540) % 360 - 180) <= 80) out.add(s);
        }
        return out;
    }

    /** The snaps that share the nearest road point (a junction belongs to several segments). */
    private List<Snap> at(List<Snap> all, Snap chosen) {
        long id = nodeId(pointOf(chosen.state, chosen.k));
        List<Snap> out = new ArrayList<>(), open = new ArrayList<>();
        boolean leads = false;
        for (Snap s : all) if (nodeId(pointOf(s.state, s.k)) == id) {
            out.add(s);
            if (!isPrivate(s.state)) { open.add(s); leads |= mainRoad(s); }
        }
        // A direction into a dead end is on no main road, so one that leads somewhere is enough to keep all of them.
        return leads ? open : out;
    }

    /** How many places nearer than the first main road are tried as either end of the journey. */
    private static final int NEARER_TRIES = 6;

    /** Up to NEARER_TRIES road points after the nearest one that are closer than any main road. */
    private List<Snap> nextNearest(List<Snap> all, Iterable<Snap> mainRoads) {
        double limit = Double.MAX_VALUE;
        for (Snap s : mainRoads) limit = Math.min(limit, s.metres);
        Set<Long> nodes = new HashSet<>();
        nodes.add(nodeId(pointOf(all.get(0).state, all.get(0).k)));
        List<Snap> out = new ArrayList<>();
        for (Snap s : all) {
            if (s.metres >= limit || out.size() >= NEARER_TRIES) break;
            if (nodes.add(nodeId(pointOf(s.state, s.k)))) out.add(s);
        }
        return out;
    }

    /** How far the journey may start or stop short when no road nearer an end can be legally reached. */
    private static final double[] CUT_OFF_METRES = {1000, 5000, 25000};
    /** Roads tried, each this far from the last, when the nearest ones turn out to be shut in behind a private road. */
    private static final int OUTWARD_TRIES = 40;
    private static final double OUTWARD_STEP_METRES = 300;

    /** The last resort: the nearest public road to each end that does join the same network as the other end. */
    private Found nearestJoined(GeoMath.Point from, GeoMath.Point to, List<Snap> starts, List<Snap> ends, int avoid, double stretch)
            throws IOException {
        for (double radius : CUT_OFF_METRES) {
            List<Snap> wideStarts = within(from, true, avoid & ~PRIVATE, radius);
            List<Snap> wideEnds = within(to, false, avoid & ~PRIVATE, radius);
            Snap a = joined(wideStarts, -1), b = joined(wideEnds, a == null ? -1 : parts.getInt(a.state * 4));
            if (b != null) a = joined(wideStarts, parts.getInt(b.state * 4));
            Found f;
            if (b != null) {
                f = search(at(starts, starts.get(0)), at(wideEnds, b), avoid, stretch);
                if (f.bestState >= 0) return f;
            }
            if (a != null) {
                f = search(at(wideStarts, a), at(ends, ends.get(0)), avoid, stretch);
                if (f.bestState >= 0) return f;
            }
            if (a != null && b != null) {
                f = search(at(wideStarts, a), at(wideEnds, b), avoid, stretch);
                if (f.bestState >= 0) return f;
            }
        }
        Found f = outward(to, true, starts, ends, avoid, stretch);
        return f.bestState >= 0 ? f : outward(from, false, starts, ends, avoid, stretch);
    }

    /** Works outward from one end, road by road, for the nearest one that the other end has a legal way to. */
    private Found outward(GeoMath.Point p, boolean toEnd, List<Snap> starts, List<Snap> ends, int avoid, double stretch)
            throws IOException {
        List<Snap> all = within(p, !toEnd, avoid & ~PRIVATE, CUT_OFF_METRES[CUT_OFF_METRES.length - 1]);
        List<GeoMath.Point> tried = new ArrayList<>();
        for (Snap s : all) {
            if (tried.size() >= OUTWARD_TRIES) break;
            if (isPrivate(s.state) || !mainRoad(s)) continue;
            GeoMath.Point at = point(pointOf(s.state, s.k));
            boolean near = false;
            for (GeoMath.Point t : tried) near |= GeoMath.distance(t, at) < OUTWARD_STEP_METRES;
            if (near) continue;
            tried.add(at);
            Found f = toEnd ? search(at(starts, starts.get(0)), at(all, s), avoid, stretch)
                    : search(at(all, s), at(ends, ends.get(0)), avoid, stretch);
            if (f.bestState >= 0) return f;
        }
        return new Found();
    }

    private List<Snap> within(GeoMath.Point p, boolean origin, int avoid, double radius) {
        try {
            return snaps(p, origin, avoid, radius);
        } catch (IOException none) {
            return Collections.emptyList();
        }
    }

    /** The nearest public road on a main network: the wanted one if there is one in reach, else any. */
    private Snap joined(List<Snap> all, int part) {
        Snap any = null;
        for (Snap s : all) if (!isPrivate(s.state) && mainRoad(s)) {
            if (part < 0 || parts.getInt(s.state * 4) == part) return s;
            if (any == null) any = s;
        }
        return any;
    }

    /** The roads at an end, looking further out when there is none close by. */
    private List<Snap> near(GeoMath.Point p, boolean origin, int avoid) throws IOException {
        List<Snap> close = within(p, origin, avoid, SNAP_RADIUS_METRES);
        if (!close.isEmpty()) return close;
        for (double radius : CUT_OFF_METRES) {
            List<Snap> wide = within(p, origin, avoid, radius);
            if (!wide.isEmpty()) return wide;
        }
        return snaps(p, origin, avoid);
    }

    // ------------------------------------------------------------------ search
    private static final class Label {
        long distance;
        final int parent, arc;   // the state this was reached from, and the arc index used (-1: a start or end road)
        boolean settled;
        Label(long distance, int parent, int arc) { this.distance = distance; this.parent = parent; this.arc = arc; }
    }

    private static final class Side {
        final Map<Integer, Label> labels = new HashMap<>(4096);
        final PriorityQueue<long[]> queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
        long lowestSeed;
        boolean offer(int state, long distance, int parent, int arc) {
            Label old = labels.get(state);
            if (old != null && old.distance <= distance) return false;
            labels.put(state, new Label(distance, parent, arc));
            queue.add(new long[]{distance, state});
            return true;
        }
    }

    private static final class Meeting {
        final int state; final long total;
        Meeting(int state, long total) { this.state = state; this.total = total; }
    }

    private static final class Found {
        final Side forward = new Side(), backward = new Side();
        final Map<Integer, Long> meetings = new HashMap<>();
        final Map<Integer, Snap> starts = new HashMap<>(), ends = new HashMap<>();
        long best = Long.MAX_VALUE;
        int bestState = -1, settled;
        /** The private roads driven before a public state (start road first) and after one (end road last). */
        final Map<Integer, List<Integer>> lead = new HashMap<>(), tail = new HashMap<>();
        /** A route that never leaves the private roads, when that is the best there is. */
        List<Integer> direct;
    }

    private Found search(List<Snap> starts, List<Snap> ends, int avoid, double stretch) throws IOException {
        Found f = new Found();
        // a route may arrive part way along a banned path, that is, in a copy of the end road
        List<Snap> arrivals = new ArrayList<>(ends);
        for (Snap s : ends) for (int copy : copies.getOrDefault(s.state, Collections.emptyList()))
            arrivals.add(new Snap(copy, s.k, s.metres, s.done));
        for (Snap s : arrivals) {
            f.ends.put(s.state, s);
            // labels count to the END of a state, so the part of the end road after the destination comes off again
            if (!isPrivate(s.state)) f.backward.offer(s.state, -Math.round(cost(segmentOf(s.state)) * (1 - s.done)), -1, -1);
        }
        for (Snap s : starts) {
            long left = Math.round(cost(segmentOf(s.state)) * (1 - s.done));
            Snap end = f.ends.get(s.state);   // copies of the start road are reached only by driving, never here
            f.starts.put(s.state, s);
            if (end != null && end.done < s.done) {
                // The destination is behind the start on the same road: drive on and come round to it.
                for (int i = moveFirst.getInt(s.state * 4), e = moveFirst.getInt(s.state * 4 + 4); i < e; i++) {
                    int next = moveArcs.getInt(i * 8);
                    if ((avoidFlags(segmentOf(next)) & avoid) == 0)
                        f.forward.offer(next, left + moveArcs.getInt(i * 8 + 4), -2 - s.state, -1);
                }
            } else if (!isPrivate(s.state)) f.forward.offer(s.state, left, -1, -1);
        }
        for (Snap s : starts) if (isPrivate(s.state)) leave(f, s, avoid);
        for (Snap s : arrivals) if (isPrivate(s.state)) arrive(f, s, avoid);
        for (Side side : new Side[]{f.forward, f.backward}) for (Label l : side.labels.values()) side.lowestSeed = Math.min(side.lowestSeed, l.distance);
        boolean[] live = {true, true};
        int turn = 0;
        while (live[0] || live[1]) {
            turn ^= 1;
            if (!live[turn]) turn ^= 1;
            boolean forwards = turn == 0;
            Side side = forwards ? f.forward : f.backward, other = forwards ? f.backward : f.forward;
            long[] head = side.queue.poll();
            if (head == null || (f.best != Long.MAX_VALUE && head[0] + other.lowestSeed >= (long) (f.best * stretch))) {
                live[turn] = false;
                continue;
            }
            int state = (int) head[1];
            Label label = side.labels.get(state);
            if (label.settled || head[0] > label.distance) continue;
            label.settled = true;
            if ((++f.settled & 1023) == 0 && Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("DriveMate work cancelled");
            Label back = other.labels.get(state);
            if (back != null) {
                long total = label.distance + back.distance;
                if (total >= 0) {
                    Long old = f.meetings.get(state);
                    if (old == null || total < old) f.meetings.put(state, total);
                    if (total < f.best) { f.best = total; f.bestState = state; }
                }
            }
            // Stall: a higher road already reaches this one more cheaply, so no shortest route goes on from here.
            ByteBuffer arcs = forwards ? downArcs : upArcs, first = forwards ? downFirst : upFirst;
            boolean stalled = false;
            for (int i = first.getInt(state * 4), e = first.getInt(state * 4 + 4); i < e; i++) {
                if ((arcFlags(arcs, i) & avoid) != 0) continue;
                Label higher = side.labels.get(arcTo(arcs, i));
                if (higher != null && higher.distance + arcWeight(arcs, i) < label.distance) { stalled = true; break; }
            }
            if (stalled) continue;
            arcs = forwards ? upArcs : downArcs;
            first = forwards ? upFirst : downFirst;
            for (int i = first.getInt(state * 4), e = first.getInt(state * 4 + 4); i < e; i++) {
                if ((arcFlags(arcs, i) & avoid) != 0) continue;
                side.offer(arcTo(arcs, i), label.distance + arcWeight(arcs, i), state, i);
            }
        }
        return f;
    }

    /** From a start on a private road: along private roads to the first public ones, which the search then goes on from. */
    private void leave(Found f, Snap start, int avoid) {
        Map<Integer, Long> distance = new HashMap<>();
        Map<Integer, Integer> from = new HashMap<>();
        PriorityQueue<long[]> queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
        long left = Math.round(cost(segmentOf(start.state)) * (1 - start.done));
        Snap same = f.ends.get(start.state);
        if (same != null && same.done >= start.done)
            direct(f, left - Math.round(cost(segmentOf(start.state)) * (1 - same.done)), Collections.singletonList(start.state));
        distance.put(start.state, left);
        queue.add(new long[]{left, start.state});
        for (int settled = 0; !queue.isEmpty() && settled < PRIVATE_SETTLE_LIMIT; settled++) {
            long[] head = queue.poll();
            int state = (int) head[1];
            if (head[0] > distance.get(state)) continue;
            for (int i = moveFirst.getInt(state * 4), e = moveFirst.getInt(state * 4 + 4); i < e; i++) {
                int next = moveArcs.getInt(i * 8);
                if ((avoidFlags(segmentOf(next)) & avoid & ~PRIVATE) != 0) continue;
                long d = head[0] + moveArcs.getInt(i * 8 + 4);
                if (isOwners(next) && !isOwners(state) && !isOwners(start.state)) d += OWNERS_MS;
                if (!isPrivate(next)) {
                    if (f.forward.offer(next, d, -1, -1)) f.lead.put(next, chain(from, start.state, state));
                    continue;
                }
                Snap end = f.ends.get(next);
                if (end != null) {
                    List<Integer> path = chain(from, start.state, state);
                    path.add(next);
                    direct(f, d - Math.round(cost(segmentOf(next)) * (1 - end.done)), path);
                }
                if (next != start.state && d < distance.getOrDefault(next, Long.MAX_VALUE)) {
                    distance.put(next, d);
                    from.put(next, state);
                    queue.add(new long[]{d, next});
                }
            }
        }
    }

    private static List<Integer> chain(Map<Integer, Integer> from, int first, int last) {
        List<Integer> out = new ArrayList<>();
        for (int state = last; state != first; state = from.get(state)) out.add(state);
        out.add(first);
        Collections.reverse(out);
        return out;
    }

    private static void direct(Found f, long total, List<Integer> path) {
        if (total < 0 || total >= f.best) return;
        f.best = total;
        f.bestState = path.get(path.size() - 1);
        f.direct = new ArrayList<>(path);
    }

    /** To an end on a private road: back along private roads to the public ones that lead in. */
    private void arrive(Found f, Snap end, int avoid) {
        Map<Integer, Long> distance = new HashMap<>();
        Map<Integer, Integer> onward = new HashMap<>();
        PriorityQueue<long[]> queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
        long past = -Math.round(cost(segmentOf(end.state)) * (1 - end.done));
        distance.put(end.state, past);
        queue.add(new long[]{past, end.state});
        for (int settled = 0; !queue.isEmpty() && settled < PRIVATE_SETTLE_LIMIT; settled++) {
            long[] head = queue.poll();
            int state = (int) head[1];
            if (head[0] > distance.get(state)) continue;
            for (int before : predecessors(state)) {
                if ((avoidFlags(segmentOf(before)) & avoid & ~PRIVATE) != 0) continue;
                for (int i = moveFirst.getInt(before * 4), e = moveFirst.getInt(before * 4 + 4); i < e; i++) {
                    if (moveArcs.getInt(i * 8) != state) continue;
                    long d = head[0] + moveArcs.getInt(i * 8 + 4);
                    if (isOwners(state) && !isOwners(before) && !isOwners(end.state)) d += OWNERS_MS;
                    if (!isPrivate(before)) {
                        if (f.backward.offer(before, d, -1, -1)) {
                            List<Integer> path = new ArrayList<>();
                            for (Integer s = state; s != null; s = onward.get(s)) path.add(s);
                            f.tail.put(before, path);
                        }
                    } else if (before != end.state && d < distance.getOrDefault(before, Long.MAX_VALUE)) {
                        distance.put(before, d);
                        onward.put(before, state);
                        queue.add(new long[]{d, before});
                    }
                }
            }
        }
    }

    /** The states that may have a move into this one: those of the roads touching its first point. */
    private List<Integer> predecessors(int state) {
        int first = pointOf(state, 0);
        long id = nodeId(first);
        long y = (pointLat(first) + 90_000_000L) / cellSize, x = (pointLon(first) + 180_000_000L) / cellSize;
        List<Integer> out = new ArrayList<>();
        int c = cell(y << 32 | x);
        if (c < 0) return out;
        Set<Integer> seen = new HashSet<>();
        for (int i = cellFirst.getInt(c * 4), end = cellFirst.getInt(c * 4 + 4); i < end; i++) {
            int segment = cellSegments.getInt(i * 4);
            if (!seen.add(segment)) continue;
            for (int before = segment * 2; before < segment * 2 + 2; before++) {
                if (!open(before) || nodeId(pointOf(before, length(segment) - 1)) != id) continue;
                out.add(before);
                out.addAll(copies.getOrDefault(before, Collections.emptyList()));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ turning the answer back into roads
    private int arcBetween(ByteBuffer arcs, ByteBuffer first, int state, int target, int weight, int flags) {
        for (int i = first.getInt(state * 4), e = first.getInt(state * 4 + 4); i < e; i++)
            if (arcTo(arcs, i) == target && arcWeight(arcs, i) == weight && arcFlags(arcs, i) == flags) return i;
        return -1;
    }

    /** Appends to {@code out} the states driven for the shortcut from → to, {@code to} included. */
    private void unpack(int from, int to, int weight, int middle, int flags, List<Integer> out) throws IOException {
        Deque<int[]> todo = new ArrayDeque<>();
        todo.push(new int[]{from, to, weight, middle, flags});
        while (!todo.isEmpty()) {
            int[] a = todo.pop();
            if (a[3] == -1) { out.add(a[1]); continue; }
            int m = a[3];
            int[] first = null, second = null;
            for (int i = downFirst.getInt(m * 4), e = downFirst.getInt(m * 4 + 4); i < e && first == null; i++) {
                if (arcTo(downArcs, i) != a[0]) continue;
                int w = arcWeight(downArcs, i), fl = arcFlags(downArcs, i);
                for (int f2 = 0; f2 < 64; f2++) {
                    if ((fl | f2) != a[4]) continue;
                    int j = arcBetween(upArcs, upFirst, m, a[1], a[2] - w, f2);
                    if (j < 0) continue;
                    first = new int[]{a[0], m, w, arcMid(downArcs, i), fl};
                    second = new int[]{m, a[1], a[2] - w, arcMid(upArcs, j), f2};
                    break;
                }
            }
            if (first == null) throw new IOException("Broken shortcut in routing core");
            todo.push(second);
            todo.push(first);
        }
    }

    /** The states of the route through {@code meet}, start road first. */
    private List<Integer> states(Found f, int meet) throws IOException {
        if (f.direct != null && meet == f.bestState) return f.direct;
        Deque<int[]> up = new ArrayDeque<>();
        int state = meet;
        Label label = f.forward.labels.get(state);
        while (label.arc >= 0) {
            up.push(new int[]{label.parent, state, label.arc});
            state = label.parent;
            label = f.forward.labels.get(state);
        }
        List<Integer> out = new ArrayList<>();
        if (label.parent <= -2) out.add(-2 - label.parent);
        if (label.parent == -1 && f.lead.containsKey(state)) out.addAll(f.lead.get(state));
        out.add(state);
        for (int[] a : up) unpack(a[0], a[1], arcWeight(upArcs, a[2]), arcMid(upArcs, a[2]), arcFlags(upArcs, a[2]), out);
        state = meet;
        label = f.backward.labels.get(state);
        while (label.arc >= 0) {
            int i = label.arc;
            unpack(state, label.parent, arcWeight(downArcs, i), arcMid(downArcs, i), arcFlags(downArcs, i), out);
            state = label.parent;
            label = f.backward.labels.get(state);
        }
        if (f.tail.containsKey(state)) out.addAll(f.tail.get(state));
        return out;
    }

    /** What else a driver could do where the route passes from one segment to the next. */
    private void junction(Route route, int from, int taken, int at) {
        Set<Integer> out = new LinkedHashSet<>();
        for (int i = moveFirst.getInt(from * 4), e = moveFirst.getInt(from * 4 + 4); i < e; i++) {
            int next = moveArcs.getInt(i * 8);
            if (segmentOf(next) != segmentOf(from)) out.add(base(next));
        }
        out.add(base(taken));
        List<Exit> others = new ArrayList<>();
        // Private turnings are not exits for traffic on a public road.
        // A road signed "access only" (destination) is not a through choice, but a driver sees it and counts it as an exit
        // of a roundabout; it is kept in the exit list and left out of the number of real choices.
        List<Integer> accessOnly = new ArrayList<>();
        if (!isPrivate(from)) {
            for (int b : out) if (b != base(taken) && isPrivate(b) && !isOwners(b)) accessOnly.add(b);
            out.removeIf(b -> b != base(taken) && isPrivate(b));
        }
        route.choices.put(at, out.size());
        List<Integer> shown = new ArrayList<>(out);
        shown.addAll(accessOnly);
        for (int b : shown)
            if (b != base(taken) && length(b >>> 1) > 1)
                others.add(new Exit(way(b >>> 1), GeoMath.bearingDegrees(point(pointOf(b, 0)), point(pointOf(b, 1)))));
        route.exits.put(at, others);
    }

    private Route build(Found f, List<Integer> states) {
        Route route = new Route();
        route.settled = f.settled;
        for (int i = 0; i < states.size(); i++) {
            int state = states.get(i), segment = segmentOf(state), n = length(segment);
            int from = i == 0 ? f.starts.get(state).k : 0, to = i == states.size() - 1 ? f.ends.get(state).k : n - 1;
            GeoMath.Point previous = point(pointOf(state, from));
            if (i == 0) { route.points.add(previous); route.nodeIds.add(nodeId(pointOf(state, from))); route.elapsedSeconds.add(0.0); }
            else junction(route, states.get(i - 1), state, route.points.size() - 1);
            double metres = 0;
            long way = way(segment);
            double[] whole = along(segment);
            double secondsPerMetre = whole[n - 1] > 0 ? realMs(segment) / 1000.0 / whole[n - 1] : 0;
            for (int k = from + 1; k <= to; k++) {
                int index = pointOf(state, k);
                GeoMath.Point p = point(index);
                metres += GeoMath.distance(previous, p);
                previous = p;
                route.points.add(p);
                route.nodeIds.add(nodeId(index));
                route.ways.add(way);
                route.elapsedSeconds.add(route.seconds + secondsPerMetre * metres);
            }
            route.metres += metres;
            route.seconds += secondsPerMetre * metres;
        }
        return route;
    }

    /**
     * For the tests only. Returns {the hierarchy's answer, a plain search of every move, the cost of the unpacked
     * states, steps that are not moves}, in search ms; -1 where there is no route.
     */
    long[] check(GeoMath.Point from, GeoMath.Point to, RoutePreferences preferences) throws IOException {
        int avoid = avoid(preferences) | PRIVATE;
        List<Snap> starts = snaps(from, true, avoid), ends = snaps(to, false, avoid);
        starts = at(starts, starts.get(0));
        ends = at(ends, ends.get(0));
        Found f = search(starts, ends, avoid, 1);
        long unpacked = -1, wrong = 0;
        if (f.bestState >= 0) {
            List<Integer> states = states(f, f.bestState);
            Snap first = f.starts.get(states.get(0)), last = f.ends.get(states.get(states.size() - 1));
            unpacked = Math.round(cost(segmentOf(first.state)) * (1 - first.done)) - Math.round(cost(segmentOf(last.state)) * (1 - last.done));
            for (int i = 1; i < states.size(); i++) {
                boolean move = false;
                for (int k = moveFirst.getInt(states.get(i - 1) * 4), e = moveFirst.getInt(states.get(i - 1) * 4 + 4); k < e; k++)
                    if (moveArcs.getInt(k * 8) == states.get(i)) {
                        move = true;
                        unpacked += moveArcs.getInt(k * 8 + 4);
                    }
                if (!move || (avoidFlags(segmentOf(states.get(i))) & avoid) != 0) wrong++;
            }
        }
        // Plain search: label = cost to the end of a state.
        Map<Integer, Long> distance = new HashMap<>();
        PriorityQueue<long[]> queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
        Map<Integer, Snap> goals = new HashMap<>();
        for (Snap s : ends) {
            goals.put(s.state, s);
            for (int copy : copies.getOrDefault(s.state, Collections.emptyList())) goals.put(copy, s);
        }
        long plain = -1;
        for (Snap s : starts) {
            long left = Math.round(cost(segmentOf(s.state)) * (1 - s.done));
            Snap end = goals.get(s.state);
            if (end != null && end.done >= s.done) {
                long direct = left - Math.round(cost(segmentOf(s.state)) * (1 - end.done));
                if (plain < 0 || direct < plain) plain = direct;
            }
            // seeded from the moves, so that coming round to the start road again is found too
            for (int i = moveFirst.getInt(s.state * 4), e = moveFirst.getInt(s.state * 4 + 4); i < e; i++) {
                int next = moveArcs.getInt(i * 8);
                long d = left + moveArcs.getInt(i * 8 + 4);
                if ((avoidFlags(segmentOf(next)) & avoid) == 0 && d < distance.getOrDefault(next, Long.MAX_VALUE)) {
                    distance.put(next, d);
                    queue.add(new long[]{d, next});
                }
            }
        }
        while (!queue.isEmpty()) {
            long[] head = queue.poll();
            int state = (int) head[1];
            if (head[0] > distance.get(state)) continue;
            if (plain >= 0 && head[0] - 3_600_000 > plain) break;
            Snap goal = goals.get(state);
            if (goal != null) {
                long total = head[0] - Math.round(cost(segmentOf(state)) * (1 - goal.done));
                if (plain < 0 || total < plain) plain = total;
            }
            for (int i = moveFirst.getInt(state * 4), e = moveFirst.getInt(state * 4 + 4); i < e; i++) {
                int next = moveArcs.getInt(i * 8);
                long d = head[0] + moveArcs.getInt(i * 8 + 4);
                if ((avoidFlags(segmentOf(next)) & avoid) == 0 && d < distance.getOrDefault(next, Long.MAX_VALUE)) {
                    distance.put(next, d);
                    queue.add(new long[]{d, next});
                }
            }
        }
        return new long[]{f.bestState < 0 ? -1 : f.best, plain, unpacked, wrong};
    }

    private static int avoid(RoutePreferences p) {
        return (p.avoidMotorways ? 1 : 0) | (p.avoidTolls ? 2 : 0) | (p.avoidFerries ? 4 : 0) | (p.avoidUnpaved ? 8 : 0);
    }

    /** Whether this road belongs to a network big enough to drive about on. */
    private boolean mainRoad(Snap s) { return partSizes.getInt(parts.getInt(s.state * 4) * 4) > 1000; }

    public Route route(GeoMath.Point from, GeoMath.Point to, RoutePreferences preferences) throws IOException {
        return routes(from, to, preferences, 1).get(0);
    }

    /** The best route, followed by up to {@code wanted - 1} clearly different ones that are not much slower. */
    public List<Route> routes(GeoMath.Point from, GeoMath.Point to, RoutePreferences preferences, int wanted) throws IOException {
        return routes(from, to, preferences, wanted, Double.NaN);
    }

    /** @param heading the way the car is pointing, in degrees, or NaN: the route then starts off that way if it can */
    public List<Route> routes(GeoMath.Point from, GeoMath.Point to, RoutePreferences preferences, int wanted, double heading)
            throws IOException {
        int avoid = avoid(preferences);
        List<Snap> starts = preferPublic(near(from, true, avoid)), ends = preferPublic(near(to, false, avoid));
        avoid |= PRIVATE;
        double stretch = wanted > 1 ? ALTERNATIVE_STRETCH : 1;
        // A road behind a gate is used only when there is no way without one.
        Found f = null;
        if (Double.isFinite(heading)) {
            List<Snap> ahead = ahead(starts, heading);
            if (!ahead.isEmpty()) {
                f = search(at(ahead, ahead.get(0)), at(ends, ends.get(0)), avoid | GATE, stretch);
                if (f.bestState < 0) f = null;
            }
        }
        if (f == null) f = search(at(starts, starts.get(0)), at(ends, ends.get(0)), avoid | GATE, stretch);
        if (f.bestState < 0) f = search(at(starts, starts.get(0)), at(ends, ends.get(0)), avoid, stretch);
        if (f.bestState < 0) {
            // The nearest road is cut off (a private yard, a one-way pocket): use the nearest ends on one connected
            // network. One end is often fine as it is, so only move both when moving one is not enough.
            Snap a = null, b = null;
            double score = Double.MAX_VALUE;
            Map<Integer, Snap> endParts = new LinkedHashMap<>(), startParts = new LinkedHashMap<>();
            for (Snap s : ends) if (mainRoad(s)) endParts.putIfAbsent(parts.getInt(s.state * 4), s);
            for (Snap s : starts) if (mainRoad(s)) startParts.putIfAbsent(parts.getInt(s.state * 4), s);
            List<Snap[]> single = new ArrayList<>();
            // The nearest road itself may be the one that is cut off (the carriageway coming the other way), with a
            // cul-de-sac beside it too small to count as a main road: try the next nearest places before going further.
            for (Snap e : nextNearest(ends, endParts.values())) single.add(new Snap[]{starts.get(0), e});
            for (Snap s : nextNearest(starts, startParts.values())) single.add(new Snap[]{s, ends.get(0)});
            int tries = 0;
            for (Snap e : endParts.values()) if (tries++ < 3) single.add(new Snap[]{starts.get(0), e});
            tries = 0;
            for (Snap s : startParts.values()) if (tries++ < 3) single.add(new Snap[]{s, ends.get(0)});
            single.sort(Comparator.comparingDouble((Snap[] p) -> 2 * p[0].metres + p[1].metres));
            for (Snap[] pair : single) {
                f = search(at(starts, pair[0]), at(ends, pair[1]), avoid, stretch);
                if (f.bestState >= 0) break;
            }
            for (Snap s : starts) {
                Snap e = endParts.get(parts.getInt(s.state * 4));
                if (e != null && 2 * s.metres + e.metres < score) { score = 2 * s.metres + e.metres; a = s; b = e; }
            }
            if (f.bestState < 0 && a != null) f = search(at(starts, a), at(ends, b), avoid, stretch);
            if (f.bestState < 0) f = nearestJoined(from, to, starts, ends, avoid, stretch);
            if (f.bestState < 0) throw new IOException("No connected route");
        }
        List<Route> out = new ArrayList<>();
        List<Integer> bestStates = states(f, f.bestState);
        out.add(build(f, bestStates));
        if (wanted > 1) alternatives(f, bestStates, wanted, out);
        for (Route route : out) {
            route.startShortMetres = GeoMath.distance(from, route.points.get(0));
            route.endShortMetres = GeoMath.distance(to, route.points.get(route.points.size() - 1));
        }
        return out;
    }

    /** Alternatives through other places where the two searches met. */
    private void alternatives(Found f, List<Integer> best, int wanted, List<Route> out) throws IOException {
        List<Meeting> others = new ArrayList<>();
        for (Map.Entry<Integer, Long> m : f.meetings.entrySet())
            if (m.getValue() <= f.best * ALTERNATIVE_STRETCH) others.add(new Meeting(m.getKey(), m.getValue()));
        others.sort(Comparator.comparingLong((Meeting m) -> m.total).thenComparingInt(m -> m.state));
        List<Set<Integer>> taken = new ArrayList<>();
        taken.add(new HashSet<>(best));
        Set<Integer> covered = new HashSet<>(best);
        int tried = 0;
        for (Meeting m : others) {
            if (out.size() >= wanted || tried >= 40) return;
            if (covered.contains(m.state)) continue;
            tried++;
            List<Integer> states = states(f, m.state);
            covered.addAll(states);
            Set<Integer> segments = new HashSet<>();
            boolean loop = false;
            for (int s : states) loop |= !segments.add(segmentOf(s));
            if (loop) continue;
            boolean different = true;
            for (Set<Integer> other : taken) {
                long shared = 0, total = 0;
                for (int s : states) {
                    total += cost(segmentOf(s));
                    if (other.contains(s)) shared += cost(segmentOf(s));
                }
                different &= shared <= total * ALTERNATIVE_SHARED;
            }
            if (!different) continue;
            taken.add(new HashSet<>(states));
            out.add(build(f, states));
        }
    }
}
