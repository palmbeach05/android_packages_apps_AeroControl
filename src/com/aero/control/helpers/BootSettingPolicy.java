package com.aero.control.helpers;

/** Determines whether a saved setting should be applied during profile changes or boot. */
final class BootSettingPolicy {
    private BootSettingPolicy() {
    }

    static boolean shouldApplySavedPreference(boolean onBoot, boolean hasSavedPreference) {
        return !onBoot || hasSavedPreference;
    }
}
