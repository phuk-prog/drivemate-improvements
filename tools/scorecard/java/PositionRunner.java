package com.drivemate.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * PositionRunner TRACE_DIR OUT.json: DriveMate's own fix filter (LocationPipeline) and route matcher (NavigationMatch)
 * fed every scorecard trace on plain Java, the planned route being the clean trace's true path for the same test
 * route. For each trace: how often the car is shown within 7 m of where it really was (while really on the route),
 * the median miss, how quickly it re-finds itself after a tunnel, and on wrong-turn traces how long after really
 * leaving the route the matcher stops being confident. Minutes instead of an emulator hour per drive.
 */
public final class PositionRunner {
    static final double PLACED_M = 7, ON_ROUTE_M = 15, LEFT_M = 40;

    static final class Fix { long t; double lat, lon, acc, speed, bearing, tlat, tlon; boolean fix, tunnel; }

    static List<Fix> read(Path csv) throws IOException {
        List<Fix> out = new ArrayList<>();
        List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
        List<String> head = Arrays.asList(lines.get(0).split(","));
        int t = head.indexOf("t"), la = head.indexOf("lat"), lo = head.indexOf("lon"), ac = head.indexOf("acc"),
                sp = head.indexOf("speed"), be = head.indexOf("bearing"), fx = head.indexOf("fix"),
                tla = head.indexOf("true_lat"), tlo = head.indexOf("true_lon"), tu = head.indexOf("tunnel");
        for (String line : lines.subList(1, lines.size())) {
            String[] f = line.split(",");
            Fix x = new Fix();
            x.t = Long.parseLong(f[t]); x.lat = Double.parseDouble(f[la]); x.lon = Double.parseDouble(f[lo]);
            x.acc = Double.parseDouble(f[ac]); x.speed = Double.parseDouble(f[sp]); x.bearing = Double.parseDouble(f[be]);
            x.fix = "1".equals(f[fx]); x.tlat = Double.parseDouble(f[tla]); x.tlon = Double.parseDouble(f[tlo]);
            x.tunnel = tu >= 0 && "1".equals(f[tu]);
            out.add(x);
        }
        return out;
    }

    static List<GeoMath.Point> route(List<Fix> clean) {
        List<GeoMath.Point> out = new ArrayList<>();
        for (Fix f : clean) {
            GeoMath.Point p = new GeoMath.Point(f.tlat, f.tlon);
            if (out.isEmpty() || GeoMath.distance(out.get(out.size() - 1), p) >= 3) out.add(p);
        }
        return out;
    }

    /** Along-route tunnel ranges, from the trace's own tunnel seconds projected onto the route. */
    static List<double[]> tunnelSpans(List<GeoMath.Point> path, List<Fix> fixes) {
        List<double[]> spans = new ArrayList<>();
        RouteProjectionIndex index = new RouteProjectionIndex(path);
        double start = -1, last = -1;
        for (Fix f : fixes) {
            if (f.tunnel) {
                double along = index.project(new GeoMath.Point(f.tlat, f.tlon)).alongMetres;
                if (start < 0) start = along;
                last = along;
            } else if (start >= 0) { spans.add(new double[]{start, last}); start = -1; }
        }
        if (start >= 0) spans.add(new double[]{start, last});
        return spans;
    }

