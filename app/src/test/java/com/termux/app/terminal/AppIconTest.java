package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AppIconTest {

    private static List<String> icons() {
        List<String> icons = new ArrayList<>(AppIcon.HUES.keySet());
        icons.add(AppIcon.BLACK);
        icons.add(AppIcon.MONO);
        return icons;
    }

    @Test
    public void manifestHasEveryIconAndOneEnabled() throws Exception {
        String manifest = new String(Files.readAllBytes(new File("src/main/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        Matcher alias = Pattern.compile("<activity-alias\\s+android:name=\"(\\.icon\\.\\w+)\"\\s+android:enabled=\"(\\w+)\"").matcher(manifest);
        List<String> found = new ArrayList<>();
        List<String> enabled = new ArrayList<>();
        while (alias.find()) {
            found.add("com.termux" + alias.group(1));
            if (alias.group(2).equals("true")) enabled.add("com.termux" + alias.group(1));
        }
        List<String> expected = new ArrayList<>();
        for (String icon : icons()) {
            expected.add(AppIcon.alias(icon));
            Assert.assertTrue(icon, new File("src/main/res/mipmap-anydpi-v26/ic_app_" + icon + ".xml").isFile());
            Assert.assertTrue(icon, new File("src/main/res/drawable/ic_app_background_" + icon + ".xml").isFile());
        }
        expected.sort(null);
        found.sort(null);
        Assert.assertEquals(expected, found);
        Assert.assertEquals(java.util.Collections.singletonList(AppIcon.alias(AppIcon.BLACK)), enabled);
    }

    @Test
    public void everyAccentHasAnIcon() {
        for (int hue = 0; hue < 360; hue++)
            Assert.assertTrue(AppIcon.HUES.containsKey(AppIcon.closest(ThemePalette.fromHsl(hue, 0.6f, 0.6f))));
        Assert.assertEquals(AppIcon.MONO, AppIcon.closest(0xFFD0D0D0));
        // Themes with their own icon get it
        for (Themes.Theme theme : Themes.PRESETS)
            if (theme.accent != 0) Assert.assertEquals(theme.id, AppIcon.closest(theme.accent));
    }

}
