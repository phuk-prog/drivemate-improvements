package com.drivemate.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class MapNetworkPolicyTest {
    @Test public void truthTable() {
        for (int bits = 0; bits < 32; bits++) {
            boolean connected = (bits & 1) != 0, validated = (bits & 2) != 0, roaming = (bits & 4) != 0,
                    unmetered = (bits & 8) != 0, wifiOnly = (bits & 16) != 0;
            boolean expected = connected && validated && !roaming && (!wifiOnly || unmetered);
            assertEquals("bits " + bits, expected,
                    MapNetworkPolicy.downloadAllowed(connected, validated, roaming, unmetered, wifiOnly));
        }
    }
    @Test public void wifiOnlyWaitsOnMobileData() {
        assertFalse(MapNetworkPolicy.downloadAllowed(true, true, false, false, true));
        assertTrue(MapNetworkPolicy.downloadAllowed(true, true, false, false, false));
        assertTrue(MapNetworkPolicy.downloadAllowed(true, true, false, true, true));
    }
    @Test public void neverWhileRoaming() {
        assertFalse(MapNetworkPolicy.downloadAllowed(true, true, true, true, false));
        assertFalse(MapNetworkPolicy.allowed(true, true, true));
    }
}
