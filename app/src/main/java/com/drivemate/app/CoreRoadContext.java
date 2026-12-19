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
 * matcher looks a road up by its id and follows its node list. One-way segments follow the way's mapped order;
 * two-way rows drop direction-dependent tags, as the core does not keep their mapped order. Cameras mapped beside the
 * road (not on it) are not in the core, so only on-road cameras are given.
 */
final class CoreRoadContext {
    private CoreRoadContext() {}

    static final int MAX_SEGMENTS = 20_000;

    static NativeRegionalRouter.RoadContext build(DmCoreEngine engine, CoreWays ways, GeoMath.Point p) throws Exception {
        double[] bounds = DmUnifiedRegion.localBounds(p, null);
        Map<Long, List<DmCoreEngine.Road>> byWay = new LinkedHashMap<>();
        for (DmCoreEngine.Road r : engine.roadsIn(bounds, MAX_SEGMENTS))
            byWay.computeIfAbsent(r.way, k -> new ArrayList<>()).add(r);
        List<JSONArray> rows = new ArrayList<>(), features = new ArrayList<>(), cameras = new ArrayList<>();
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
            {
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
                            cameras.add(new JSONArray().put(r.nodes[k]).put(r.lat[k]).put(r.lon[k]).put(node));
                    }
                }
                // The core does not record whether a two-way segment runs with or against the way's mapped order,
                // so tags that depend on it (maxspeed:forward, lanes:backward ...) would be read the wrong way
                // round half the time. They are left out there: no limit shown is safer than the wrong one.
                JSONObject rowTags = allOneWay(piece) ? tags : withoutDirectional(tags);
                rows.add(new JSONArray().put(e.getKey().longValue()).put(rowTags).put(e7).put(refs));
                features.add(new JSONArray().put(e.getKey().longValue()).put(rowTags).put(e6).put(refs));
            }
        }
        return new NativeRegionalRouter.RoadContext(Collections.unmodifiableList(rows), bounds,
                NativeMapScene.browse(features, bounds), Collections.unmodifiableList(cameras));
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
                if (allTwoWay(b) && last.nodes[last.nodes.length - 1] == lastNode(b)) {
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
