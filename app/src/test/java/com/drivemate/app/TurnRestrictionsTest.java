package com.drivemate.app;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class TurnRestrictionsTest {
    private static List<long[]> rules(long[]... r) { return Arrays.asList(r); }
    // prev = node we came from, next = node we go to, way = way we turn onto.

    @Test public void noRulesAllowsTurnButNotUTurn() {
        assertTrue(TurnRestrictions.allowed(1, 2, 10, rules()));
        assertFalse(TurnRestrictions.allowed(1, 1, 10, rules()));
    }
    @Test public void noTurnPolicyBlocksOnlyThatWay() {
        List<long[]> r = rules(new long[]{10, 1});
        assertFalse(TurnRestrictions.allowed(1, 2, 10, r));
        assertTrue(TurnRestrictions.allowed(1, 2, 11, r));
    }
    @Test public void noUTurnPolicyBlocksUTurnOntoWay() {
        List<long[]> r = rules(new long[]{10, 3});
        assertFalse(TurnRestrictions.allowed(1, 1, 10, r));
        assertTrue(TurnRestrictions.allowed(1, 2, 10, r));
    }
    @Test public void onlyPolicyAllowsOnlyThatWay() {
        List<long[]> r = rules(new long[]{10, 2});
        assertTrue(TurnRestrictions.allowed(1, 2, 10, r));
        assertFalse(TurnRestrictions.allowed(1, 2, 11, r));
        assertFalse("an only rule does not permit a U-turn", TurnRestrictions.allowed(1, 1, 10, r));
    }
    @Test public void onlyUTurnPolicyAllowsExplicitUTurnOnly() {
        List<long[]> r = rules(new long[]{10, 4});
        assertTrue(TurnRestrictions.allowed(1, 1, 10, r));
        assertFalse(TurnRestrictions.allowed(1, 2, 10, r));
        assertFalse(TurnRestrictions.allowed(1, 2, 11, r));
    }
    @Test public void multipleRules() {
        List<long[]> r = rules(new long[]{10, 1}, new long[]{11, 2}, new long[]{12, 2});
        assertFalse(TurnRestrictions.allowed(1, 2, 10, r));
        assertTrue(TurnRestrictions.allowed(1, 2, 11, r));
        assertTrue(TurnRestrictions.allowed(1, 2, 12, r));
        assertFalse(TurnRestrictions.allowed(1, 2, 13, r));
    }
    @Test public void noTurnBeatsOnly() {
        assertFalse(TurnRestrictions.allowed(1, 2, 10, rules(new long[]{10, 2}, new long[]{10, 1})));
    }
}
