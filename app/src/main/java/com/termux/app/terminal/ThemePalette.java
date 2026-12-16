package com.termux.app.terminal;

/**
 * Works out every color of a theme from one accent and a kind of background, keeping text readable
 * on what it is drawn on. Without Android types, so it can be unit tested.
 */
final class ThemePalette {

    static final int BACKGROUND_BLACK = 0;
    static final int BACKGROUND_DARK = 1;
    static final int BACKGROUND_TINTED = 2;

    /** Contrast for text, and for dim text and signs, as in the web accessibility guidelines. */
    static final double TEXT_CONTRAST = 4.5;
    static final double DIM_CONTRAST = 3;

    private ThemePalette() {}

    // ---- Interface ----

    /** The interface colors, in the order of {@code ExtraKeysStyle.apply}. */
    static int[] ui(int accent, int background) {
        return complete(base(accent, background));
    }

    /**
     * Add the colors that follow from the others: panels, which stand between the background and the
     * keys, and what means error, warning and fine, as strong as the theme is.
     *
     * @param base The first 13 colors of {@code ExtraKeysStyle.apply}.
     */
    static int[] complete(int[] base) {
        int[] colors = java.util.Arrays.copyOf(base, 20);
        int key = base[1];
        int sheet = mix(base[0], key, 0.45f);
        float strength = 0.55f + 0.3f * toHsl(base[5])[1];
        colors[13] = sheet;
        float softLightness = Math.min(0.2f, toHsl(key)[2] + 0.055f);
        float[] hues = {4, 42, 140};
        for (int i = 0; i < hues.length; i++) {
            int status = readable(fromHsl(hues[i], strength, i == 0 ? 0.7f : 0.64f), key, TEXT_CONTRAST);
            // The soft version goes behind it. From its own hue: mixed into the panel, amber on blue turns olive
            int soft = fromHsl(hues[i], 0.36f, softLightness);
            status = readable(status, soft, TEXT_CONTRAST);
            colors[14 + i] = status;
            if (i < 2) colors[17 + i] = soft;
        }
        colors[19] = fromHsl(toHsl(base[5])[0], 0.5f * toHsl(base[5])[1], softLightness);
        return colors;
    }

