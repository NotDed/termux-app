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
