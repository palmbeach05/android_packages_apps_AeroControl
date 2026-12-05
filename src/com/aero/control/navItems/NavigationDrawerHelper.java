package com.aero.control.navItems;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.support.v4.view.GravityCompat;
import android.support.v4.widget.DrawerLayout;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import com.aero.control.R;
import com.aero.control.helpers.ThemeHelper;
import com.ikimuhendis.ldrawer.ActionBarDrawerToggle;
import com.ikimuhendis.ldrawer.DrawerArrowDrawable;

import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * Reusable navigation-drawer component shared by AeroActivity, PrefsActivity and
 * AboutActivity. It wires up the R.id.left_drawer ListView with the NavBarItems
 * adapter, and configures the DrawerArrowDrawable/ActionBarDrawerToggle pair so the
 * action-bar menu icon opens or closes the drawer over the activity's current content.
 */
public class NavigationDrawerHelper {

    /**
     * Callback interface for handling drawer item selection events.
     */
    public interface OnDrawerItemSelectedListener {
        /**
         * Called when a drawer item is selected by the user.
         *
         * @param item the selected preference item
         * @param position the position of the item in the drawer list
         */
        void onDrawerItemSelected(NavBarItems.PreferenceItem item, int position);
    }

    private final DrawerLayout mDrawerLayout;
    private final ActionBarDrawerToggle mDrawerToggle;
    private final ItemAdapter mAdapter;
    private final ListView mDrawerList;

