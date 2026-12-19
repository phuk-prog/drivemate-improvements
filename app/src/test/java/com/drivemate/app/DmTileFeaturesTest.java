package com.drivemate.app;

import static org.junit.Assert.*;
import java.util.Random;
import org.json.*;
import org.junit.Test;

public class DmTileFeaturesTest {
    /** Value plus Java type, recursively, so Integer vs Long differences fail the test. */
    static String deep(Object o) {
        if (o instanceof JSONArray) { JSONArray a = (JSONArray) o; StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length(); i++) b.append(deep(a.opt(i))).append(','); return b.append(']').toString(); }
        if (o instanceof JSONObject) return "O" + o;
        return o.getClass().getSimpleName() + ":" + o;
    }

    static String rows(int count, long seed) {
        Random r = new Random(seed); StringBuilder t = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) t.append(',');
            long id = r.nextBoolean() ? r.nextInt(1_000_000) : 3_000_000_000L + r.nextInt(1000);
            int n = 1 + r.nextInt(8); StringBuilder c = new StringBuilder("["), refs = new StringBuilder("[");
            for (int k = 0; k < n; k++) { if (k > 0) { c.append(','); refs.append(','); }
                c.append('[').append(50_000_000 + r.nextInt(9_000_000)).append(',').append(-8_000_000 + r.nextInt(10_000_000)).append(']');
                refs.append(r.nextBoolean() ? r.nextInt(100000) : 12_000_000_000L + r.nextInt(1000)); }
            c.append(']'); refs.append(']');
            String tags = "{\"highway\":\"motorway\",\"lanes\":\"" + (1 + r.nextInt(4)) + "\",\"name\":\"Road " + i + "\"}";
            switch (i % 50) {
                case 1: t.append('[').append(id).append(',').append(tags).append(',').append(c).append(']'); break;          // no node ids
                case 2: t.append('[').append(id).append(',').append(tags).append(",[[51.5,-0.1]]]"); break;                     // not whole numbers
                case 3: t.append('[').append(id).append(',').append(tags).append(',').append(c).append(',').append(refs).append(",\"x\"]"); break; // extra item
                case 4: t.append('[').append(id).append(',').append(tags).append(']'); break;                                   // no coordinates
                default: t.append('[').append(id).append(',').append(tags).append(',').append(c).append(',').append(refs).append(']');
            }
        }
        return t.append(']').toString();
    }

    @Test public void rowsRebuildExactlyIncludingNumberTypes() throws Exception {
        JSONArray in = new JSONArray(rows(3000, 7));
        DmTileEngine.Features f = DmTileEngine.Features.of(in);
        assertEquals(in.length(), f.length());
        for (int i = 0; i < in.length(); i++) {
            JSONArray want = in.getJSONArray(i);
            assertEquals("row " + i, deep(want), deep(f.row(i)));
            assertEquals(want.getLong(0), f.id(i));
            assertEquals(want.getJSONObject(1).toString(), f.tags(i).toString());
        }
        assertEquals(deep(in), deep(f.toJson()));
    }

    @Test public void coordinatesAndIntersectionMatchTheJsonVersion() throws Exception {
        JSONArray in = new JSONArray(rows(1000, 11));
        DmTileEngine.Features f = DmTileEngine.Features.of(in);
        double[][] boxes = {{-1, 51, 1, 52}, {-8, 50, 2, 59}, {10, 10, 11, 11}};
        for (int i = 0; i < in.length(); i++) {
            JSONArray want = in.getJSONArray(i);
            assertEquals(want.length() > 2, f.hasCoords(i));
            if (want.length() <= 2) continue;
            JSONArray c = want.getJSONArray(2);
            assertEquals(c.length(), f.vertices(i));
            for (int k = 0; k < c.length(); k++) {
                assertEquals(c.getJSONArray(k).getInt(0), f.lat(i, k));
                assertEquals(c.getJSONArray(k).getInt(1), f.lon(i, k));
            }
            for (double[] b : boxes) assertEquals(DmTileEngine.intersects(c, b), f.intersects(i, b));
        }
    }

    @Test public void malformedRowsAreKeptAsTheyWere() throws Exception {
        JSONArray in = new JSONArray("[[5,{\"a\":1}],[6,{\"a\":2},[[51.5,-0.1]]],[7,{},[[1,2]],[3],\"x\"],[8,{},[[1,2]],[9]]]");
        DmTileEngine.Features f = DmTileEngine.Features.of(in);
        for (int i = 0; i < 3; i++) assertSame("malformed row " + i + " kept raw", in.getJSONArray(i), f.row(i));
        assertNotSame("well-formed row is compacted", in.getJSONArray(3), f.row(3));
        assertEquals(deep(in.getJSONArray(3)), deep(f.row(3)));
    }

    @Test public void emptyAndMissingSections() throws Exception {
        assertEquals(0, DmTileEngine.Features.of(new JSONArray()).length());
        assertEquals(0, DmTileEngine.Features.of(null).length());
    }
}
