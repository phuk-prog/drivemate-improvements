package com.drivemate.app;

/** Display-only smoothing. The location worker may prepare against an immutable
 * snapshot; the ordered owner commits it or recomputes after a reset/new fix. */
public final class VehicleFilter {
    /** Below this reported speed the car is standing: the shown position is held still. */
    static final float STATIONARY_MPS=0.6f;
    private static final class State {
        final GeoMath.Point point,held; final long time; final boolean moved;
        State(GeoMath.Point point,long time,GeoMath.Point held,boolean moved){this.point=point;this.time=time;this.held=held;this.moved=moved;}
    }
    static final class Prepared {
        private final State base,next;
        private Prepared(State base,State next){this.base=base;this.next=next;}
    }
    private volatile State state = new State(null,0,null,false);
    Prepared prepare(GeoMath.Point fix,long timestamp,float accuracyMetres,float speedMetresPerSecond){
        State base=state;
        GeoMath.Point previous=base.point,result=fix,held=null;
        boolean moved=false;
        if(previous!=null&&timestamp>=base.time&&timestamp-base.time<=12000&&!(accuracyMetres>65)){
            double gap=GeoMath.distance(previous,fix);
            if(!(gap>Math.max(50,speedMetresPerSecond*4+30))){
                double alpha=speedMetresPerSecond<2?.28:.64;
                result=new GeoMath.Point(previous.lat+(fix.lat-previous.lat)*alpha,
                        previous.lon+(fix.lon-previous.lon)*alpha);
            }
            // Standing still, GPS wanders. Keep the car where it stopped until it reports moving again, or the
            // fixes are too far away to be wander. A negative speed means the phone reported none.
            // One stray speed reading does not release a car that has been standing; two in a row, or a clear one, do.
            boolean still=speedMetresPerSecond>=0&&speedMetresPerSecond<STATIONARY_MPS;
            boolean stray=!still&&base.held!=null&&!base.moved&&speedMetresPerSecond>=0&&speedMetresPerSecond<2f;
            if(still||stray){
                held=base.held!=null?base.held:result;
                moved=stray;
                if(GeoMath.distance(held,fix)<=Math.max(30,accuracyMetres*2))result=held;
                else held=result;
            }
        }
        return new Prepared(base,new State(result,timestamp,held,moved));
    }
    public GeoMath.Point apply(GeoMath.Point fix,long timestamp,float accuracyMetres,float speedMetresPerSecond){
        return applyPrepared(fix,timestamp,accuracyMetres,speedMetresPerSecond,null);
    }
    GeoMath.Point applyPrepared(GeoMath.Point fix,long timestamp,float accuracyMetres,float speedMetresPerSecond,Prepared prepared){
        Prepared p=prepared!=null&&prepared.base==state?prepared:prepare(fix,timestamp,accuracyMetres,speedMetresPerSecond);
        state=p.next;return state.point;
    }
    public void reset(){state=new State(null,0,null,false);}
}