    /**
     * Creates and configures the navigation drawer for the specified activity.
     * Sets up the drawer layout, list adapter, action bar integration, and
     * drawer toggle animation.
     *
     * @param activity the activity that hosts this navigation drawer
     * @param listener callback for handling drawer item selections
     */
    public NavigationDrawerHelper(final Activity activity, final OnDrawerItemSelectedListener listener) {
        this.mDrawerLayout = (DrawerLayout) activity.findViewById(R.id.drawer_layout);
        this.mDrawerList = (ListView) activity.findViewById(R.id.left_drawer);

        this.mDrawerLayout.setDrawerShadow(R.drawable.drawer_shadow, GravityCompat.START);

        NavBarItems content = new NavBarItems(activity);
        this.mAdapter = new ItemAdapter(activity, content.ITEMS, ThemeHelper.getTheme(activity));
        this.mDrawerList.setAdapter((ListAdapter) this.mAdapter);
        this.mDrawerList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                NavBarItems.PreferenceItem item = NavigationDrawerHelper.this.mAdapter.getItem(position);
                if (item != null && listener != null) {
                    listener.onDrawerItemSelected(item, position);
                }
            }
        });

        activity.getActionBar().setDisplayHomeAsUpEnabled(true);
        activity.getActionBar().setHomeButtonEnabled(true);

        DrawerArrowDrawable drawerArrow = new DrawerArrowDrawable(activity) {
            @Override
            public boolean isLayoutRtl() {
                return false;
            }
        };

        this.mDrawerToggle = new ActionBarDrawerToggle(activity, this.mDrawerLayout, drawerArrow, R.string.drawer_open, R.string.drawer_close) {
            @Override
            public void onDrawerClosed(View view) {
                super.onDrawerClosed(view);
                activity.invalidateOptionsMenu();
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                super.onDrawerOpened(drawerView);
                activity.invalidateOptionsMenu();
            }
        };
        this.mDrawerLayout.setDrawerListener(this.mDrawerToggle);
    }

    /**
     * Installs the supplied indicator drawable as the action-bar up/home indicator.
     * Uses reflection to call the hidden {@code ActionBar.setHomeAsUpIndicator(Drawable)}
     * method when available, falling back to swapping the android.R.id.home ImageView's
     * drawable directly on API 14, where that method does not exist. Does not require a
     * {@link DrawerLayout}, so it can be used by activities without a navigation drawer.
     */
    public static void setActionBarUpIndicator(Activity activity, Drawable indicator) {
        try {
            Method setHomeAsUpIndicator = ActionBar.class.getDeclaredMethod(
                    "setHomeAsUpIndicator", Drawable.class);
            setHomeAsUpIndicator.invoke(activity.getActionBar(), indicator);
            return;
        } catch (Exception e) {
            Log.e(NavigationDrawerHelper.class.getName(), "setActionBarUpIndicator error", e);
        }

        View home = activity.findViewById(android.R.id.home);
        if (home == null) {
            return;
        }

        ViewGroup parent = (ViewGroup) home.getParent();
        if (parent.getChildCount() != 2) {
            return;
        }

        View first = parent.getChildAt(0);
        View second = parent.getChildAt(1);
        View up = first.getId() == android.R.id.home ? second : first;

        if (up instanceof ImageView) {
            ((ImageView) up).setImageDrawable(indicator);
        }
    }

    /**
     * Synchronizes the state of the drawer toggle indicator with the drawer state.
     * Should be called from the activity's onPostCreate method.
     */
    public void syncState() {
        this.mDrawerToggle.syncState();
    }

    /**
     * Forwards configuration changes to the drawer toggle so it can adjust its
     * animation behavior. Should be called from the activity's onConfigurationChanged method.
     *
     * @param newConfig the new device configuration
     */
    public void onConfigurationChanged(Configuration newConfig) {
        this.mDrawerToggle.onConfigurationChanged(newConfig);
    }

    /**
     * Forwards menu item selections to the drawer toggle to handle the home/up button.
     * Should be called from the activity's onOptionsItemSelected method.
     *
     * @param item the selected menu item
     * @return true if the drawer toggle handled the event, false otherwise
     */
    public boolean onOptionsItemSelected(MenuItem item) {
        return this.mDrawerToggle.onOptionsItemSelected(item);
    }

    /**
     * Closes all open drawer views.
     */
    public void closeDrawers() {
        this.mDrawerLayout.closeDrawers();
    }

    /**
     * Returns whether the start drawer is currently open.
     */
    public boolean isDrawerOpen() {
        return this.mDrawerLayout.isDrawerOpen(GravityCompat.START);
    }

    /**
     * Returns the drawer item at the specified position.
     *
     * @param position the position of the item in the drawer list
     * @return the preference item at that position
     */
    public NavBarItems.PreferenceItem getItem(int position) {
        return this.mAdapter.getItem(position);
    }

    /**
     * Returns the total number of items in the drawer.
     *
     * @return the number of drawer items
     */
    public int getItemCount() {
        return this.mAdapter.getCount();
    }

    /**
     * Marks the drawer item with the supplied resource ID as checked without
     * invoking the selection listener or changing the drawer state.
     *
     * @param resourceId the string resource ID identifying the drawer item
     * @return the matching item position, or {@code -1} when no item matches
     */
    public int setItemCheckedByResourceId(int resourceId) {
        for (int position = 0; position < this.mAdapter.getCount(); position++) {
            NavBarItems.PreferenceItem item = this.mAdapter.getItem(position);
            if (item != null && item.content == resourceId) {
                this.mDrawerList.setItemChecked(position, true);
                return position;
            }
        }
        return -1;
    }

    private static final class ItemAdapter extends ArrayAdapter<NavBarItems.PreferenceItem> {
        private static final Typeface FONT = Typeface.create("sans-serif-condensed", 0);
        private final ArrayList<NavBarItems.PreferenceItem> items;
        private final String currentTheme;

        ItemAdapter(Context context, ArrayList<NavBarItems.PreferenceItem> objects, String currentTheme) {
            super(context, R.layout.adapter_item, objects);
            this.items = objects;
            this.currentTheme = currentTheme;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(getContext()).inflate(R.layout.adapter_item, null);
            }
            NavBarItems.PreferenceItem item = this.items.get(position);
            if (item != null) {
                ImageView icon = (ImageView) v.findViewById(R.id.icon);
                TextView text = (TextView) v.findViewById(R.id.text);
                text.setTypeface(FONT);
                if (icon != null) {
                    icon.setImageResource(item.drawable);
                }
                if (text != null) {
                    text.setText(getContext().getString(item.content));
                    if (ThemeHelper.THEME_SYSTEM.equals(this.currentTheme) && Build.VERSION.SDK_INT >= 21) {
                        // Resolve the platform text color in code: a color state list
                        // that references a theme attribute is only resolved from
                        // API 23, and is drawn red on Android 5.0-6.0. The list
                        // selector supplies the pressed and activated highlight.
                        text.setTextColor(ThemeHelper.getPlatformPrimaryTextColor(getContext()));
                    } else if (ThemeHelper.isDarkThemeInUse(getContext())) {
                        text.setTextColor(getContext().getResources().getColorStateList(R.drawable.textview_drawer_dark));
                    } else {
                        text.setTextColor(getContext().getResources().getColorStateList(R.drawable.textview_drawer));
                    }
                }
            }
            return v;
        }
    }
}
