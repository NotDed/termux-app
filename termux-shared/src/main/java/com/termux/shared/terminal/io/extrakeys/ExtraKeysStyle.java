package com.termux.shared.terminal.io.extrakeys;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;

import java.util.Arrays;

/**
 * Design tokens for the keycap look shared by the {@link ExtraKeysView}, the session tab bar and its
 * panels. On Android 12+ the colors come from the wallpaper, see {@link #wallpaperOrDefaultColors}; the values
 * below are used everywhere else.
 */
public final class ExtraKeysStyle {

    /** Background of the panel behind the keys. */
    public static int PANEL_COLOR;

    /** Fill of a key at rest. */
    public static int KEY_COLOR;
    /** Fill of what can be tapped and isn't on: like a key, or nothing without {@link #setKeyBorders key borders}. */
    public static int REST_COLOR;
    private static boolean sKeyBorders = true;
    /** Fill of a key while pressed. */
    public static int KEY_PRESSED_COLOR;
    /** Outline of panels and inputs. */
    public static int BORDER_COLOR;
    /** Lines between the rows of a group. */
    public static int DIVIDER_COLOR;
    /** Accent used for active modifiers, switches and main buttons. */
    public static int ACCENT_COLOR;
    /** Text on top of an accent fill. */
    public static int ON_ACCENT_TEXT_COLOR;
    /** Quieter accent, the fill of the active session tab. */
    public static int SOFT_ACCENT_COLOR;
    /** Text on top of a soft accent fill. */
    public static int ON_SOFT_ACCENT_TEXT_COLOR;
    /** Key label color. */
    public static int KEY_TEXT_COLOR;
    /** Dimmed label color, for swipe-up hints and inactive tabs. */
    public static int KEY_HINT_TEXT_COLOR;
    /** Switches and checkboxes that are off. */
    public static int CONTROL_COLOR;
    /** Hints in empty fields, and status dots of things that are off. */
    public static int DISABLED_TEXT_COLOR;
    /** Panels, between the background and the keys. */
    public static int SHEET_COLOR;
    /** What went wrong, needs attention, or is fine. */
    public static int ERROR_COLOR;
    public static int WARN_COLOR;
    public static int OK_COLOR;
    /** Behind errors, warnings and information. */
    public static int ERROR_SOFT_COLOR;
    public static int WARN_SOFT_COLOR;
    public static int INFO_SOFT_COLOR;

    /** Colors without a wallpaper palette, in the order of {@link #apply}. */
    private static final int[] DEFAULT_COLORS = {
        0xFF000000, 0xFF16161A, 0xFF2C2C33, 0xFF26262C, 0xFF26262C,
        0xFF80DEEA, 0xFF0E0E10, 0xFF1F4A50, 0xFF80DEEA, 0xFFECECEC, 0xFF9A9AA2, 0xFF8A8A92, 0xFF6E6E78,
        0xFF0A0A0C, 0xFFED8078, 0xFFE9BF5D, 0xFF5DE98C, 0xFF341A18, 0xFF342C18, 0xFF183134};

    private static int[] sColors;

    static {
        apply(DEFAULT_COLORS);
    }

    /** Key label size in sp. */
    public static final int KEY_TEXT_SIZE_SP = 13;
    /** Minimum key label size in sp when auto-shrinking long labels. */
    public static final int KEY_MIN_TEXT_SIZE_SP = 8;
    /** Swipe-up hint label size in sp. */
    public static final int KEY_HINT_TEXT_SIZE_SP = 9;

    public static final float CORNER_RADIUS_DP = 12f;
    public static final float INSET_HORIZONTAL_DP = 2f;
    public static final float INSET_VERTICAL_DP = 2.5f;
    public static final float STROKE_WIDTH_DP = 1f;

    private ExtraKeysStyle() {}

    /**
     * Whether keys, and everything else that can be tapped, have a shape of their own, or only show
     * one while pressed or on.
     *
     * @return Whether that changed.
     */
    public static boolean setKeyBorders(boolean keyBorders) {
        if (sKeyBorders == keyBorders) return false;
        sKeyBorders = keyBorders;
        updateRestColor();
        return true;
    }

    public static boolean hasKeyBorders() {
        return sKeyBorders;
    }

    private static void updateRestColor() {
        // Not just 0, so it fades from and to the pressed color without getting darker
        REST_COLOR = sKeyBorders ? KEY_COLOR : withAlpha(KEY_PRESSED_COLOR, 0);
    }

