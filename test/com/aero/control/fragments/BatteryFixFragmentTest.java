package com.aero.control.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class BatteryFixFragmentTest {
    @Test
    public void formatsSystemBatteryLevelAsPercentage() {
        assertEquals("75%", BatteryFixFragment.formatSystemBatteryPercentage(3, 4));
        assertEquals("100%", BatteryFixFragment.formatSystemBatteryPercentage(100, 100));
    }

    @Test
    public void rejectsInvalidSystemBatteryLevel() {
        assertNull(BatteryFixFragment.formatSystemBatteryPercentage(-1, 100));
        assertNull(BatteryFixFragment.formatSystemBatteryPercentage(1, 0));
        assertNull(BatteryFixFragment.formatSystemBatteryPercentage(101, 100));
    }
}
