package com.drivemate.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class DrivingSafetyPolicyTest {
    @Test public void noProblemReportsWhileGuiding() {
        assertFalse(ProblemReport.canReport(true, true, 0));
        assertFalse(ProblemReport.canReport(true, false, 0));
    }
    @Test public void reportsOnlyWhenParked() {
        assertTrue(ProblemReport.canReport(false, true, 0));
        assertTrue(ProblemReport.canReport(false, true, ProblemReport.PARKED_MPS - 0.01));
        assertFalse(ProblemReport.canReport(false, true, ProblemReport.PARKED_MPS));
        assertFalse(ProblemReport.canReport(false, true, 20));
        assertTrue("unknown speed while not guiding", ProblemReport.canReport(false, false, 30));
    }
    @Test public void localRoutesCanBeStarted() {
        assertFalse(NavigationStartPolicy.LOCAL_ROUTES_PREVIEW_ONLY);
        assertFalse(NavigationStartPolicy.previewOnly("DriveMate local preview"));
    }
}
