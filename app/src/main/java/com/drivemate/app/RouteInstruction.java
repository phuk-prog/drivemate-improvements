package com.drivemate.app;


/** One guidance instruction along a route, from any routing engine. */
public final class RouteInstruction {
    public final double routeOffsetMetres;
    public final String message;
    public final String maneuver;
    public final String junctionType;
    public final int exitNumber;
    public final double turnAngleDegrees;
    public final String street;
    public final String signpost;
    public final String highwayExit;
    public final String roadNumbers;
    public final String drivingSide;
    public RouteInstruction(double routeOffsetMetres, String message, String maneuver,
                       String junctionType, int exitNumber, double turnAngleDegrees,
                       String street, String signpost) {
        this(routeOffsetMetres,message,maneuver,junctionType,exitNumber,turnAngleDegrees,street,signpost,"","","");
    }
    public RouteInstruction(double routeOffsetMetres,String message,String maneuver,
                       String junctionType,int exitNumber,double turnAngleDegrees,
                       String street,String signpost,String highwayExit,String roadNumbers,String drivingSide) {
        this.routeOffsetMetres = routeOffsetMetres;
        this.message = message;
        this.maneuver = maneuver;
        this.junctionType = junctionType;
        this.exitNumber = exitNumber;
        this.turnAngleDegrees = turnAngleDegrees;
        this.street = street;
        this.signpost = signpost;
        this.highwayExit=highwayExit; this.roadNumbers=roadNumbers; this.drivingSide=drivingSide;
    }
}
