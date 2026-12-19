package com.drivemate.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import org.junit.Test;

/** A roundabout with no trusted exit number (these synthetic ones give none) must still say which way the route leaves. */
public class RoundaboutFallbackTest {
    private static final double R = 0.0004; // about 45 m

    /** Approach from the south, go clockwise round a circle, leave at {@code leaveDeg} (0 = north, 90 = east, 270 = west). */
    private static RouteInstruction roundabout(double leaveDeg) throws Exception {
        List<GeoMath.Point> p = new ArrayList<>();
        double lat0 = 53.4, lon0 = -2.2, k = 1 / Math.cos(Math.toRadians(lat0));
        // Approach from the south, ending on the circle's south point.
        for (int i = 0; i <= 5; i++) p.add(new GeoMath.Point(lat0 - 0.003 + i * (0.003 - R) / 5, lon0));
        int entry = p.size() - 1;
        // Clockwise from the south (180 deg) through west, north, east ... to leaveDeg.
        double end = leaveDeg <= 180 ? leaveDeg + 360 : leaveDeg;
        for (double a = 195; a <= end - 15 + 1e-9; a += 15)
            p.add(new GeoMath.Point(lat0 + R * Math.cos(Math.toRadians(a)), lon0 + R * k * Math.sin(Math.toRadians(a))));
        double la = lat0 + R * Math.cos(Math.toRadians(leaveDeg)), lo = lon0 + R * k * Math.sin(Math.toRadians(leaveDeg));
        p.add(new GeoMath.Point(la, lo));
        int leave = p.size() - 1;
        for (int i = 1; i <= 6; i++)
            p.add(new GeoMath.Point(la + 0.0005 * i * Math.cos(Math.toRadians(leaveDeg)), lo + 0.0005 * k * i * Math.sin(Math.toRadians(leaveDeg))));
        // One way per segment between points.
        List<Long> ways = new ArrayList<>();
        for (int seg = 0; seg < p.size() - 1; seg++) ways.add(seg < entry ? 1L : seg < leave ? 2L : 3L);
        Map<Long, JSONObject> tags = new HashMap<>();
        tags.put(1L, new JSONObject().put("highway", "primary").put("name", "Approach Road"));
        tags.put(2L, new JSONObject().put("highway", "primary").put("junction", "roundabout"));
        tags.put(3L, new JSONObject().put("highway", "primary").put("name", "Exit Road"));
        int[] choices = new int[p.size()];
        java.util.Arrays.fill(choices, 1);
        for (RouteInstruction s : NativeManeuvers.steps(p, ways, tags, choices, null))
            if (s.maneuver.startsWith("ROUNDABOUT") && !"ROUNDABOUT_EXIT".equals(s.maneuver)) return s;
        throw new AssertionError("no roundabout step");
    }

    private static void check(double leaveDeg, String code, String text) throws Exception {
        RouteInstruction s = roundabout(leaveDeg);
        String shown = IntelligentGuidance.action(s, "↻", s.exitNumber);
        assertFalse("generic text for " + leaveDeg + ": " + shown, shown.contains("highlighted route"));
        assertEquals("exit number", 0, s.exitNumber);
        if (s.exitNumber <= 0) { assertEquals(code, s.maneuver); assertEquals(text, shown); }
        assertEquals("Exit Road", s.street);
    }

    @Test public void leftExit() throws Exception { check(270, "ROUNDABOUT_LEFT", "Take exit on the left"); }
    @Test public void straightOn() throws Exception { check(0, "ROUNDABOUT_CROSS", "Continue across roundabout"); }
    @Test public void rightExit() throws Exception { check(90, "ROUNDABOUT_RIGHT", "Take exit on the right"); }
}
