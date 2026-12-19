package com.drivemate.app;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

public class CoreRoadContextTest {
    private static DmCoreEngine.Road road(long way, boolean forward, boolean back, long... nodes) {
        int[] la = new int[nodes.length], lo = new int[nodes.length];
        for (int i = 0; i < nodes.length; i++) { la[i] = (int) nodes[i]; lo[i] = (int) -nodes[i]; }
        return new DmCoreEngine.Road(way, la, lo, nodes, forward, back);
    }

    private static long[] flat(List<DmCoreEngine.Road> piece) {
        long[] out = new long[0];
        for (int s = 0; s < piece.size(); s++) {
            long[] n = piece.get(s).nodes;
            long[] add = s == 0 ? n : Arrays.copyOfRange(n, 1, n.length);
            long[] grown = Arrays.copyOf(out, out.length + add.length);
            System.arraycopy(add, 0, grown, out.length, add.length);
            out = grown;
        }
        return out;
    }

    @Test public void oneWayFollowsTheOpenDirection() {
        DmCoreEngine.Road stored = road(1, false, true, 3, 2, 1);   // only drivable against stored order
        assertArrayEquals(new long[]{1, 2, 3}, CoreRoadContext.orient(stored, false).nodes);
        assertArrayEquals(new long[]{3, 2, 1}, CoreRoadContext.orient(stored, true).nodes);   // oneway=-1
        assertTrue(CoreRoadContext.orient(stored, false).forward);
    }

    @Test public void twoWayPiecesTurnRoundToJoin() {
        List<List<DmCoreEngine.Road>> joined = CoreRoadContext.join(Arrays.asList(
                road(1, true, true, 1, 2, 3), road(1, true, true, 5, 4, 3), road(1, true, true, 5, 6)));
        assertEquals(1, joined.size());
        assertArrayEquals(new long[]{1, 2, 3, 4, 5, 6}, flat(joined.get(0)));
    }

    @Test public void oneWayPiecesAreNeverTurnedRound() {
        List<List<DmCoreEngine.Road>> joined = CoreRoadContext.join(Arrays.asList(
                road(1, true, false, 1, 2, 3), road(1, true, false, 5, 4, 3)));
        assertEquals(2, joined.size());
    }

    @Test public void directionalTagsDropped() throws Exception {
        JSONObject t = new JSONObject().put("highway", "primary").put("maxspeed", "30 mph")
                .put("maxspeed:forward", "40 mph").put("lanes:backward", "1").put("lanes", "2");
        JSONObject out = CoreRoadContext.withoutDirectional(t);
        assertEquals("30 mph", out.getString("maxspeed"));
        assertEquals("2", out.getString("lanes"));
        assertFalse(out.has("maxspeed:forward"));
        assertFalse(out.has("lanes:backward"));
    }

    private static DmCoreEngine.Route route(long[] ways, long[] nodes) {
        DmCoreEngine.Route r = new DmCoreEngine.Route();
        for (int i = 0; i < nodes.length; i++) { r.points.add(new GeoMath.Point(53.4 + i * 0.001, -2.2)); r.nodeIds.add(nodes[i]); }
        for (long w : ways) r.ways.add(w);
        return r;
    }

    private static CoreWays fixture() throws Exception {
        return new CoreWays(new java.io.File(CoreRoadContextTest.class.getClassLoader().getResource("ways02.bin").getFile()).getPath());
    }

    @Test public void routeRowsFollowTheRouteOneRowPerRoad() throws Exception {
        java.util.Map<Long, org.json.JSONArray> rows = CoreRoadContext.routeRows(fixture(),
                route(new long[]{101, 101, 103}, new long[]{1, 2, 3, 4}));
        assertEquals(2, rows.size());
        assertEquals("[1,2,3]", rows.get(101L).getJSONArray(3).toString());
        assertEquals("[3,4]", rows.get(103L).getJSONArray(3).toString());
        assertEquals(3, rows.get(101L).getJSONArray(2).length());
        assertEquals("M1", rows.get(101L).getJSONObject(1).getString("ref"));
    }

    @Test public void oneRoadInTwoStretchesIsRefused() throws Exception {
        try {
            CoreRoadContext.routeRows(fixture(), route(new long[]{101, 103, 101}, new long[]{1, 2, 3, 4}));
            fail("a road used twice apart cannot be one map row");
        } catch (java.io.IOException expected) { }
    }

    private static DmCoreEngine.Road mapped(long way, int order, long... nodes) {
        int[] la = new int[nodes.length], lo = new int[nodes.length];
        return new DmCoreEngine.Road(way, la, lo, nodes, true, true, order);
    }

    @Test public void knownMapOrderTurnsEveryRoadToTheMap() {
        // Stored against the map: turned round, even though it is two-way.
        DmCoreEngine.Road against = mapped(1, -1, 3, 2, 1);
        DmCoreEngine.Road o = CoreRoadContext.orient(against, false);
        assertArrayEquals(new long[]{1, 2, 3}, o.nodes);
        assertEquals(1, o.mapOrder);
        // Joined pieces keep the map order and count as such (directional tags kept).
        List<List<DmCoreEngine.Road>> joined = CoreRoadContext.join(Arrays.asList(
                CoreRoadContext.orient(mapped(1, 1, 1, 2, 3), false), CoreRoadContext.orient(mapped(1, -1, 5, 4, 3), false)));
        assertEquals(1, joined.size());
        assertArrayEquals(new long[]{1, 2, 3, 4, 5}, flat(joined.get(0)));
        assertTrue(CoreRoadContext.inMapOrder(joined.get(0)));
    }

    @Test public void unknownMapOrderIsNotTreatedAsMapOrder() {
        assertFalse(CoreRoadContext.inMapOrder(Arrays.asList(mapped(1, 0, 1, 2))));
    }
}
