package com.aero.control.helpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BootSettingPolicyTest {
    @Test
    public void skipsBootApplicationWhenPreferenceWasNotSaved() {
        assertFalse(BootSettingPolicy.shouldApplySavedPreference(true, false));
    }

    @Test
    public void appliesExplicitlySavedBootPreference() {
        assertTrue(BootSettingPolicy.shouldApplySavedPreference(true, true));
    }

    @Test
    public void profileChangesStillApplyMissingValues() {
        assertTrue(BootSettingPolicy.shouldApplySavedPreference(false, false));
    }
}
