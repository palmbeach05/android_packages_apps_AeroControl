package com.aero.control.helpers;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.preference.PreferenceManager;
import android.util.TypedValue;
import com.aero.control.R;

/**
 * Handles persisting and applying the user-selected light/dark/system app theme.
 * Provides methods to retrieve the current theme preference and apply it to activities.
 *
 * <p>The System theme is deliberately not mapped onto one of the app's own palettes.
 * It applies {@code AeroTheme.System} / {@code AeroSettingsTheme.System}, whose colors
 * are all resolved from {@code ?android:attr/...} against the platform theme, so a ROM
 * theme engine (CMTE/RRO) that recolors the framework theme is picked up as-is, whatever
 * its colors are. On top of that, a dark platform variant lives in
 * {@code res/values-night-v21/styles.xml}, which the platform selects when night mode is
 * active (the system-wide dark theme on API 29+, or night mode set through
 * {@link android.app.UiModeManager} on API 23-28). Android 5.0-7.1 therefore keeps the
 * light System theme unless a theme or night mode actually makes the platform dark.
 */
public class ThemeHelper {
    public static final String PREF_KEY = "app_theme";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";
    public static final String THEME_SYSTEM = "system";

    /**
     * Retrieves the user's theme preference from shared preferences. Validates
     * the stored value and falls back to light theme if invalid.
     *
     * @param context the context to access shared preferences
     * @return the theme identifier (THEME_LIGHT, THEME_DARK, or THEME_SYSTEM)
     */
    public static String getTheme(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String theme = prefs.getString(PREF_KEY, THEME_LIGHT);

        // Validate theme against known constants; migrate legacy values to THEME_LIGHT
        if (!THEME_LIGHT.equals(theme) && !THEME_DARK.equals(theme) && !THEME_SYSTEM.equals(theme)) {
            prefs.edit().putString(PREF_KEY, THEME_LIGHT).apply();
            return THEME_LIGHT;
        }

        return theme;
    }

    /**
     * Reports whether the System theme is selected and supported on this platform.
     * The System theme is only offered on API 21+, so callers that pick
     * platform-derived drawables can use this to opt in.
     *
     * @param context the context to read the theme preference from
     * @return true if the System theme should be used
     */
    public static boolean isSystemThemeInUse(Context context) {
        return THEME_SYSTEM.equals(getTheme(context)) && Build.VERSION.SDK_INT >= 21;
    }

    /**
     * Reports whether the theme currently applied to the given context draws light
     * content on a dark background. An explicit dark theme always reports true; the
     * System theme asks the platform theme itself, so a dark platform theme is detected
     * whether it comes from the system dark theme or from a theme engine that recolored
     * the framework resources.
     *
     * @param context the context whose applied theme should be inspected
     * @return true if dark colors, drawables, and dialog themes should be used
     */
    public static boolean isDarkThemeInUse(Context context) {
        String theme = getTheme(context);
        if (THEME_DARK.equals(theme)) {
            return true;
        }
        if (THEME_SYSTEM.equals(theme) && Build.VERSION.SDK_INT >= 21) {
            return isPlatformThemeDark(context);
        }
        return false;
    }

    /**
     * Determines whether the platform theme applied to the given context is a dark theme
     * by inspecting the text color it actually resolves. Theme engines can recolor the
     * platform theme to arbitrary palettes, and night mode is reported by the resources
     * themselves, so the resolved color is more reliable than a light/dark flag.
     *
     * @param context the context whose applied theme should be inspected
     * @return true if the applied theme uses light text on dark surfaces
     */
    public static boolean isPlatformThemeDark(Context context) {
        int color;
        try {
            color = resolveThemeColor(context, android.R.attr.textColorPrimary);
        } catch (Resources.NotFoundException e) {
            return false;
        }
        if (Color.alpha(color) == 0) {
            return false;
        }
        double luminance = (0.2126 * Color.red(color)
                + 0.7152 * Color.green(color)
                + 0.0722 * Color.blue(color)) / 255.0;
        return luminance > 0.5;
    }

