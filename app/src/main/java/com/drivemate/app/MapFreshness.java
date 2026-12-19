package com.drivemate.app;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Dates are reported only from explicit metadata, never inferred from a download/release name. */
final class MapFreshness {
    private MapFreshness(){}
    static String date(String timestamp){
        if(timestamp==null||timestamp.trim().isEmpty())return "Unknown";
        try{return Instant.parse(timestamp).toString();}catch(DateTimeParseException bad){return "Unknown";}
    }
    static String date(long timestamp){return timestamp>0?Instant.ofEpochMilli(timestamp).toString():"Never";}
    static String displayStatus(String active,String available,boolean installed){
        if(available==null||available.isEmpty())return "Update availability unknown";
        if(available.equals(active))return "Active display matches checked catalog";
        return installed?"New display map downloaded · active after restart":"New display map available · current map remains active";
    }
    /** Map data older than this many days is flagged. The daily update aims for 7, so 30 means updates are failing. */
    static final int STALE_AFTER_DAYS = 30;

    /** Whole days between the map's source date (ISO time) and now; -1 when the date is unknown or in the future. */
    static long ageDays(String sourceTimestamp, long nowMillis){
        if(sourceTimestamp==null||sourceTimestamp.trim().isEmpty())return -1;
        try{
            long then=Instant.parse(sourceTimestamp).toEpochMilli();
            if(then>nowMillis)return -1;
            return (nowMillis-then)/86_400_000L;
        }catch(DateTimeParseException bad){return -1;}
    }
    static boolean isStale(long ageDays){return ageDays>=STALE_AFTER_DAYS;}

    /** One plain line for the top of the map freshness page and the settings row. Null when the age is unknown. */
    static String ageLine(long ageDays){
        if(ageDays<0)return null;
        String when=ageDays==0?"today":ageDays==1?"1 day old":ageDays+" days old";
        if(ageDays==0)return "Map data is from today";
        return isStale(ageDays)?"Map data is "+when+" \u00b7 update advised":"Map data is "+when;
    }
    static boolean due(long lastSuccess,long now,long interval){return lastSuccess<=0||now<lastSuccess||now-lastSuccess>=interval;}
}
