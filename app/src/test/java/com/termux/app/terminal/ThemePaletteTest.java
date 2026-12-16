package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

public class ThemePaletteTest {

    private static void check(String what, int text, int background, double contrast) {
        double actual = ThemePalette.contrast(text, background);
        Assert.assertTrue(what + " " + ThemePalette.toHex(text) + " on " + ThemePalette.toHex(background) + ": " + actual, actual >= contrast);
    }

    private static void checkAccent(int accent) {
        for (int background = 0; background < 3; background++) {
            String name = ThemePalette.toHex(accent) + "/" + background + " ";
            int[] ui = ThemePalette.ui(accent, background);
            Assert.assertEquals(20, ui.length);
            // A panel is seen on the background, and a row on a panel
            double panel = ThemePalette.contrast(ui[13], ui[0]), row = ThemePalette.contrast(ui[1], ui[13]);
            Assert.assertTrue(name + "panel " + panel, panel >= 1.04);
            Assert.assertTrue(name + "row " + row, row >= 1.04);
            for (int status = 14; status <= 16; status++)
                for (int behind : new int[]{ui[13], ui[1]}) check(name + "status " + status, ui[status], behind, ThemePalette.TEXT_CONTRAST);
            for (int i = 0; i < 2; i++) check(name + "status on soft " + i, ui[14 + i], ui[17 + i], ThemePalette.TEXT_CONTRAST);
            for (int soft = 17; soft <= 19; soft++) check(name + "text on soft " + soft, ui[9], ui[soft], ThemePalette.TEXT_CONTRAST);
            for (int text : new int[]{ui[9], ui[10], ui[5]}) check(name + "on panel", text, ui[13], ThemePalette.TEXT_CONTRAST);
            for (int behind : new int[]{ui[0], ui[1]}) {
                check(name + "text", ui[9], behind, ThemePalette.TEXT_CONTRAST);
                check(name + "hint", ui[10], behind, ThemePalette.TEXT_CONTRAST);
                check(name + "accent", ui[5], behind, ThemePalette.TEXT_CONTRAST);
                check(name + "control", ui[11], behind, ThemePalette.DIM_CONTRAST);
                check(name + "disabled", ui[12], behind, ThemePalette.DIM_CONTRAST);
            }
            check(name + "text on pressed", ui[9], ui[2], ThemePalette.TEXT_CONTRAST);
            check(name + "on accent", ui[6], ui[5], ThemePalette.TEXT_CONTRAST);
            check(name + "on soft accent", ui[8], ui[7], ThemePalette.TEXT_CONTRAST);

            int[] terminal = ThemePalette.terminal(ui[0], ui[9], ui[5]);
            for (int i = 1; i < terminal.length; i++) {
                if (i == 3) continue; // Black
                check(name + ThemePalette.terminalName(i), terminal[i], terminal[0],
                    i == 11 ? ThemePalette.DIM_CONTRAST : ThemePalette.TEXT_CONTRAST);
            }
        }
    }

    @Test
    public void everyAccentIsReadable() {
        for (int hue = 0; hue < 360; hue += 5)
            for (float saturation = 0; saturation <= 1; saturation += 0.25f)
                for (float lightness = 0; lightness <= 1; lightness += 0.125f)
                    checkAccent(ThemePalette.fromHsl(hue, saturation, lightness));
    }

    @Test
    public void everyThemeIsReadable() {
        for (Themes.Theme theme : Themes.PRESETS) if (theme.accent != 0) checkAccent(theme.accent);
    }

    @Test
    public void hslRoundTrip() {
        for (int color : new int[]{0xFF80DEEA, 0xFF000000, 0xFFFFFFFF, 0xFFFF0000, 0xFF123456, 0xFF7F7F7F}) {
            float[] hsl = ThemePalette.toHsl(color);
            Assert.assertEquals(ThemePalette.toHex(color), ThemePalette.toHex(ThemePalette.fromHsl(hsl[0], hsl[1], hsl[2])));
        }
    }

    @Test
    public void hex() {
        Assert.assertEquals(Integer.valueOf(0xFF80DEEA), ThemePalette.fromHex(" #80deea "));
        Assert.assertEquals(Integer.valueOf(0xFF80DEEA), ThemePalette.fromHex("80DEEA"));
        Assert.assertNull(ThemePalette.fromHex("#80DEE"));
        Assert.assertNull(ThemePalette.fromHex("blue"));
        Assert.assertEquals("color15", ThemePalette.terminalName(18));
    }

}
