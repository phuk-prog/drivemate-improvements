package com.drivemate.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Free-drive road context from the routing core, for places no road pack covers: the same rows the tiles give
 * (way id, tags, coordinates e7, node ids) and on-road speed cameras. The core stores a way as segments between
 * junctions; segments of one way are joined back end to start in the way's own direction, because the free-drive
 * matcher looks a road up by its id and follows its node list. A core built with the way order (format 4, flag bit 0)
 * gives every segment's mapped order, so rows follow the map exactly and keep all tags. Older cores: one-way segments
 * follow their open direction, and two-way rows drop direction-dependent tags, as their mapped order is not known. Cameras mapped beside the
 * road (not on it) are not in the core, so only on-road cameras are given.
 */
final class CoreRoadContext {
    private CoreRoadContext() {}

    static final int MAX_SEGMENTS = 20_000;

    static NativeRegionalRouter.RoadContext build(DmCoreEngine engine, CoreWays ways, GeoMath.Point p) throws Exception {
        double[] bounds = DmUnifiedRegion.localBounds(p, null);
        Area a = area(engine, ways, bounds, java.util.Collections.<Long>emptySet(), MAX_SEGMENTS);
        return new NativeRegionalRouter.RoadContext(Collections.unmodifiableList(a.rows), bounds,
                NativeMapScene.browse(a.features, bounds), Collections.unmodifiableList(a.cameras));
    }

    /** The roads of an area as tile rows: e7 rows for the matcher, e6 rows for the map, and on-road cameras. */
    static final class Area {
        final List<JSONArray> rows = new ArrayList<>(), features = new ArrayList<>(), cameras = new ArrayList<>();
    }

    /** Roads with a point in {@code bounds}, one row per way, leaving out the ways in {@code skip}. */
    static Area area(DmCoreEngine engine, CoreWays ways, double[] bounds, java.util.Set<Long> skip, int maxSegments) throws Exception {
        Map<Long, List<DmCoreEngine.Road>> byWay = new LinkedHashMap<>();
        for (DmCoreEngine.Road r : engine.roadsIn(bounds, maxSegments))
            if (!skip.contains(r.way)) byWay.computeIfAbsent(r.way, k -> new ArrayList<>()).add(r);
        Area out = new Area();
        java.util.Set<Long> cameraSeen = new java.util.HashSet<>();
        for (Map.Entry<Long, List<DmCoreEngine.Road>> e : byWay.entrySet()) {
            JSONObject tags = ways.way(e.getKey());
            if (tags == null || !tags.has("highway")) continue;
            List<DmCoreEngine.Road> oriented = new ArrayList<>();
            boolean reverseTag = "-1".equals(tags.optString("oneway"));
            for (DmCoreEngine.Road r : e.getValue()) oriented.add(orient(r, reverseTag));
            // One row per way: the map and the matcher both look a way up by its id. When the way leaves the area and
            // comes back, the longest stretch is kept (the others are at the edge of the area).
            List<DmCoreEngine.Road> piece = longest(join(oriented));
            JSONArray e7 = new JSONArray(), e6 = new JSONArray(), refs = new JSONArray();
            for (int s = 0; s < piece.size(); s++) {
                DmCoreEngine.Road r = piece.get(s);
                for (int k = s == 0 ? 0 : 1; k < r.nodes.length; k++) {   // shared junction point once
                    e7.put(new JSONArray().put(r.lat[k] * 10L).put(r.lon[k] * 10L));
                    e6.put(new JSONArray().put(r.lat[k]).put(r.lon[k]));
                    refs.put(r.nodes[k]);
                    JSONObject node = ways.node(r.nodes[k]);
                    if (node != null && "speed_camera".equals(node.optString("highway"))
                            && inside(bounds, r.lat[k], r.lon[k]) && cameraSeen.add(r.nodes[k]))
                        out.cameras.add(new JSONArray().put(r.nodes[k]).put(r.lat[k]).put(r.lon[k]).put(node));
                }
            }
            // The core does not record whether a two-way segment runs with or against the way's mapped order,
            // so tags that depend on it (maxspeed:forward, lanes:backward ...) would be read the wrong way
            // round half the time. They are left out there: no limit shown is safer than the wrong one.
            JSONObject rowTags = allOneWay(piece) || inMapOrder(piece) ? tags : withoutDirectional(tags);
            out.rows.add(new JSONArray().put(e.getKey().longValue()).put(rowTags).put(e7).put(refs));
            out.features.add(new JSONArray().put(e.getKey().longValue()).put(rowTags).put(e6).put(refs));
        }
        return out;
    }

