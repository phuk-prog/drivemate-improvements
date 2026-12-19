package com.drivemate.app;

import java.util.List;

/**
 * An optional outside service that can add to DriveMate's own search, routing and traffic. DriveMate works fully
 * without one: it is used only after the app's own data has no answer, only with the owner's consent and key, and
 * every failure is treated as "no answer". TomTom is the first implementation; others can be added beside it.
 */
interface OnlineServices {
    /** Short name shown in settings and the status line. */
    String name();
    List<Destination> search(String key, String query, GeoMath.Point near, boolean typeahead, int limit) throws Exception;
    NavRoute route(String key, GeoMath.Point start, GeoMath.Point end) throws Exception;
    List<Destination> parkingNearby(String key, GeoMath.Point near) throws Exception;
    List<LiveTrafficIncidents.Event> liveIncidents(String key, GeoMath.Point centre) throws Exception;

    /** TomTom's online APIs, through {@link TomTomApi}. */
    final class TomTom implements OnlineServices {
        @Override public String name() { return "TomTom"; }
        @Override public List<Destination> search(String key, String query, GeoMath.Point near, boolean typeahead, int limit) throws Exception {
            return typeahead || limit > 0 ? TomTomApi.search(key, query, near, typeahead, limit) : TomTomApi.search(key, query, near);
        }
        @Override public NavRoute route(String key, GeoMath.Point start, GeoMath.Point end) throws Exception { return TomTomApi.route(key, start, end); }
        @Override public List<Destination> parkingNearby(String key, GeoMath.Point near) throws Exception { return TomTomApi.parkingNearby(key, near); }
        @Override public List<LiveTrafficIncidents.Event> liveIncidents(String key, GeoMath.Point centre) throws Exception { return TomTomApi.liveIncidents(key, centre); }
    }
}
