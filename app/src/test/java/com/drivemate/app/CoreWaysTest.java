package com.drivemate.app;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.junit.Test;

/** CoreWays reads both road-facts formats (fixtures from tools/routing_core/fixtures/make_test_ways.py). */
public class CoreWaysTest {
    private static String resource(String name) {
        return new File(CoreWaysTest.class.getClassLoader().getResource(name).getFile()).getPath();
    }

    @Test public void format1StillReadsAndHasNoNewData() throws Exception {
        CoreWays w = new CoreWays(resource("ways01.bin"));
        assertEquals("ab".repeat(32), w.sourceSha);
        assertEquals("M1", w.way(101).getString("ref"));
        assertEquals("speed_camera", w.node(5).getString("highway"));
        assertNull(w.node(99));
        assertEquals(0, w.enforcement(Arrays.asList(5L, 6L, 7L)).length());
        assertNull(w.motorwayEnd(11));
        assertFalse(w.hasPlaces());
    }

    @Test public void format2ReadsTheSameTagsAndTheNewSections() throws Exception {
        CoreWays w = new CoreWays(resource("ways02.bin"));
        assertEquals("ab".repeat(32), w.sourceSha);
        assertEquals("M1", w.way(101).getString("ref"));
        assertEquals("High Street", w.way(103).getString("name"));
        assertEquals("traffic_signals", w.node(6).getString("highway"));
        try { w.way(999); fail("unknown way must be an error"); } catch (IOException expected) { }

        JSONArray zones = w.enforcement(Arrays.asList(1L, 5L, 2L));
        assertEquals(1, zones.length());
        assertEquals(900L, zones.getJSONArray(0).getLong(0));
        assertEquals("average_speed", zones.getJSONArray(0).getJSONObject(1).getString("enforcement"));
        assertEquals(5, zones.getJSONArray(0).getJSONArray(2).length());
        assertEquals("one relation even when several of its nodes are on the route", 1, w.enforcement(Arrays.asList(5L, 7L)).length());
        assertEquals(0, w.enforcement(Arrays.asList(1L, 2L, 3L)).length());

        assertArrayEquals(new int[]{2, 101}, w.motorwayEnd(11));
        assertArrayEquals("two carriageways end here", new int[]{0, -1}, w.motorwayEnd(12));
        assertNull(w.motorwayEnd(13));

        assertTrue(w.hasPlaces());
        RegionPlaceIndex near = w.placesNear(new GeoMath.Point(51.30, -2.70), 30_000);
        assertEquals("the place 400 km away is not loaded", 2, near.size());
        List<JSONArray> hits = near.search("fixt", new GeoMath.Point(51.30, -2.70));
        assertEquals("Fixtureton", hits.get(0).getString(0));
        assertEquals("village", hits.get(0).getString(3));
        assertEquals(51_312_000, hits.get(0).getInt(1));
    }

    @Test public void truncatedFileIsRejected() throws Exception {
        byte[] whole = Files.readAllBytes(new File(resource("ways02.bin")).toPath());
        File cut = File.createTempFile("ways", ".bin");
        cut.deleteOnExit();
        Files.write(cut.toPath(), Arrays.copyOf(whole, whole.length - 3));
        try { new CoreWays(cut.getPath()); fail("a cut file must not open"); } catch (IOException expected) { }
    }
}
