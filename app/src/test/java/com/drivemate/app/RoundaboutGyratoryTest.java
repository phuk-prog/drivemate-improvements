package com.drivemate.app;

import static org.junit.Assert.*;

import org.junit.Test;

/** A 4th exit with a sharp-left overall turn is implausible on a small roundabout, but normal on a big gyratory. */
public class RoundaboutGyratoryTest {
    @Test public void smallRoundaboutStillRejectsAnImplausibleExit() {
        assertFalse(RoundaboutExits.plausible(4, -120));
    }

    @Test public void gyratoryThresholdIsLargerThanAnOrdinaryRoundabout() {
        // An ordinary UK roundabout is 30-60 m round; Eastville (Bristol) takes 230 m to its 4th exit.
        assertTrue(RoundaboutExits.GYRATORY_METRES > 100);
        assertTrue(RoundaboutExits.GYRATORY_METRES < 230);
    }
}
