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
}
