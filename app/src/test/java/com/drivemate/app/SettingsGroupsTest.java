package com.drivemate.app;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class SettingsGroupsTest {
    @Test public void everyIndexAppearsExactlyOnce() {
        int[] seen = new int[SettingsGroups.TOTAL];
        for (SettingsGroups.Group g : SettingsGroups.GROUPS)
            for (int i : g.items) {
                assertTrue("index " + i + " out of range in " + g.title, i >= 0 && i < SettingsGroups.TOTAL);
                seen[i]++;
            }
        for (int i = 0; i < seen.length; i++) assertEquals("index " + i, 1, seen[i]);
    }
    @Test public void togglesAndClosingItemsAreRealIndices() {
        for (int i : SettingsGroups.TOGGLES) assertTrue(i >= 0 && i < SettingsGroups.TOTAL);
        for (int i : SettingsGroups.CLOSES_SCREEN) assertTrue(i >= 0 && i < SettingsGroups.TOTAL);
        assertTrue(SettingsGroups.isToggle(7));
        assertFalse(SettingsGroups.isToggle(0));
    }
    @Test public void onlyTheDeveloperGroupIsHidden() {
        int dev = 0;
        for (SettingsGroups.Group g : SettingsGroups.GROUPS) if (g.developer) dev++;
        assertEquals(1, dev);
    }
}
