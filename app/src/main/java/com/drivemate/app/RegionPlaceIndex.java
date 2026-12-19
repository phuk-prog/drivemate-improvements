package com.drivemate.app;

import org.json.JSONArray;

/**
 * One search index over every place row (addresses, postcodes, streets, towns) of a map region, built once and reused.
 * Before this, every search re-read and re-parsed each cell of the region because the tile cache keeps only a few cells.
 * Rows are held as compact arrays (no JSON objects) so a large urban region stays within a phone's heap.
 */
final class RegionPlaceIndex {
    final String[] name, kind, postcode;
    final int[] lat, lon;
    final PlacePrefixIndex index;

    RegionPlaceIndex(String[] name, int[] lat, int[] lon, String[] kind, String[] postcode) {
        this.name = name; this.lat = lat; this.lon = lon; this.kind = kind; this.postcode = postcode;
        index = new PlacePrefixIndex(name, postcode);
    }

    int size() { return name.length; }

    /**
     * Best text match first (starts with the text, same words in order, any order, then with a typing mistake allowed);
     * among equals the nearest to {@code near}. At most 20 rows [name, lat e6, lon e6, kind(, postcode)].
     */
    java.util.List<JSONArray> search(String query, GeoMath.Point near) {
        int[][] ranked = index.rank(query.trim().toLowerCase(java.util.Locale.ROOT), 4000);
        final double[] dist = new double[ranked.length];
        for (int i = 0; i < ranked.length; i++)
            dist[i] = near == null ? 0 : GeoMath.distance(near, new GeoMath.Point(lat[ranked[i][1]] / 1e6, lon[ranked[i][1]] / 1e6));
        Integer[] order = new Integer[ranked.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (x, y) -> ranked[x][0] != ranked[y][0] ? Integer.compare(ranked[x][0], ranked[y][0]) : Double.compare(dist[x], dist[y]));
        java.util.ArrayList<JSONArray> rows = new java.util.ArrayList<>();
        for (int i = 0; i < order.length && rows.size() < 20; i++) rows.add(row(ranked[order[i]][1]));
        return rows;
    }

    JSONArray row(int i) {
        JSONArray a = new JSONArray().put(name[i]).put(lat[i]).put(lon[i]).put(kind[i]);
        if (postcode[i] != null) a.put(postcode[i]);
        return a;
    }
}
