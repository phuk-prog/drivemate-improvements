package com.drivemate.app;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Routes over the long-distance core and turns the result into the app's route, with the same spoken guidance, lanes,
 * speed limits and arrival time rules as a road-pack route. Used only when both core files are on the phone; the app
 * downloads them from Settings ({@link CoreDownload}). Not carried over from road packs: average-speed zones and
 * the drawn road picture of the route.
 */
final class CoreRouter {
    static final String FOLDER = "routing-core", CORE = "uk.dmcore", WAYS = CORE + ".ways";

    private static CoreRouter open;
    private final String key;
    private final DmCoreEngine engine;
    private final CoreWays ways;

    CoreRouter(File core, File facts) throws IOException {
        key = key(core, facts);
        engine = new DmCoreEngine(core.getPath());
        ways = new CoreWays(facts.getPath());
    }

    private static String key(File core, File facts) {
        return core.getPath() + "|" + core.length() + "|" + core.lastModified() + "|" + facts.length() + "|" + facts.lastModified();
    }

    /** The core on this phone, or null when there is none or it cannot be read (road packs are used then). */
    static synchronized CoreRouter installed(Context context) {
        for (File folder : new File[]{context.getFilesDir(), context.getExternalFilesDir(null)}) {
            if (folder == null) continue;
            File core = new File(new File(folder, FOLDER), CORE), facts = new File(new File(folder, FOLDER), WAYS);
            if (!core.isFile() || !facts.isFile()) continue;
            try {
                if (open == null || !open.key.equals(key(core, facts))) open = new CoreRouter(core, facts);
                return open;
            } catch (IOException damaged) {
                android.util.Log.w("DriveMateRoute", "Routing core not usable", damaged);
            }
        }
        return null;
    }

    /**
     * @param differentFrom ways of the route already shown, to get another one, or null for the best route
     * @param heading the way the car is pointing, in degrees, or NaN
     */
    TomTomApi.Route route(GeoMath.Point from, GeoMath.Point to, RoutePreferences preferences, Set<Long> differentFrom,
                          double heading) throws IOException {
        List<DmCoreEngine.Route> found = engine.routes(from, to, preferences, differentFrom == null ? 1 : 3, heading);
        for (DmCoreEngine.Route path : found)
            if (differentFrom == null || !differentFrom.containsAll(path.ways)) {
                NativeRegionalRouter.STATS.recordSuccess(path.settled, 0);
                return convert(path, from, to);
            }
        throw new IOException("No distinct alternative route");
    }

    private TomTomApi.Route convert(DmCoreEngine.Route path, GeoMath.Point from, GeoMath.Point to) throws IOException {
        int n = path.points.size();
        if (n < 2) throw new IOException("Route endpoints too far from verified road nodes");
        NativeRegionalRouter.STATS.recordSnap(GeoMath.distance(from, path.points.get(0)), GeoMath.distance(to, path.points.get(n - 1)));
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
            // The lane count of a motorway carriageway ending here is not known to the core.
            details[i] = JunctionDetail.of(classes, bearings,
                    GeoMath.bearingDegrees(path.points.get(i), path.points.get(i + 1)), false, 0);
        }
        List<TomTomApi.Instruction> instructions = NativeManeuvers.steps(path.points, path.ways, tags, choices, details);
        // Which way along the road's drawing the car travels is only certain on one-way roads.
        Boolean[] forward = new Boolean[path.ways.size()];
        for (int i = 0; i < forward.length; i++) {
            JSONObject t = tags.get(path.ways.get(i));
            String oneway = t.optString("oneway"), junction = t.optString("junction"), highway = t.optString("highway");
            forward[i] = "-1".equals(oneway) ? Boolean.FALSE
                    : "yes".equals(oneway) || "roundabout".equals(junction) || "motorway".equals(highway) ? Boolean.TRUE : null;
        }
        double[] offsets = new double[n];
        int[] kinds = new int[n];
        for (int i = 1; i < n; i++) offsets[i] = offsets[i - 1] + GeoMath.distance(path.points.get(i - 1), path.points.get(i));
        for (int i = 1; i < n - 1; i++) kinds[i] = RouteDelays.kind(ways.node(path.nodeIds.get(i)));
        long[] wayOfStep = new long[n - 1];
        for (int i = 0; i < n - 1; i++) wayOfStep[i] = path.ways.get(i);
        double[] elapsed = RouteDelays.along(path.points, wayOfStep, offsets, kinds);
        for (int i = 0; i < n; i++) elapsed[i] += path.elapsedSeconds.get(i);
        TomTomApi.Route route = new TomTomApi.Route(path.points, instructions, GeoMath.length(path.points),
                Math.max(1, (int) Math.ceil(elapsed[n - 1])), 0,
                NativeManeuvers.lanes(path.points, path.ways, tags, instructions, forward),
                NativeManeuvers.limits(path.points, path.ways, tags), Collections.emptyList(),
                NativeRegionalRouter.PROVIDER, new RouteTiming(offsets, elapsed));
        route.geometrySourceSha = ways.sourceSha;
        route.geometryWays = path.ways;
        Map<Long, String> names = new HashMap<>();
        for (Map.Entry<Long, JSONObject> way : tags.entrySet())
            names.put(way.getKey(), way.getValue().optString("name", way.getValue().optString("ref")));
        route.wayNames = names;
        route.shortNotice = RouteMessages.stopsShort(path.startShortMetres, path.endShortMetres);
        route.roadside = roadside(path);
        return route;
    }

    /** Cameras, crossings and traffic calming on the route itself. Warnings are extra: a fault here keeps the route. */
    private NativeRouteIntelligence.Result roadside(DmCoreEngine.Route path) {
        try {
            JSONArray rows = new JSONArray();
            for (int i = 0; i < path.points.size(); i++) {
                JSONObject node = ways.node(path.nodeIds.get(i));
                if (node == null) continue;
                GeoMath.Point p = path.points.get(i);
                rows.put(new JSONArray().put(path.nodeIds.get(i).longValue()).put(Math.round(p.lat * 1e6))
                        .put(Math.round(p.lon * 1e6)).put(node));
            }
            return NativeRouteIntelligence.match(path.points, path.nodeIds, path.ways, rows, new JSONArray());
        } catch (Exception unreadable) {
            return null;
        }
    }
}
