package com.drivemate.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * CoreRunner CORE JOURNEYS.tsv OUT.json: the UK journeys through {@link DmCoreEngine}, written in the same rows as
 * UkRouteRunnerTest so that lab/uk/score.py scores both engines alike. A journeys line is
 * id, band, o lat, o lon, d lat, d lon, via lat, via lon.
 */
public final class CoreRunner {
    private static double since(long start) { return Math.round((System.nanoTime() - start) / 1e4) / 100.0; }

    private static String longs(List<Long> values) {
        StringBuilder s = new StringBuilder("[");
        for (long v : values) s.append(s.length() > 1 ? "," : "").append(v);
        return s.append(']').toString();
    }

    /** Every journey, with and without each avoid option: the hierarchy must equal a plain search of the moves. */
    private static void check(DmCoreEngine engine, String journeys) throws Exception {
        RoutePreferences[] options = {RoutePreferences.NONE, new RoutePreferences(true, false, false, false),
                new RoutePreferences(false, false, false, true), new RoutePreferences(true, true, true, true)};
        int checked = 0, bad = 0;
        for (String line : Files.readAllLines(Paths.get(journeys), StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            for (RoutePreferences option : options) {
                long[] r;
                try {
                    r = engine.check(point(f, 2), point(f, 4), option);
                } catch (IOException nothingNear) {
                    continue;
                }
                checked++;
                boolean same = r[0] < 0 ? r[1] < 0 : Math.abs(r[0] - r[1]) <= 2 && Math.abs(r[0] - r[2]) <= 2 && r[3] == 0;
                if (!same && ++bad <= 10)
                    System.out.println("MISMATCH " + f[0] + " " + option.summary() + " hierarchy " + r[0] + " plain " + r[1]
                            + " unpacked " + r[2] + " not moves " + r[3]);
            }
        }
        System.out.println("checked " + checked + " searches, mismatches " + bad);
        if (bad > 0) System.exit(1);
    }

    public static void main(String[] args) throws Exception {
        long opening = System.nanoTime();
        DmCoreEngine engine = new DmCoreEngine(args[0]);
        if ("check".equals(args[2])) {
            check(engine, args[1]);
            return;
        }
        System.out.println("core opened in " + since(opening) + " ms");
        int ok = 0, rows = 0;
        try (BufferedReader in = Files.newBufferedReader(Paths.get(args[1]), StandardCharsets.UTF_8);
             Writer out = Files.newBufferedWriter(Paths.get(args[2]), StandardCharsets.UTF_8)) {
            out.write("{\"rows\":[");
            for (String line; (line = in.readLine()) != null; ) {
                String[] f = line.split("\t");
                GeoMath.Point from = point(f, 2), to = point(f, 4), via = point(f, 6);
                StringBuilder row = new StringBuilder("{\"id\":\"").append(f[0]).append("\",\"band\":\"").append(f[1]).append('"');
                long start = System.nanoTime();
                DmCoreEngine.Route route = null;
                try {
                    route = engine.route(from, to, RoutePreferences.NONE);
                    row.append(",\"ms\":").append(since(start)).append(",\"ok\":true");
                } catch (IOException none) {
                    row.append(",\"ms\":").append(since(start)).append(",\"ok\":false,\"error\":\"").append(none.getMessage()).append('"');
                }
                if (route != null) {
                    ok++;
                    row.append(",\"settled\":").append(route.settled).append(",\"distance_m\":").append(route.metres)
                            .append(",\"duration_s\":").append(route.seconds).append(",\"geometry\":[");
                    for (int i = 0; i < route.points.size(); i++) {
                        GeoMath.Point q = route.points.get(i);
                        row.append(i > 0 ? "," : "").append('[').append(Math.round(q.lat * 1e6) / 1e6).append(',')
                                .append(Math.round(q.lon * 1e6) / 1e6).append(']');
                    }
                    row.append("],\"node_ids\":").append(longs(route.nodeIds)).append(",\"way_ids\":").append(longs(route.ways));
                    if (f[0].hashCode() % 4 == 0) extras(engine, from, to, via, row);
                }
                out.write((rows++ > 0 ? "," : "") + row.append('}'));
            }
            out.write("]}");
        }
        System.out.println("drivemate core: " + ok + "/" + rows + " routes");
    }

    private static GeoMath.Point point(String[] f, int i) {
        return new GeoMath.Point(Double.parseDouble(f[i]), Double.parseDouble(f[i + 1]));
    }

    /** The same extras as the road-pack test: alternatives, an added stop and the avoid options. */
    private static void extras(DmCoreEngine engine, GeoMath.Point from, GeoMath.Point to, GeoMath.Point via, StringBuilder row) {
        long start = System.nanoTime();
        try {
            int count = engine.routes(from, to, RoutePreferences.NONE, 3).size();
            row.append(",\"alternatives_ms\":").append(since(start)).append(",\"alternatives_count\":").append(count);
        } catch (IOException none) {
            row.append(",\"alternatives_error\":\"").append(none.getMessage()).append('"');
        }
        start = System.nanoTime();
        try {
            engine.route(from, via, RoutePreferences.NONE);
            engine.route(via, to, RoutePreferences.NONE);
            row.append(",\"stop_ms\":").append(since(start));
        } catch (IOException none) {
            row.append(",\"stop_error\":\"").append(none.getMessage()).append('"');
        }
        try {
            String ways = longs(engine.route(from, to, new RoutePreferences(true, true, false, true)).ways);
            row.append(",\"avoid_way_ids\":").append(ways);
        } catch (IOException told) {
            row.append(",\"avoid_told\":true");
        }
    }
}
