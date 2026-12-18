package com.drivemate.app;

/**
 * When map areas may be downloaded: on a validated connection, never while roaming, and (by default) only on
 * unmetered Wi-Fi, because the area and route files are hundreds of megabytes. The owner can allow mobile data in
 * Settings → Offline maps.
 */
final class MapNetworkPolicy {
    private MapNetworkPolicy(){}
    /** Preference in "drivemate_settings"; true unless the owner allowed mobile data. */
    static final String WIFI_ONLY_KEY = "maps_wifi_only";
    static boolean allowed(boolean connected,boolean validated,boolean roaming){return connected&&validated&&!roaming;}
    /** The download rule as a pure function, for tests. */
    static boolean downloadAllowed(boolean connected,boolean validated,boolean roaming,boolean unmetered,boolean wifiOnly){
        return allowed(connected,validated,roaming)&&(!wifiOnly||unmetered);
    }
    private static android.net.NetworkCapabilities caps(android.content.Context app){
        android.net.ConnectivityManager cm=(android.net.ConnectivityManager)app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        if(cm==null)return null;
        android.net.Network n=cm.getActiveNetwork();return n==null?null:cm.getNetworkCapabilities(n);
    }
    /** Current connection, from the platform; false when it cannot be read. Wi-Fi or mobile data, not roaming. */
    static boolean allowedNow(android.content.Context app){
        android.net.NetworkCapabilities c=caps(app);
        if(c==null)return false;
        return allowed(c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET),
            c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            !c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING));
    }
    static boolean wifiOnly(android.content.Context app){
        return app.getApplicationContext().getSharedPreferences("drivemate_settings",android.content.Context.MODE_PRIVATE)
            .getBoolean(WIFI_ONLY_KEY,true);
    }
    static void setWifiOnly(android.content.Context app,boolean on){
        app.getApplicationContext().getSharedPreferences("drivemate_settings",android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(WIFI_ONLY_KEY,on).apply();
    }
    static boolean unmeteredNow(android.content.Context app){
        android.net.NetworkCapabilities c=caps(app);
        return c!=null&&c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }
    /** Whether a large map or route download may run now. */
    static boolean downloadAllowedNow(android.content.Context app){
        return allowedNow(app)&&(!wifiOnly(app)||unmeteredNow(app));
    }
    /** A message when the only thing stopping a download is the Wi-Fi-only setting; otherwise null. */
    static String waitingForWifi(android.content.Context app){
        return allowedNow(app)&&!downloadAllowedNow(app)
            ?"Waiting for Wi-Fi. Maps download on Wi-Fi only; you can allow mobile data in Settings → Offline maps."
            :null;
    }
}