    /**
     * Resolves the platform theme's primary text color as a color state list that can
     * be applied to a view. A color state list resource may only reference a theme
     * attribute from API 23, so a selector using {@code ?android:attr/...} is drawn red
     * on Android 5.0-6.0. Resolving the attribute here works on every supported
     * version and still follows a ROM theme overlay.
     *
     * <p>Pressed, selected, and activated rows keep the white label the other app
     * themes use, so the highlighted drawer entry stays readable on the platform list
     * selector's highlight; every other state uses the platform text color itself.
     *
     * @param context the context whose applied theme should be queried
     * @return the platform primary text color, usable as a text color on any view
     */
    public static ColorStateList getPlatformPrimaryTextColor(Context context) {
        int color = resolveThemeColor(context, android.R.attr.textColorPrimary);
        if (Color.alpha(color) == 0) {
            // Do not draw invisible text if the platform theme does not define the
            // attribute: keep the app readable by using the matching black or white.
            color = isPlatformThemeDark(context) ? Color.WHITE : Color.BLACK;
        }
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_pressed},
                        new int[]{android.R.attr.state_selected},
                        new int[]{android.R.attr.state_activated},
                        new int[]{}
                },
                new int[]{Color.WHITE, Color.WHITE, Color.WHITE, color});
    }

    /**
     * Resolves the platform color used for normal control outlines and dividers, for
     * the System theme. The fixed palettes keep their own greys; this follows a themed
     * ROM like the other platform-derived colors. The platform alpha is kept, so a
     * translucent control color blends with the surface like the framework's own
     * controls. Falls back to the neutral grey the fixed themes use when the platform
     * theme does not define the attribute.
     *
     * @param context the context whose applied theme should be queried
     * @return the platform control color, including its alpha
     */
    public static int getPlatformControlColor(Context context) {
        int color = resolveThemeColor(context, android.R.attr.colorControlNormal);
        if (Color.alpha(color) == 0) {
            color = Color.parseColor("#B0B0B0");
        }
        return color;
    }

    /**
     * Resolves a color attribute from the context's theme, following the reference to
     * either a plain color or a color state list.
     *
     * @param context the context whose theme should be queried
     * @param attribute the color attribute to resolve
     * @return the resolved color, or {@link Color#TRANSPARENT} if it is not a color
     */
    private static int resolveThemeColor(Context context, int attribute) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(attribute, value, true)) {
            return Color.TRANSPARENT;
        }
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }
        if (value.resourceId != 0) {
            return context.getResources().getColorStateList(value.resourceId).getDefaultColor();
        }
        return Color.TRANSPARENT;
    }

    /**
     * Resolves the activity theme resource for the current theme selection.
     *
     * @param context the context used to resolve the theme
     * @return the theme resource to apply to an activity
     */
    public static int getThemeResource(Context context) {
        if (THEME_DARK.equals(getTheme(context))) {
            return R.style.AeroTheme_Dark;
        }
        // The System theme draws every color from the platform theme. Its dark variant
        // is supplied by res/values-night-v21/styles.xml, so the resource system picks
        // it whenever the platform is in night mode.
        if (THEME_SYSTEM.equals(getTheme(context)) && Build.VERSION.SDK_INT >= 21) {
            return R.style.AeroTheme_System;
        }
        return R.style.AeroTheme;
    }

    /**
     * Resolves the settings activity theme resource for the current theme selection,
     * using the settings-specific variants that include Material card styling on API 21+.
     *
     * @param context the context used to resolve the theme
     * @return the theme resource to apply to a settings activity
     */
    public static int getSettingsThemeResource(Context context) {
        if (Build.VERSION.SDK_INT < 21) {
            return getThemeResource(context);
        }
        if (THEME_DARK.equals(getTheme(context))) {
            return R.style.AeroSettingsTheme_Dark;
        }
        if (THEME_SYSTEM.equals(getTheme(context))) {
            return R.style.AeroSettingsTheme_System;
        }
        return R.style.AeroSettingsTheme;
    }

    /**
     * Applies the user's selected theme to the specified activity. Should be
     * called before setContentView in onCreate.
     *
     * @param activity the activity to apply the theme to
     */
    public static void applyTheme(Activity activity) {
        activity.setTheme(getThemeResource(activity));
    }

    /**
     * Applies the user's selected theme to a settings activity, using the settings-specific
     * theme variants that include Material Design card styling on API 21+.
     *
     * @param activity the settings activity to apply the theme to
     */
    public static void applySettingsTheme(Activity activity) {
        activity.setTheme(getSettingsThemeResource(activity));
    }
}
