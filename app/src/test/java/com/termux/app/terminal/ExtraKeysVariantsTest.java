package com.termux.app.terminal;

import com.termux.shared.terminal.io.extrakeys.ExtraKeyButton;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysConstants;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysInfo;

import org.json.JSONArray;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ExtraKeysVariantsTest {

    private static final String LAYOUT = "[[\"ESC\", {\"key\": \"-\", \"popup\": \"|\", \"variants\": [\"_\", {\"macro\": \"CTRL c\", \"display\": \"^C\"}]}]]";

    @Test
    public void fileRoundTrip() throws Exception {
        List<List<ExtraKeysFile.Key>> layout = ExtraKeysFile.parse(LAYOUT);
        ExtraKeysFile.Key dash = layout.get(0).get(1);
        Assert.assertEquals(2, dash.variants.size());
        Assert.assertEquals("_", dash.variants.get(0).key);
        Assert.assertEquals("CTRL c", dash.variants.get(1).macro);
        Assert.assertEquals("^C", dash.variants.get(1).display);

        List<List<ExtraKeysFile.Key>> back = ExtraKeysFile.parse(ExtraKeysFile.toJson(layout));
        Assert.assertEquals(2, back.get(0).get(1).variants.size());
        Assert.assertEquals("|", back.get(0).get(1).popup.key);
        // A plain key is still written as just its name
        Assert.assertEquals("ESC", new JSONArray(ExtraKeysFile.toJson(layout)).getJSONArray(0).get(0));
    }

    @Test
    public void copyIsDeep() throws Exception {
        ExtraKeysFile.Key dash = ExtraKeysFile.parse(LAYOUT).get(0).get(1);
        ExtraKeysFile.Key copy = dash.copy();
        copy.variants.get(0).key = "+";
        copy.variants.remove(1);
        Assert.assertEquals("_", dash.variants.get(0).key);
        Assert.assertEquals(2, dash.variants.size());
    }

    @Test
    public void parsedForTheKeys() throws Exception {
        ExtraKeyButton[][] buttons = new ExtraKeysInfo(LAYOUT,
            ExtraKeysConstants.EXTRA_KEY_DISPLAY_MAPS.DEFAULT_CHAR_DISPLAY, ExtraKeysConstants.CONTROL_CHARS_ALIASES).getMatrix();
        Assert.assertFalse(buttons[0][0].hasVariants());
        Assert.assertTrue(buttons[0][0].getVariants().isEmpty());
        List<ExtraKeyButton> variants = buttons[0][1].getVariants();
        Assert.assertEquals(2, variants.size());
        Assert.assertEquals("_", variants.get(0).getKey());
        Assert.assertTrue(variants.get(1).isMacro());
        Assert.assertEquals("^C", variants.get(1).getDisplay());
        Assert.assertEquals("|", buttons[0][1].getPopup().getKey());
    }

    @Test
    public void atMostEight() throws Exception {
        StringBuilder many = new StringBuilder("[[{\"key\": \"a\", \"variants\": [");
        for (int i = 0; i < 12; i++) many.append(i == 0 ? "" : ",").append("\"").append(i).append("\"");
        many.append("]}]]");
        ExtraKeyButton[][] buttons = new ExtraKeysInfo(many.toString(),
            ExtraKeysConstants.EXTRA_KEY_DISPLAY_MAPS.DEFAULT_CHAR_DISPLAY, ExtraKeysConstants.CONTROL_CHARS_ALIASES).getMatrix();
        Assert.assertEquals(ExtraKeyButton.MAX_VARIANTS, buttons[0][0].getVariants().size());
    }
}
