package com.drivemate.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** A place to drive to: a search result, saved place or picked point. Independent of any online provider. */
public final class Destination {
    public final String title;
    public final String address;
    public final GeoMath.Point point;
    /** Main POI entrance only when explicitly returned by TomTom Search. */
    public final GeoMath.Point mainEntrance;
    public Destination(String title, String address, GeoMath.Point point) {
        this(title, address, point, null);
    }
    public Destination(String title, String address, GeoMath.Point point,
                       GeoMath.Point mainEntrance) {
        this.title = title;
        this.address = address;
        this.point = point;
        this.mainEntrance = ArrivalPolicy.trustedEntrance(mainEntrance, point)
                ? mainEntrance : null;
    }
    public String toString() {
        return address.isEmpty() || address.equals(title) ? title : title + " — " + address;
    }
}