    /** {@code amount} of {@code over} on {@code under}, as a solid color. */
    static int mix(int under, int over, float amount) {
        int result = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (under >> shift) & 0xFF, b = (over >> shift) & 0xFF;
            result |= Math.round(a + (b - a) * amount) << shift;
        }
        return result;
    }

    private static int[] base(int accent, int background) {
        float[] hsl = toHsl(accent);
        float hue = hsl[0], strength = hsl[1];
        int panel, key, pressed;
        if (background == BACKGROUND_TINTED) {
            panel = fromHsl(hue, strength * 0.45f, 0.075f);
            key = fromHsl(hue, strength * 0.38f, 0.145f);
            pressed = fromHsl(hue, strength * 0.35f, 0.24f);
        } else {
            boolean black = background == BACKGROUND_BLACK;
            panel = black ? 0xFF000000 : fromHsl(hue, strength * 0.1f, 0.06f);
            key = fromHsl(hue, strength * 0.14f, black ? 0.1f : 0.125f);
            pressed = fromHsl(hue, strength * 0.14f, black ? 0.19f : 0.215f);
        }
        int main = readable(accent, key, TEXT_CONTRAST);
        int soft = fromHsl(hue, strength * 0.5f, 0.25f);
        return new int[]{
            panel, key, pressed,
            fromHsl(hue, strength * 0.16f, background == BACKGROUND_TINTED ? 0.23f : 0.18f), // border
            fromHsl(hue, strength * 0.16f, background == BACKGROUND_TINTED ? 0.21f : 0.17f), // divider
            main, fromHsl(hue, strength * 0.5f, 0.07f),
            soft, readable(fromHsl(hue, strength * 0.7f, 0.85f), soft, TEXT_CONTRAST),
            fromHsl(hue, strength * 0.15f, 0.92f),
            readable(fromHsl(hue, strength * 0.1f, 0.6f), key, TEXT_CONTRAST),
            readable(fromHsl(hue, strength * 0.1f, 0.55f), key, DIM_CONTRAST),
            readable(fromHsl(hue, strength * 0.08f, 0.45f), key, DIM_CONTRAST)};
    }

    // ---- Terminal ----

    private static final float[] ANSI_HUES = {0, 4, 135, 44, 214, 292, 186};

    /** Background, text and cursor, then the 16 ANSI colors, for a terminal next to these interface colors. */
    static int[] terminal(int background, int text, int accent) {
        float hue = toHsl(accent)[0], strength = toHsl(accent)[1];
        int[] colors = new int[19];
        colors[0] = background;
        colors[1] = readable(text, background, TEXT_CONTRAST);
        colors[2] = accent;
        // Black is used behind text, so it stays dark. Bright black is dim text
        colors[3] = fromHsl(hue, strength * 0.2f, 0.2f);
        colors[3 + 8] = readable(fromHsl(hue, strength * 0.12f, 0.48f), background, DIM_CONTRAST);
        for (int i = 1; i <= 6; i++) {
            // The usual hues, so red still means error, but as strong as the theme is
            float saturation = 0.5f + 0.3f * strength;
            colors[3 + i] = readable(fromHsl(ANSI_HUES[i], saturation, 0.62f), background, TEXT_CONTRAST);
            colors[3 + 8 + i] = readable(fromHsl(ANSI_HUES[i], Math.min(1, saturation + 0.1f), 0.76f), background, TEXT_CONTRAST);
        }
        colors[3 + 7] = fromHsl(hue, strength * 0.1f, 0.8f);
        colors[3 + 15] = fromHsl(hue, strength * 0.1f, 0.97f);
        return colors;
    }

    /** The name Termux's color files use for each of {@link #terminal}. */
    static String terminalName(int index) {
        return index == 0 ? "background" : index == 1 ? "foreground" : index == 2 ? "cursor" : "color" + (index - 3);
    }

    static String toHex(int color) {
        return String.format(java.util.Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    /** A color written like #80DEEA or 80deea, or null if it isn't one. */
    static Integer fromHex(String text) {
        String hex = text.trim().replaceFirst("^#", "");
        return hex.matches("[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(hex, 16) : null;
    }

    // ---- Contrast ----

    /** {@code color}, made lighter as far as needed to be read on the dark {@code background}. */
    static int readable(int color, int background, double contrast) {
        float[] hsl = toHsl(color);
        int result = color;
        while (contrast(result, background) < contrast && hsl[2] < 1) {
            hsl[2] = Math.min(1, hsl[2] + 0.01f);
            result = fromHsl(hsl[0], hsl[1], hsl[2]);
        }
        return result;
    }

    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(color >> 16) + 0.7152 * linear(color >> 8) + 0.0722 * linear(color);
    }

    private static double linear(int channel) {
        double value = (channel & 0xFF) / 255.0;
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    // ---- Hue (0-360), saturation and lightness (0-1) ----

    static float[] toHsl(int color) {
        float r = ((color >> 16) & 0xFF) / 255f, g = ((color >> 8) & 0xFF) / 255f, b = (color & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), delta = max - min;
        float lightness = (max + min) / 2, hue = 0, saturation = 0;
        if (delta > 0) {
            saturation = delta / (1 - Math.abs(2 * lightness - 1));
            if (max == r) hue = ((g - b) / delta + 6) % 6;
            else if (max == g) hue = (b - r) / delta + 2;
            else hue = (r - g) / delta + 4;
        }
        return new float[]{hue * 60, Math.min(1, saturation), lightness};
    }

    static int fromHsl(float hue, float saturation, float lightness) {
        float c = (1 - Math.abs(2 * lightness - 1)) * saturation;
        float x = c * (1 - Math.abs((hue / 60) % 2 - 1));
        float m = lightness - c / 2;
        float r = 0, g = 0, b = 0;
        switch (((int) (hue / 60)) % 6) {
            case 0: r = c; g = x; break;
            case 1: r = x; g = c; break;
            case 2: g = c; b = x; break;
            case 3: g = x; b = c; break;
            case 4: r = x; b = c; break;
            default: r = c; b = x; break;
        }
        return 0xFF000000 | channel(r + m) << 16 | channel(g + m) << 8 | channel(b + m);
    }

    private static int channel(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255)));
    }

}
