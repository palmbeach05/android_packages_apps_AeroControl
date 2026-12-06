package com.aero.control.navItems;

import android.content.Context;
import com.aero.control.R;
import java.io.File;
import java.util.ArrayList;

/**
 * Builds and manages the list of navigation drawer items displayed in the main activity.
 * Dynamically includes device-specific items based on the device model.
 */
public class NavBarItems {
    public ArrayList<PreferenceItem> ITEMS = new ArrayList<>();
    private Context mContext;

    /**
     * Creates a new navigation bar items builder.
     *
     * @param context the context used to access resources and device information
     */
    public NavBarItems(Context context) {
        this.mContext = context;
        listItems();
    }

    /**
     * Populates the navigation drawer with items. Includes device-specific items for
     * certain Motorola models.
     */
    public void listItems() {
        addItem(new PreferenceItem(R.string.slider_overview, R.drawable.overview));
        addItem(new PreferenceItem(R.string.slider_cpu_settings, R.drawable.cpu));
        addItem(new PreferenceItem(R.string.slider_statistics, R.drawable.clock));
        addItem(new PreferenceItem(R.string.slider_gpu_settings, R.drawable.gpu));
        addItem(new PreferenceItem(R.string.slider_memory_settings, R.drawable.memory));
        addItem(new PreferenceItem(R.string.slider_misc_settings, R.drawable.mixer));
        // Only devices with Motorola's battd daemon get the battery
        // calibration page, everywhere else its actions are unavailable.
        if (hasBatteryDaemon()) {
            addItem(new PreferenceItem(R.string.slider_battery_fix, R.drawable.lightning));
        }
        addItem(new PreferenceItem(R.string.slider_backup_restore, R.drawable.update));
        addItem(new PreferenceItem(R.string.slider_profile, R.drawable.profile));
        addItem(new PreferenceItem(R.string.slider_app_monitor, R.drawable.appmonitor));
        addItem(new PreferenceItem(R.string.slider_test_suite_settings, R.drawable.dashboard));
        addItem(new PreferenceItem(R.string.aero_settings, R.drawable.ic_action_settings));
    }

    /**
     * Returns whether this device has Motorola's "battd" battery daemon, i.e.
     * whether the battery calibration page can do anything useful.
     *
     * @return true if the daemon binary or its data directory exists
     */
    private boolean hasBatteryDaemon() {
        try {
            return new File("/system/bin/battd").exists()
                    || new File("/data/battd").exists();
        } catch (SecurityException e) {
            return false;
        }
    }

    /**
     * Represents a single navigation drawer item with a label and icon.
     */
    public static class PreferenceItem {
        public int content;
        public int drawable;

        /**
         * Creates a navigation drawer item.
         *
         * @param content the string resource ID for the item label
         * @param drawable the drawable resource ID for the item icon
         */
        public PreferenceItem(int content, int drawable) {
            this.content = content;
            this.drawable = drawable;
        }
    }

    private void addItem(PreferenceItem item) {
        this.ITEMS.add(item);
    }
}
