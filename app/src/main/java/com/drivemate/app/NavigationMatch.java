package com.drivemate.app;

import java.util.List;

/** Route-only map matching; never claims physical lane occupancy. */
public final class NavigationMatch {
    private final List<GeoMath.Point> path;
    private final double[] offsets;
    private double confirmed = -1;
    private long confirmedAt = -1, lastSample = -1;
    private int pendingInstruction = -1, confirmations;
    private long uncertainSince=-1,recoveryAt=-1;
    /** Fixes this far apart mean the signal was lost (tunnel, car park): the car may be far ahead. */
    static final long SIGNAL_GAP_MS=3000;
    /** How far the car can have driven since the last confirmed position, from its own speeds. */
    private double travelled;
    private double lastSpeed;
    private boolean afterGap;
    private long gapEndedAt;
    private GeoMath.Point anchor;
    private double recoveryAlong;
    private int recoveryCount;
    public enum Reason { MATCHED, DUPLICATE, POOR_ACCURACY, AMBIGUOUS, OUTSIDE_WINDOW, RECOVERING }
    public static final class State {
        public final GeoMath.Progress progress;
        public final boolean confident,reacquired;
        /** Just after a signal gap and not yet placed again: the reported progress is from before the gap. */
        boolean relocating;
        public final Reason reason;
        State(GeoMath.Progress progress, boolean confident,Reason reason,boolean reacquired) {
            this.progress = progress; this.confident = confident;this.reason=reason;this.reacquired=reacquired;
        }
    }
    public NavigationMatch(List<GeoMath.Point> path) {
        if (path == null || path.size() < 2) throw new IllegalArgumentException("route required");
        this.path = path;
        offsets = new double[path.size()];
        for (int i=1;i<path.size();i++)
            offsets[i] = offsets[i-1] + GeoMath.distance(path.get(i-1),path.get(i));
    }
    /** Fork mutable confirmation state while sharing immutable route geometry. The fork is worker-owned. */
    NavigationMatch fork(){
        NavigationMatch copy=new NavigationMatch(path,offsets);
        copy.confirmed=confirmed;copy.confirmedAt=confirmedAt;copy.lastSample=lastSample;
        copy.pendingInstruction=pendingInstruction;copy.confirmations=confirmations;
        copy.uncertainSince=uncertainSince;copy.recoveryAt=recoveryAt;
        copy.recoveryAlong=recoveryAlong;copy.recoveryCount=recoveryCount;
        copy.travelled=travelled;copy.lastSpeed=lastSpeed;copy.afterGap=afterGap;copy.gapEndedAt=gapEndedAt;copy.anchor=anchor;
        return copy;
    }
    private NavigationMatch(List<GeoMath.Point> path,double[] offsets){this.path=path;this.offsets=offsets;}
    public State match(GeoMath.Point gps, float accuracy, float speed, double heading, long time) {
        return match(gps,accuracy,speed,heading,time,null);
    }
    State match(GeoMath.Point gps,float accuracy,float speed,double heading,long time,GeoMath.Progress prepared){
        double total = offsets[offsets.length-1];
        double previous = Math.max(0, confirmed);
        if(time<=lastSample)return new State(new GeoMath.Progress(previous,Double.NaN,total),false,Reason.DUPLICATE,false);
        double now=Float.isFinite(speed)?Math.max(0,Math.min(45,speed)):0;
        if(lastSample>=0){
            double step=Math.min(600,(time-lastSample)/1000.0);
            travelled+=Math.max(now,lastSpeed)*step;
            if(time-lastSample>SIGNAL_GAP_MS){afterGap=true;gapEndedAt=time;}
        }
        // Standing for this fix and the one before: one slow reading while pulling away or stopping is not enough.
        boolean standing=speed>=0&&speed<VehicleFilter.STATIONARY_MPS&&lastSample>=0&&lastSpeed<VehicleFilter.STATIONARY_MPS;
        lastSpeed=now;lastSample=time;
        boolean accurate=Float.isFinite(accuracy)&&accuracy>=0&&accuracy<=35;
        boolean recovering=uncertainSince>=0&&time-uncertainSince>=8000&&accurate;
        // Android's accuracy is the radius that holds the true position about two times in three, so about twice
        // that holds it nearly always. A car placed on the route a moment ago is kept there on that wider test,
        // but never wider than 22 m because of it: a road 20 to 25 m away must stay distinguishable.
        boolean holding=confirmedAt>=0&&time-confirmedAt<=3000;
        double threshold=Math.min(30,Math.max(12,accuracy*1.3));
        if(holding)threshold=Math.max(threshold,Math.min(22,accuracy*2.3));
        double dt = confirmedAt < 0 ? 1 : Math.max(0, Math.min(12,(time-confirmedAt)/1000.0));
        double velocity = Float.isFinite(speed) ? Math.max(0,Math.min(45,speed)) : 0;
        // Where the car can be after being lost: as far as its speeds say it could have driven (or as far as it
        // now is from where it was last placed), so a route that passes the same place twice cannot pull the
        // position hundreds of metres ahead.
        double crow = anchor==null ? 0 : GeoMath.distance(anchor,gps);
        // Never placed yet: the drive may be joining part-way along, so the search grows with time, and the
        // nearer of two places that both fit is taken.
        double reach = previous+(confirmed<0
                ? Math.min(2000,Math.max(150,(time-Math.max(0,uncertainSince))/1000.0*45+50))
                : Math.min(afterGap?30000:2000,Math.max(150,Math.max(travelled,crow)*1.5+100)));
        double bestAlong, bestOff;
        boolean ambiguous, good;
        while(true){
            double low = Math.max(0,previous-25);
            double high = Math.min(total,recovering ? reach : previous+(confirmed<0 ? 150 : Math.max(30,velocity*dt*1.6+25)));
            double best = Double.POSITIVE_INFINITY, alternate = Double.POSITIVE_INFINITY, alternateAlong = previous;
            bestAlong=previous; bestOff=Double.POSITIVE_INFINITY;
            for(int i=Math.max(1,ArchitecturePolicy.lowerBound(offsets,low));i<path.size()&&offsets[i-1]<=high;i++) {
                if(offsets[i]<low) continue;
                double len=offsets[i]-offsets[i-1]; if(len<0.1) continue;
                GeoMath.Point a=path.get(i-1), b=path.get(i);
                double latScale=111195, lonScale=latScale*Math.cos(Math.toRadians((a.lat+b.lat)/2));
                double x=(b.lon-a.lon)*lonScale,y=(b.lat-a.lat)*latScale;
                double gx=(gps.lon-a.lon)*lonScale,gy=(gps.lat-a.lat)*latScale;
                double fraction=(gx*x+gy*y)/(x*x+y*y);
                // Clip to the physically plausible progress window, not just the segment.
                fraction=Math.max(Math.max(0,(low-offsets[i-1])/len),
                        Math.min(Math.min(1,(high-offsets[i-1])/len),fraction));
                double along=offsets[i-1]+fraction*len;
                double off=Math.hypot(gx-fraction*x,gy-fraction*y);
                double angle=Double.isFinite(heading)&&velocity>=3
                        ? Math.abs((GeoMath.bearingDegrees(a,b)-heading+540)%360-180) : 0;
                double score=off+angle*0.20+(!recovering?Math.abs(along-(previous+velocity*dt))*0.08:confirmed<0?along*0.02:0);
                if(angle>100 && velocity>=3) continue;
                if(score<best) {
                    alternate=best; alternateAlong=bestAlong;
                    best=score; bestAlong=along; bestOff=off;
                } else if(score<alternate) {alternate=score;alternateAlong=along;}
            }
            ambiguous=Math.abs(alternateAlong-bestAlong)>35 && alternate-best<8;
            good=accurate && bestOff<=threshold && !ambiguous;
            // Straight after a signal gap the usual window can end short of the car. Look as far as it could
            // have driven now, rather than after eight seconds of being lost.
            if(good||recovering||!(afterGap&&accurate&&confirmed>=0))break;
            recovering=true;
        }
        Reason reason=good?Reason.MATCHED:!accurate?Reason.POOR_ACCURACY:ambiguous?Reason.AMBIGUOUS:Reason.OUTSIDE_WINDOW;
        boolean reacquired=false;
        if(good&&recovering){
            double gap=recoveryAt<0?0:(time-recoveryAt)/1000.0;
            if(recoveryAt<0||gap>5||bestAlong<recoveryAlong-25||bestAlong-recoveryAlong>Math.max(35,gap*45+20))recoveryCount=0;
            recoveryAlong=bestAlong;recoveryAt=time;recoveryCount++;
            // Three agreeing fixes; two are enough after a signal gap when the distance also agrees with what
            // the car's own speed says it drove while there was no signal.
            boolean expected=afterGap&&confirmed>=0&&Math.abs(bestAlong-previous-travelled)<=Math.max(50,travelled*0.2);
            if(recoveryCount<(expected?2:3)){good=false;reason=Reason.RECOVERING;}else reacquired=true;
        }
        if(good){
            // Standing still (the phone says so): noise ahead must not ratchet the progress forward. A match
            // clearly further on than GPS wander is taken anyway.
            if(!(standing&&confirmed>=0&&!recovering&&bestAlong-confirmed<=Math.max(15,accuracy*1.5)))
                confirmed=Math.max(previous,bestAlong);
            confirmedAt=time;travelled=0;afterGap=false;anchor=gps;uncertainSince=-1;recoveryAt=-1;recoveryCount=0;
        }else{
            if(uncertainSince<0)uncertainSince=time;
            if(reason!=Reason.RECOVERING&&!afterGap){recoveryCount=0;recoveryAt=-1;}
            pendingInstruction=-1;confirmations=0;
        }
        State result=new State(new GeoMath.Progress(Math.max(0,confirmed),
                good?bestOff:(prepared!=null?prepared:GeoMath.project(path,gps)).offRouteMetres,total),good,reason,reacquired);
        result.relocating=afterGap&&!good&&time-gapEndedAt<=8000;
        return result;
    }
    /** Require two distinct confirmed fixes beyond a manoeuvre, not a predicted marker. */
    public int instruction(double[] offsets, double along, int previous) {
        if(offsets.length==0)return -1;
        int current=Math.max(0,Math.min(previous,offsets.length-1));
        if(current==offsets.length-1 || along<offsets[current]+8) {
            pendingInstruction=-1;confirmations=0;return current;
        }
        if(pendingInstruction!=current){pendingInstruction=current;confirmations=1;return current;}
        if(++confirmations<2)return current;
        pendingInstruction=-1;confirmations=0;
        // Do not skip a closely spaced next instruction without its own confirmation.
        return current+1;
    }
    public static double immediateDistance(float speed){return bound(30+speed*3.5,35,150);}
    public static double approachDistance(float speed){return bound(80+speed*10,120,420);}
    public static double earlyDistance(float speed){return bound(180+speed*27,300,1200);}
    private static double bound(double x,double min,double max){return Double.isFinite(x)?Math.max(min,Math.min(max,x)):min;}
}
