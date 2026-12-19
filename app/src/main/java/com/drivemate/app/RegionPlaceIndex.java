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

    JSONArray row(int i) {
        JSONArray a = new JSONArray().put(name[i]).put(lat[i]).put(lon[i]).put(kind[i]);
        if (postcode[i] != null) a.put(postcode[i]);
        return a;
    }
}