    private static final double[] MARGINS = {1, .65, .4, .2};

    /**
     * The drawn road picture for a core route, as the tiles give it for theirs: every road the route uses (from the
     * route's own points, so each step lies on its road) and the roads around it from the core. The surroundings follow
     * the tile rules: the route's box at shrinking margins, else the area around the start, else the route roads alone.
     * The route's roadside events ride on the scene, as on a tile route.
     */
    static NativeMapScene routeScene(DmCoreEngine engine, CoreWays ways, DmCoreEngine.Route path,
                                     NativeRouteIntelligence.Result roadside) throws Exception {
        Map<Long, JSONArray> routeRows = routeRows(ways, path);
        List<double[]> tries = new ArrayList<>();
        for (double m : MARGINS) {
            try { tries.add(DmUnifiedRegion.displayBounds(path.points, false, m)); } catch (IOException tooWide) { /* next */ }
        }
        tries.add(DmUnifiedRegion.localBounds(path.points.get(0), null));
        for (double[] bounds : tries) {
            try {
                Area around = area(engine, ways, bounds, routeRows.keySet(), 16_000);
                List<JSONArray> rows = new ArrayList<>(routeRows.values());
                rows.addAll(around.features);
                if (rows.size() > 16_000) continue;
                return withRoadside(NativeMapScene.create(rows, path.points, path.ways, path.nodeIds, bounds), roadside);
            } catch (IOException dense) {
                android.util.Log.w("CoreRoadContext", "Route surroundings unavailable: " + dense.getMessage());
            }
        }
        GeoMath.Point o = path.points.get(0);
        double[] origin = {o.lon, o.lat, o.lon, o.lat};
        return withRoadside(NativeMapScene.create(new ArrayList<>(routeRows.values()), path.points, path.ways, path.nodeIds, origin), roadside);
    }

    /**
     * One map row per road the route uses, made from the route's own points on it (in driving order). A road the route
     * uses in two separate stretches cannot be one line, so that throws and the route keeps no drawn picture.
     */
    static Map<Long, JSONArray> routeRows(CoreWays ways, DmCoreEngine.Route path) throws Exception {
        Map<Long, JSONArray> rows = new LinkedHashMap<>();
        Map<Long, Integer> lastStep = new java.util.HashMap<>();
        for (int i = 0; i < path.ways.size(); i++) {
            long way = path.ways.get(i);
            JSONArray row = rows.get(way);
            if (row == null) {
                JSONObject tags = ways.way(way);
                if (tags == null) throw new IOException("Route road missing from the road facts");
                JSONArray coords = new JSONArray(), refs = new JSONArray();
                coords.put(e6(path.points.get(i)));
                refs.put(path.nodeIds.get(i).longValue());
                row = new JSONArray().put(way).put(withoutDirectional(tags)).put(coords).put(refs);
                rows.put(way, row);
            } else if (lastStep.get(way) != i - 1) {
                throw new IOException("Route uses one road in two separate stretches");
            }
            row.getJSONArray(2).put(e6(path.points.get(i + 1)));
            row.getJSONArray(3).put(path.nodeIds.get(i + 1).longValue());
            lastStep.put(way, i);
        }
        return rows;
    }

    private static NativeMapScene withRoadside(NativeMapScene scene, NativeRouteIntelligence.Result roadside) {
        return roadside == null ? scene : scene.withIntelligence(roadside);
    }

    private static JSONArray e6(GeoMath.Point p) {
        return new JSONArray().put(Math.round(p.lat * 1e6)).put(Math.round(p.lon * 1e6));
    }

    private static boolean inside(double[] b, int lat, int lon) {
        return lon >= b[0] * 1e6 && lon <= b[2] * 1e6 && lat >= b[1] * 1e6 && lat <= b[3] * 1e6;
    }

