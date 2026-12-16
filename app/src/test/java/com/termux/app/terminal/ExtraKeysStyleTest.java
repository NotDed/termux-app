package com.termux.app.terminal;

import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ExtraKeysStyleTest {

    @Test
    public void keyBorders() {
        int[] colors = ExtraKeysStyle.defaultColors();
        Assert.assertEquals(ExtraKeysStyle.KEY_COLOR, ExtraKeysStyle.REST_COLOR);
        try {
            Assert.assertTrue(ExtraKeysStyle.setKeyBorders(false));
            Assert.assertFalse(ExtraKeysStyle.setKeyBorders(false));
            Assert.assertEquals(0, ExtraKeysStyle.REST_COLOR >>> 24);
            // Also after changing the theme
            ExtraKeysStyle.setColors(ThemePalette.ui(0xFF64B5F6, ThemePalette.BACKGROUND_TINTED));
            Assert.assertEquals(0, ExtraKeysStyle.REST_COLOR >>> 24);
            Assert.assertTrue(ExtraKeysStyle.setKeyBorders(true));
            Assert.assertEquals(ExtraKeysStyle.KEY_COLOR, ExtraKeysStyle.REST_COLOR);
        } finally {
            ExtraKeysStyle.setKeyBorders(true);
            ExtraKeysStyle.setColors(colors);
        }
    }

    /** Without a wallpaper palette (before Android 12) the colors stay the original cyan on black. */
    @Test
    public void defaultColorsBeforeAndroid12() {
        Assert.assertFalse(ExtraKeysStyle.setColors(ExtraKeysStyle.wallpaperOrDefaultColors(RuntimeEnvironment.systemContext)));
        Assert.assertEquals(0xFF000000, ExtraKeysStyle.PANEL_COLOR);
        Assert.assertEquals(0xFF16161A, ExtraKeysStyle.KEY_COLOR);
        Assert.assertEquals(0xFF2C2C33, ExtraKeysStyle.KEY_PRESSED_COLOR);
        Assert.assertEquals(0xFF80DEEA, ExtraKeysStyle.ACCENT_COLOR);
        Assert.assertEquals(0xFF0E0E10, ExtraKeysStyle.ON_ACCENT_TEXT_COLOR);
        Assert.assertEquals(0xFFECECEC, ExtraKeysStyle.KEY_TEXT_COLOR);
        Assert.assertEquals(0xFF9A9AA2, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
    }

}
