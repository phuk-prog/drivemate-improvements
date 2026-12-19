package com.drivemate.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * GuidanceRunner CORE WAYS ROUTES.json OUT.json: DriveMate's route and turn-by-turn steps for each scorecard test
 * route, built from the long-distance core the same way CoreRouter.convert does on the phone, in the shape that
 * tools/scorecard/engines.py writes for the comparison engines.
 */
public final class GuidanceRunner {
    public static void main(String[] args) throws Exception {
        DmCoreEngine engine = new DmCoreEngine(args[0]);
        CoreWays ways = new CoreWays(args[1]);
        JSONArray routes = new JSONObject(new String(Files.readAllBytes(Paths.get(args[2])), StandardCharsets.UTF_8)).getJSONArray("routes");
        JSONObject out = new JSONObject();
        for (int r = 0; r < routes.length(); r++) {
            JSONObject t = routes.getJSONObject(r);
            JSONObject row = new JSONObject();
            long start = System.nanoTime();
            try {
                DmCoreEngine.Route path = engine.route(point(t.getJSONArray("from")), point(t.getJSONArray("to")), RoutePreferences.NONE);
                row.put("ms", (System.nanoTime() - start) / 1e6);
                row.put("ok", true).put("distance_m", path.metres).put("duration_s", path.seconds);
                JSONArray geometry = new JSONArray();
                for (GeoMath.Point q : path.points) geometry.put(new JSONArray().put(Math.round(q.lat * 1e6) / 1e6).put(Math.round(q.lon * 1e6) / 1e6));
                row.put("geometry", geometry);
                row.put("steps", steps(path, ways));
            } catch (IOException none) {
                row.put("ok", false).put("error", String.valueOf(none.getMessage()));
            }
            out.put(t.getString("id"), row);
            System.out.println("drivemate " + t.getString("id") + ": ok=" + row.getBoolean("ok")
                    + (row.has("steps") ? " " + Math.round(row.getDouble("distance_m")) + " m, " + row.getJSONArray("steps").length() + " steps" : " " + row.optString("error")));
        }
        Files.write(Paths.get(args[3]), out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static GeoMath.Point point(JSONArray a) throws JSONException { return new GeoMath.Point(a.getDouble(0), a.getDouble(1)); }

    /** The junction facts and steps exactly as CoreRouter.convert builds them. */
    private static JSONArray steps(DmCoreEngine.Route path, CoreWays ways) throws Exception {
        int n = path.points.size();
        Map<Long, JSONObject> tags = new HashMap<>();
        for (long way : path.ways) if (!tags.containsKey(way)) tags.put(way, ways.way(way));
        int[] choices = new int[n];
        JunctionDetail[] details = new JunctionDetail[n];
        for (int i = 1; i < n - 1; i++) {
            choices[i] = path.choices.getOrDefault(i, 1);
            List<String> classes = new ArrayList<>();
            List<Double> bearings = new ArrayList<>();
            for (DmCoreEngine.Exit exit : path.exits.getOrDefault(i, Collections.emptyList())) {
                JSONObject t = ways.way(exit.way);
                String junction = t.optString("junction");
                classes.add("roundabout".equals(junction) || "circular".equals(junction) ? "roundabout" : t.optString("highway"));
                bearings.add(exit.bearing);
            }
            int[] main = ways.motorwayEnd(path.nodeIds.get(i));
            long in = path.ways.get(i - 1), out = path.ways.get(i);
            int lanes = main == null || main[1] < 0 || main[1] == (int) (in & 0x7fffffff) || main[1] == (int) (out & 0x7fffffff) ? 0 : main[0];
            details[i] = JunctionDetail.of(classes, bearings, GeoMath.bearingDegrees(path.points.get(i), path.points.get(i + 1)), false, lanes);
        }
        JSONArray steps = new JSONArray();
        for (RouteInstruction s : NativeManeuvers.steps(path.points, path.ways, tags, choices, details)) {
            steps.put(new JSONObject().put("at_m", Math.round(s.routeOffsetMetres)).put("type", s.maneuver)
                    .put("modifier", s.junctionType == null ? "" : s.junctionType)
                    .put("exit", s.exitNumber > 0 ? s.exitNumber : JSONObject.NULL)
                    .put("road", s.roadNumbers != null && !s.roadNumbers.isEmpty() ? s.roadNumbers : s.street == null ? "" : s.street)
                    .put("text", s.message));
        }
        return steps;
    }
}