    /**
     * The core stores a segment in either direction. For a one-way segment the point order is set to match the map's
     * way order, as the tiles give it: the open direction, or against it for a way tagged oneway=-1. A two-way
     * segment is left as stored (join may turn it round).
     */
    static DmCoreEngine.Road orient(DmCoreEngine.Road r, boolean reverseTag) {
        // A core built with the way order says exactly which way the map runs: use it for every segment.
        if (r.mapOrder != 0) return r.mapOrder > 0 ? r : r.reversed();
        if (r.twoWay() || (!r.forward && !r.back)) return r;
        boolean wantForwardOpen = !reverseTag;
        return r.forward == wantForwardOpen ? r : r.reversed();
    }

    /**
     * Chains a way's segments end to start. One-way segments keep their direction; a two-way segment (or a piece made
     * only of two-way segments) may be turned round to join. Pieces that do not touch stay separate.
     */
    static List<List<DmCoreEngine.Road>> join(List<DmCoreEngine.Road> segments) {
        List<List<DmCoreEngine.Road>> pieces = new ArrayList<>();
        for (DmCoreEngine.Road r : segments) { List<DmCoreEngine.Road> one = new ArrayList<>(); one.add(r); pieces.add(one); }
        boolean merged = true;
        while (merged) {
            merged = false;
            outer:
            for (int i = 0; i < pieces.size(); i++) for (int j = 0; j < pieces.size(); j++) {
                if (i == j) continue;
                List<DmCoreEngine.Road> a = pieces.get(i), b = pieces.get(j);
                DmCoreEngine.Road last = a.get(a.size() - 1);
                if (last.nodes[last.nodes.length - 1] == b.get(0).nodes[0]) {
                    a.addAll(b); pieces.remove(j); merged = true; break outer;
                }
                if (allTwoWay(b) && !inMapOrder(b) && last.nodes[last.nodes.length - 1] == lastNode(b)) {
                    a.addAll(reverse(b)); pieces.remove(j); merged = true; break outer;
                }
            }
        }
        return pieces;
    }

    private static long lastNode(List<DmCoreEngine.Road> piece) {
        DmCoreEngine.Road r = piece.get(piece.size() - 1);
        return r.nodes[r.nodes.length - 1];
    }

    /** Every segment is in its way's mapped order (a core built with the way order), so directional tags read right. */
    static boolean inMapOrder(List<DmCoreEngine.Road> piece) {
        for (DmCoreEngine.Road r : piece) if (r.mapOrder <= 0) return false;
        return true;
    }

    private static boolean allTwoWay(List<DmCoreEngine.Road> piece) {
        for (DmCoreEngine.Road r : piece) if (!r.twoWay()) return false;
        return true;
    }

    private static List<DmCoreEngine.Road> reverse(List<DmCoreEngine.Road> piece) {
        List<DmCoreEngine.Road> out = new ArrayList<>();
        for (int k = piece.size() - 1; k >= 0; k--) out.add(piece.get(k).reversed());
        return out;
    }

    private static boolean allOneWay(List<DmCoreEngine.Road> piece) {
        for (DmCoreEngine.Road r : piece) if (r.twoWay()) return false;
        return true;
    }

    /** The tags without any key that means something only in one direction of the way. */
    static JSONObject withoutDirectional(JSONObject tags) throws org.json.JSONException {
        JSONObject out = new JSONObject();
        for (java.util.Iterator<String> it = tags.keys(); it.hasNext(); ) {
            String k = it.next();
            if (k.contains(":forward") || k.contains(":backward")) continue;
            out.put(k, tags.get(k));
        }
        return out;
    }

    private static List<DmCoreEngine.Road> longest(List<List<DmCoreEngine.Road>> pieces) {
        List<DmCoreEngine.Road> best = pieces.get(0);
        int most = -1;
        for (List<DmCoreEngine.Road> piece : pieces) {
            int n = 0;
            for (DmCoreEngine.Road r : piece) n += r.nodes.length;
            if (n > most) { most = n; best = piece; }
        }
        return best;
    }
}
