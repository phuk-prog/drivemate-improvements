package com.drivemate.app;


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
