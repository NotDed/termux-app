package com.termux.app.terminal;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The app's icon in the launcher, in the color closest to the theme's. Android only lets an app
 * choose between entries of its manifest, so there is an activity-alias for each color.
 */
public final class AppIcon {

    static final String BLACK = "black";
    static final String MONO = "mono";
    /** Colors by hue. */
    static final Map<String, Integer> HUES = new LinkedHashMap<>();

    static {
        HUES.put("ocean", 207);
        HUES.put("forest", 123);
        HUES.put("rose", 340);
        HUES.put("amber", 45);
        HUES.put("violet", 262);
        HUES.put("ember", 14);
        HUES.put("lime", 84);
        HUES.put("jade", 155);
        HUES.put("cyan", 184);
        HUES.put("indigo", 232);
        HUES.put("magenta", 292);
        HUES.put("orchid", 318);
    }

    private AppIcon() {}

    /** The icon for an accent: the closest hue, or one without color for greys. */
    static String closest(int accent) {
        float[] hsl = ThemePalette.toHsl(accent);
        if (hsl[1] < 0.12f) return MONO;
        String closest = BLACK;
        float least = 360;
        for (Map.Entry<String, Integer> icon : HUES.entrySet()) {
            float distance = Math.abs(icon.getValue() - hsl[0]);
            distance = Math.min(distance, 360 - distance);
            if (distance < least) {
                least = distance;
                closest = icon.getKey();
            }
        }
        return closest;
    }

    /** The class name of an icon's activity-alias, like com.termux.icon.Ocean. */
    static String alias(String icon) {
        return "com.termux.icon." + Character.toUpperCase(icon.charAt(0)) + icon.substring(1);
    }

    /**
     * Use the chosen theme's icon. Call it when leaving the app: launchers redraw, and may move, an
     * icon that changes. Running sessions aren't affected.
     */
    public static void update(Context context) {
        try {
            String wanted = Themes.appIcon(context);
            PackageManager manager = context.getPackageManager();
            if (!isEnabled(manager, context, wanted)) set(manager, context, wanted, true);
            // Only after there is another one, so the app is never without an entry
            for (String icon : HUES.keySet()) if (!icon.equals(wanted)) disable(manager, context, icon);
            if (!wanted.equals(BLACK)) disable(manager, context, BLACK);
            if (!wanted.equals(MONO)) disable(manager, context, MONO);
        } catch (Exception ignored) {
            // The icon stays as it was
        }
    }

    private static void disable(PackageManager manager, Context context, String icon) {
        if (isEnabled(manager, context, icon)) set(manager, context, icon, false);
    }

    private static boolean isEnabled(PackageManager manager, Context context, String icon) {
        int state = manager.getComponentEnabledSetting(new ComponentName(context, alias(icon)));
        // The black one is enabled in the manifest
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon.equals(BLACK));
    }

    private static void set(PackageManager manager, Context context, String icon, boolean enabled) {
        manager.setComponentEnabledSetting(new ComponentName(context, alias(icon)),
            enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP);
    }

}
