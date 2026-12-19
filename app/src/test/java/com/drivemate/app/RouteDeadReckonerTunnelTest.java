package com.drivemate.app;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** GPS drops at the tunnel portal, so the last fix is just outside: the estimate must still run through the tunnel. */
public class RouteDeadReckonerTunnelTest {
    private static List<GeoMath.Point> straightRoad(double metres) {
        List<GeoMath.Point> path = new ArrayList<>();
        for (double m = 0; m <= metres; m += 10) path.add(new GeoMath.Point(51.0 + m / 111_000.0, -0.7));
        return path;
    }

    @Test public void lastFixJustBeforeTheTunnelKeepsTheEstimateGoingThroughIt() {
        RouteDeadReckoner bridge = new RouteDeadReckoner();
        bridge.setRoute(straightRoad(5000));
        bridge.setTunnelSpans(Collections.singletonList(new double[]{1050, 2900}));
        bridge.onFix(new GeoMath.Point(51.0 + 1000 / 111_000.0, -0.7), 4f, 0, 22f, -1);
        RouteDeadReckoner.Estimate at60 = bridge.estimate(60_000);
        assertNotNull("a 60 s tunnel must not freeze the car after 30 s", at60);
        assertTrue(at60.inTunnel);
        assertTrue("the estimate stops at the tunnel's far end", at60.alongMetres <= 2900 + 1e-6);
    }

    @Test public void openRoadGapStillEndsAfterThirtySeconds() {
        RouteDeadReckoner bridge = new RouteDeadReckoner();
        bridge.setRoute(straightRoad(5000));
        bridge.setTunnelSpans(Collections.singletonList(new double[]{4000, 4500}));
        bridge.onFix(new GeoMath.Point(51.0 + 1000 / 111_000.0, -0.7), 4f, 0, 22f, -1);
        assertNotNull(bridge.estimate(20_000));
        assertNull("no tunnel within reach: the open-road limit applies", bridge.estimate(40_000));
    }
}