    static double offLine(List<GeoMath.Point> path, GeoMath.Point p) {
        double best = Double.POSITIVE_INFINITY;
        for (GeoMath.Point q : path) best = Math.min(best, GeoMath.distance(q, p));
        return best;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args[0]);
        Map<String, List<GeoMath.Point>> routes = new HashMap<>();
        List<Path> traces = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*.csv")) { for (Path p : s) traces.add(p); }
        Collections.sort(traces);
        StringBuilder json = new StringBuilder("{");
        for (Path p : traces) {
            String name = p.getFileName().toString().replace(".csv", "");
            String id = name.substring(0, name.lastIndexOf('-'));
            List<GeoMath.Point> path = routes.computeIfAbsent(id, k -> {
                try { return route(read(dir.resolve(k + "-clean.csv"))); } catch (IOException e) { throw new UncheckedIOException(e); }
            });
            List<Fix> fixes = read(p);
            LocationPipeline pipeline = new LocationPipeline();
            NavigationMatch matcher = new NavigationMatch(path);
            RouteDeadReckoner bridge = new RouteDeadReckoner();
            bridge.setRoute(path);
            bridge.setTunnelSpans(tunnelSpans(path, fixes));
            List<Double> estimateMisses = new ArrayList<>();
            int gapSeconds = 0, estimated = 0;
            int counted = 0, placed = 0, confident = 0, offered = 0, rejected = 0;
            List<Double> misses = new ArrayList<>();
            long leftAt = -1, noticedAt = -1, tunnelEnd = -1, refoundAt = -1;
            double worstAfterTunnel = 0;
            boolean wasInTunnel = false;
            for (Fix f : fixes) {
                GeoMath.Point truth = new GeoMath.Point(f.tlat, f.tlon);
                boolean really = offLine(path, truth) <= ON_ROUTE_M;
                if (leftAt < 0 && offLine(path, truth) > LEFT_M) leftAt = f.t;
                if (f.tunnel) wasInTunnel = true;
                if (!f.fix) {
                    // No fix: what the app draws is the route dead reckoner's estimate, if it gives one.
                    gapSeconds++;
                    RouteDeadReckoner.Estimate e = bridge.estimate(1_000_000L + f.t * 1000);
                    if (e != null && really) { estimated++; estimateMisses.add(GeoMath.distance(e.point, truth)); }
                    continue;
                }
                if (wasInTunnel && tunnelEnd < 0) tunnelEnd = f.t;
                long ms = 1_000_000L + f.t * 1000;
                offered++;
                FixQualityPolicy.Sample sample = new FixQualityPolicy.Sample(f.lat, f.lon, ms, (float) f.acc, true);
                if (!pipeline.offer(sample, false).accepted) { rejected++; continue; }
                bridge.onFix(new GeoMath.Point(f.lat, f.lon), (float) f.acc, ms, (float) f.speed, -1);
                NavigationMatch.State st = matcher.match(new GeoMath.Point(f.lat, f.lon), (float) f.acc, (float) f.speed, f.bearing, ms);
                if (st.confident) confident++;
                if (really && Double.isFinite(st.progress.alongMetres)) {
                    double miss = GeoMath.distance(GeoMath.pointAtDistance(path, st.progress.alongMetres), truth);
                    counted++; misses.add(miss);
                    if (miss <= PLACED_M) placed++;
                    if (tunnelEnd >= 0 && refoundAt < 0 && miss <= PLACED_M && st.confident) refoundAt = f.t;
                    if (tunnelEnd >= 0 && refoundAt < 0) worstAfterTunnel = Math.max(worstAfterTunnel, miss);
                }
                if (leftAt >= 0 && noticedAt < 0 && f.t >= leftAt && (!st.confident || st.progress.offRouteMetres > 30)) noticedAt = f.t;
            }
            Collections.sort(misses);
            json.append(json.length() > 1 ? "," : "").append('"').append(name).append("\":{")
                    .append("\"fixes\":").append(offered).append(",\"rejected\":").append(rejected)
                    .append(",\"confident_pct\":").append(round(100.0 * confident / Math.max(1, offered - rejected)))
                    .append(",\"placed_pct\":").append(round(100.0 * placed / Math.max(1, counted)))
                    .append(",\"median_m\":").append(misses.isEmpty() ? "null" : round(misses.get(misses.size() / 2)))
                    .append(",\"p95_m\":").append(misses.isEmpty() ? "null" : round(misses.get((int) (misses.size() * 0.95))));
            if (tunnelEnd >= 0) json.append(",\"tunnel_refind_s\":").append(refoundAt < 0 ? "null" : String.valueOf(refoundAt - tunnelEnd))
                    .append(",\"tunnel_worst_m\":").append(round(worstAfterTunnel));
            if (gapSeconds > 0) {
                Collections.sort(estimateMisses);
                json.append(",\"gap_s\":").append(gapSeconds).append(",\"gap_estimated_s\":").append(estimated)
                        .append(",\"gap_median_m\":").append(estimateMisses.isEmpty() ? "null" : round(estimateMisses.get(estimateMisses.size() / 2)))
                        .append(",\"gap_worst_m\":").append(estimateMisses.isEmpty() ? "null" : round(estimateMisses.get(estimateMisses.size() - 1)));
                System.out.println(name + ": no GPS for " + gapSeconds + " s, estimate shown for " + estimated + " s, median miss "
                        + (estimateMisses.isEmpty() ? "-" : round(estimateMisses.get(estimateMisses.size() / 2))) + " m, worst "
                        + (estimateMisses.isEmpty() ? "-" : round(estimateMisses.get(estimateMisses.size() - 1))) + " m");
            }
            if (leftAt >= 0) json.append(",\"off_route_noticed_s\":").append(noticedAt < 0 ? "null" : String.valueOf(noticedAt - leftAt));
            json.append('}');
            System.out.println(name + ": placed " + round(100.0 * placed / Math.max(1, counted)) + "%, median "
                    + (misses.isEmpty() ? "-" : round(misses.get(misses.size() / 2))) + " m"
                    + (tunnelEnd >= 0 ? ", tunnel re-found after " + (refoundAt < 0 ? "never" : (refoundAt - tunnelEnd) + " s") : "")
                    + (leftAt >= 0 ? ", off route noticed after " + (noticedAt < 0 ? "never" : (noticedAt - leftAt) + " s") : ""));
        }
        Files.write(Paths.get(args[1]), json.append('}').toString().getBytes(StandardCharsets.UTF_8));
    }

    static String round(double v) { return String.valueOf(Math.round(v * 10) / 10.0); }
}