    private static void apply(int[] colors) {
        sColors = colors;
        PANEL_COLOR = colors[0];
        KEY_COLOR = colors[1];
        KEY_PRESSED_COLOR = colors[2];
        updateRestColor();
        BORDER_COLOR = colors[3];
        DIVIDER_COLOR = colors[4];
        ACCENT_COLOR = colors[5];
        ON_ACCENT_TEXT_COLOR = colors[6];
        SOFT_ACCENT_COLOR = colors[7];
        ON_SOFT_ACCENT_TEXT_COLOR = colors[8];
        KEY_TEXT_COLOR = colors[9];
        KEY_HINT_TEXT_COLOR = colors[10];
        CONTROL_COLOR = colors[11];
        DISABLED_TEXT_COLOR = colors[12];
        SHEET_COLOR = colors[13];
        ERROR_COLOR = colors[14];
        WARN_COLOR = colors[15];
        OK_COLOR = colors[16];
        ERROR_SOFT_COLOR = colors[17];
        WARN_SOFT_COLOR = colors[18];
        INFO_SOFT_COLOR = colors[19];
    }

    /**
     * The first 13 colors for this wallpaper in the order of {@link #apply}, from which the rest follow, or
     * all the default ones before Android 12.
     */
    public static int[] wallpaperOrDefaultColors(Context context) {
        int[] colors = Build.VERSION.SDK_INT >= 31 ? wallpaperColors(context) : null;
        return colors != null ? colors : defaultColors();
    }

    public static int[] defaultColors() {
        return DEFAULT_COLORS.clone();
    }

    /**
     * Use these colors, in the order of {@link #apply}, like a theme's.
     *
     * @return Whether any color changed.
     */
    public static boolean setColors(int[] colors) {
        if (Arrays.equals(colors, sColors)) return false;
        apply(colors);
        return true;
    }

    /** The palette's colors in the order of {@link #apply}, or {@code null} if any is missing. */
    private static int[] wallpaperColors(Context context) {
        // The compile SDK predates these resources, so they are looked up by name
        String[] names = {"neutral1_1000", "neutral1_900", "neutral1_800", "neutral1_800", "neutral1_800",
            "accent1_200", "accent1_800", "accent2_700", "accent2_100", "neutral1_100", "neutral2_400", "neutral2_400", "neutral2_500"};
        int[] colors = new int[names.length];
        try {
            for (int i = 0; i < names.length; i++) {
                int id = context.getResources().getIdentifier("system_" + names[i], "color", "android");
                if (id == 0) return null;
                colors[i] = context.getResources().getColor(id, null);
            }
        } catch (Exception e) {
            return null;
        }
        // Pure black behind the keys, whatever the palette's darkest color is
        colors[0] = 0xFF000000;
        return colors;
    }

    /** {@code color} with its alpha replaced, from 0 to 255. */
    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /**
     * Add a touch ripple to a background.
     *
     * @param content The background, or {@code null} for none.
     * @param mask The shape the ripple stays inside.
     * @param textColor The color of what is on top, which the ripple takes a tint of.
     */
    public static Drawable ripple(Drawable content, Drawable mask, int textColor) {
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(textColor, 0x33)), content, mask);
    }

    /** A {@link #keyBackground}-shaped ripple over {@code content}, for keys that use normal clicks. */
    public static Drawable keyRipple(Context context, Drawable content, int textColor) {
        return ripple(content, keyBackground(context, 0xFFFFFFFF, 0), textColor);
    }

    public static float dp(Context context, float dp) {
        return dp * context.getResources().getDisplayMetrics().density;
    }

    public static int insetHorizontalPx(Context context) {
        return Math.round(dp(context, INSET_HORIZONTAL_DP));
    }

    public static int insetVerticalPx(Context context) {
        return Math.round(dp(context, INSET_VERTICAL_DP));
    }

    /**
     * A rounded keycap background. The key is visually inset inside its bounds so that keys appear
     * separated while the whole cell stays touchable.
     *
     * @param fillColor The fill color.
     * @param strokeColor The outline color, or {@code 0} for no outline.
     */
    public static Drawable keyBackground(Context context, int fillColor, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(dp(context, CORNER_RADIUS_DP));
        shape.setColor(fillColor);
        if (strokeColor != 0)
            shape.setStroke(Math.max(1, Math.round(dp(context, STROKE_WIDTH_DP))), strokeColor);
        int h = insetHorizontalPx(context);
        int v = insetVerticalPx(context);
        return new InsetDrawable(shape, h, v, h, v);
    }

}
