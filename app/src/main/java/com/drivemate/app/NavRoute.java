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

/** A planned route with its guidance, timing and road intelligence, from any routing engine. */
public final class NavRoute {
    public final List<GeoMath.Point> points;
    final RouteProjectionIndex projectionIndex;
    /** Prepared once with the route, normally on the routing worker. */
    final RouteRenderGeometry renderGeometry;
    final RouteMotionIndex motionIndex;
    final NavigationMatch initialMatcher;
    private volatile RouteDeadReckoner.BridgeData bridgeData;
    RouteDeadReckoner.BridgeData prepareBridge(){
        RouteDeadReckoner.BridgeData data=bridgeData;
        if(data==null||data.scene!=nativeScene){data=new RouteDeadReckoner.BridgeData(this);bridgeData=data;}
        return data;
    }
    public final List<RouteInstruction> instructions;
    final double[] instructionOffsets;
    public final double lengthMetres;
    public final int timeSeconds;
    final RouteTiming timing;
    public final int trafficDelaySeconds;
    public final long fetchedAtMs;
    volatile long trafficFetchedAtMs;
    public final String provider;
    /** Planned while driving because the car left the previous route: guidance carries on with no join stage. */
    volatile boolean fromReroute;
    // Optional proof from the exact hosted routing graph; never changes guidance.
    String geometrySourceSha = "";
    List<Long> geometryWays = java.util.Collections.emptyList();
    NativeMapScene nativeScene;
    /** A long-distance core route has no road picture; it carries its road names and warnings here instead. */
    java.util.Map<Long,String> wayNames;
    NativeRouteIntelligence.Result roadside;
    /** Set when the nearest road that can be legally reached is some way from the place asked for. */
    String shortNotice = "";
    /** Online timing and traffic on local roads (OnlineRouteOnLocalRoads): shown as a live-traffic route. */
    volatile boolean liveTraffic;
    boolean live(){return liveTraffic||"TomTom".equals(provider);}
    boolean trafficFresh(long now){return TrafficTimingPolicy.fresh(live(),trafficFetchedAtMs,now);}
    String timingLabel(long now){return TrafficTimingPolicy.label(live(),trafficFetchedAtMs,now);}
    long remainingSeconds(double along){return timing.remainingSeconds(along);}
    public final List<RouteIntelligence.LaneSection> laneSections;
    public final List<RouteIntelligence.SpeedSection> speedSections;
    public final List<RouteIntelligence.TrafficSection> trafficSections;
    NavRoute(List<GeoMath.Point> points, List<RouteInstruction> instructions,
          double lengthMetres, int timeSeconds, int trafficDelaySeconds,
          List<RouteIntelligence.LaneSection> laneSections,
          List<RouteIntelligence.SpeedSection> speedSections,
          List<RouteIntelligence.TrafficSection> trafficSections) {
        this(points,instructions,lengthMetres,timeSeconds,trafficDelaySeconds,laneSections,speedSections,trafficSections,"TomTom");
    }
    NavRoute(List<GeoMath.Point> points, List<RouteInstruction> instructions, double lengthMetres, int timeSeconds, int trafficDelaySeconds, List<RouteIntelligence.LaneSection> laneSections, List<RouteIntelligence.SpeedSection> speedSections, List<RouteIntelligence.TrafficSection> trafficSections, String provider) {
        this(points,instructions,lengthMetres,timeSeconds,trafficDelaySeconds,laneSections,speedSections,trafficSections,provider,null);
    }
    NavRoute(List<GeoMath.Point> points,List<RouteInstruction> instructions,double lengthMetres,int timeSeconds,int trafficDelaySeconds,
          List<RouteIntelligence.LaneSection> laneSections,List<RouteIntelligence.SpeedSection> speedSections,
          List<RouteIntelligence.TrafficSection> trafficSections,String provider,RouteTiming timing){
        this.provider = provider;
        timeSeconds = VehicleSpeedCap.adjust(timeSeconds, lengthMetres);
        this.points = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(points));
        this.projectionIndex = new RouteProjectionIndex(this.points);
        this.renderGeometry = new RouteRenderGeometry(this.points);
        this.motionIndex = this.points.isEmpty()?null:new RouteMotionIndex(this.points);
        this.initialMatcher = this.points.size()<2?null:new NavigationMatch(this.points);
        this.instructions = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(instructions));
        this.instructionOffsets=new double[this.instructions.size()];
        for(int i=0;i<instructionOffsets.length;i++)instructionOffsets[i]=this.instructions.get(i).routeOffsetMetres;
        this.lengthMetres = lengthMetres;
        this.timeSeconds = timeSeconds;
        this.timing=timing==null?RouteTiming.proportional(lengthMetres,timeSeconds):timing;
        if(timing!=null&&(!Double.isFinite(lengthMetres)||Math.abs(timing.length()-lengthMetres)>0.01))
            throw new IllegalArgumentException("Timing and route geometry disagree");
        if(timing!=null&&timing.remainingSeconds(0)!=Math.max(0,timeSeconds))
            throw new IllegalArgumentException("Timing and route duration disagree");
        this.trafficDelaySeconds = trafficDelaySeconds;
        this.fetchedAtMs = System.currentTimeMillis();
        this.trafficFetchedAtMs=this.fetchedAtMs;
        this.laneSections = laneSections;
        this.speedSections = speedSections;
        this.trafficSections = trafficSections;
    }
}
