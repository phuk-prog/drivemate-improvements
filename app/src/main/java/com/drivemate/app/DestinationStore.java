package com.drivemate.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Small, local-only list of favourites and recent destinations. */
public final class DestinationStore {
    private static final String FAVORITES = "dest_favorites";
    private static final String RECENTS = "dest_recents";
    private static final String HOME = "dest_home";
    private static final String WORK = "dest_work";
    private static final String PARKED_CAR = "parked_car_local";
    private final SharedPreferences preferences;
    private final java.util.Map<String,String> rawCache=new java.util.HashMap<>();
    private final java.util.Map<String,List<Destination>> decodedCache=new java.util.HashMap<>();

    public DestinationStore(Context context) {
        preferences = context.getSharedPreferences("drivemate_places", Context.MODE_PRIVATE);
    }

    public List<Destination> favorites() { return load(FAVORITES); }
    public List<Destination> recent() { return load(RECENTS); }

    public Destination home() { return first(HOME); }
    public Destination work() { return first(WORK); }
    public void setHome(Destination place) { saveSingle(HOME, place); }
    public void setWork(Destination place) { saveSingle(WORK, place); }
    public void clearRecent() { preferences.edit().remove(RECENTS).apply(); }

    /** Explicit opt-in, only on this phone: never synced or sent to TomTom. */
    public void saveParkedCar(GeoMath.Point point, long recordedAtMs) {
        if (point == null || !Double.isFinite(point.lat) || !Double.isFinite(point.lon)
                || Math.abs(point.lat) > 90 || Math.abs(point.lon) > 180
                || recordedAtMs <= 0) return;
        JSONObject json = new JSONObject();
        try {
            json.put("lat", point.lat);
            json.put("lon", point.lon);
            json.put("time", recordedAtMs);
            preferences.edit().putString(PARKED_CAR, json.toString()).apply();
        } catch (Exception ignored) { }
    }

    public GeoMath.Point parkedCar() {
        try {
            JSONObject json = new JSONObject(preferences.getString(PARKED_CAR, ""));
            double lat = json.optDouble("lat", Double.NaN);
            double lon = json.optDouble("lon", Double.NaN);
            if (Double.isFinite(lat) && Double.isFinite(lon)
                    && Math.abs(lat) <= 90 && Math.abs(lon) <= 180)
                return new GeoMath.Point(lat, lon);
        } catch (Exception ignored) { }
        return null;
    }


    public void clearParkedCar() { preferences.edit().remove(PARKED_CAR).apply(); }

    private Destination first(String key) {
        List<Destination> result = load(key);
        return result.isEmpty() ? null : result.get(0);
    }

    private void saveSingle(String key, Destination place) {
        List<Destination> items = new ArrayList<>();
        if (place != null) items.add(place);
        store(key, items);
    }


    public boolean isFavorite(Destination target) {
        for (Destination place : favorites()) if (same(place, target)) return true;
        return false;
    }

    public void addFavorite(Destination target) { prepend(FAVORITES, target, 15); }
    public void addRecent(Destination target) { prepend(RECENTS, target, 8); }

    public void removeRecent(Destination target) {
        List<Destination> places = recent();
        places.removeIf(item -> same(item, target));
        store(RECENTS, places);
    }

    public void removeFavorite(Destination target) {
        List<Destination> places = favorites();
        places.removeIf(item -> same(item, target));
        store(FAVORITES, places);
    }

    private void prepend(String key, Destination target, int limit) {
        List<Destination> places = load(key);
        places.removeIf(item -> same(item, target));
        places.add(0, target);
        while (places.size() > limit) places.remove(places.size() - 1);
        store(key, places);
    }

    private static boolean same(Destination a, Destination b) {
        return Math.abs(a.point.lat - b.point.lat) < 0.00001
                && Math.abs(a.point.lon - b.point.lon) < 0.00001;
    }

    private synchronized List<Destination> load(String key) {
        String raw=preferences.getString(key,"[]");
        if(raw.equals(rawCache.get(key))&&decodedCache.containsKey(key))return new ArrayList<>(decodedCache.get(key));
        List<Destination> places = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(raw);
            for (int i = 0; i < data.length(); i++) {
                JSONObject place = data.getJSONObject(i);
                double lat = place.getDouble("lat");
                double lon = place.getDouble("lon");
                if (!Double.isFinite(lat) || !Double.isFinite(lon)
                        || Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
                places.add(new Destination(
                        place.optString("title"), place.optString("address"),
                        new GeoMath.Point(lat, lon),
                        place.has("entryLat") && place.has("entryLon")
                                ? new GeoMath.Point(place.optDouble("entryLat"),
                                        place.optDouble("entryLon")) : null));
            }
        } catch (Exception ignored) {
            // Malformed old data must not prevent navigation.
        }
        rawCache.put(key,raw);decodedCache.put(key,new ArrayList<>(places));
        return places;
    }

    private synchronized void store(String key, List<Destination> places) {
        JSONArray data = new JSONArray();
        for (Destination place : places) {
            try {
                JSONObject object = new JSONObject();
                object.put("title", place.title);
                object.put("address", place.address);
                object.put("lat", place.point.lat);
                object.put("lon", place.point.lon);
                if (place.mainEntrance != null) {
                    object.put("entryLat", place.mainEntrance.lat);
                    object.put("entryLon", place.mainEntrance.lon);
                }
                data.put(object);
            } catch (Exception ignored) { }
        }
        String raw=data.toString();
        preferences.edit().putString(key,raw).apply();
        // Reparse on first read so validation/normalisation stays identical to a cold load.
        rawCache.remove(key);decodedCache.remove(key);
    }
}
