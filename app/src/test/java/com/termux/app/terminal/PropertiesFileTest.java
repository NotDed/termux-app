package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

public class PropertiesFileTest {

    private static final List<String> FILE = Arrays.asList(
        "### Cursor style: block, bar, underline.",
        "# terminal-cursor-style = block",
        "",
        "extra-keys = [ \\",
        "  [\"ESC\", \\",
        "    fullscreen = not an option \\",
        "  ] \\",
        "]",
        "volume-keys=volume",
        "# a comment that ends with a backslash \\",
        "back-key: escape");

    private static String value(List<String> lines, String key) throws Exception {
        Properties properties = new Properties();
        properties.load(new StringReader(String.join("\n", lines)));
        return properties.getProperty(key);
    }

    @Test
    public void replacesOnlyTheOption() throws Exception {
        List<String> lines = new ArrayList<>(FILE);
        PropertiesFile.set(lines, "volume-keys", "virtual", "virtual");
        List<String> expected = new ArrayList<>(FILE);
        expected.set(8, "volume-keys = virtual");
        Assert.assertEquals(expected, lines);

        PropertiesFile.set(lines, "back-key", "back", "back");
        expected.set(10, "back-key = back");
        Assert.assertEquals(expected, lines);
        Assert.assertEquals("back", value(lines, "back-key"));
    }

    @Test
    public void addsAndTakesOutItsOwn() throws Exception {
        List<String> lines = new ArrayList<>(FILE);
        PropertiesFile.set(lines, "terminal-cursor-style", "bar", "block");
        PropertiesFile.set(lines, "fullscreen", "true", "false");
        Assert.assertEquals(FILE, lines.subList(0, FILE.size()));
        Assert.assertEquals(Arrays.asList("", PropertiesFile.MARKER, "terminal-cursor-style = bar", "fullscreen = true"),
            lines.subList(FILE.size(), lines.size()));
        Assert.assertEquals("bar", value(lines, "terminal-cursor-style"));
        Assert.assertEquals("true", value(lines, "fullscreen"));

        PropertiesFile.set(lines, "terminal-cursor-style", null, "block");
        Assert.assertNull(value(lines, "terminal-cursor-style"));
        Assert.assertEquals("true", value(lines, "fullscreen"));
    }

    @Test
    public void keepsTheUsersLineForTheDefault() throws Exception {
        List<String> lines = new ArrayList<>(FILE);
        PropertiesFile.set(lines, "volume-keys", null, "virtual");
        Assert.assertEquals("volume-keys = virtual", lines.get(8));
        Assert.assertEquals(FILE.size(), lines.size());
        PropertiesFile.set(lines, "fullscreen", null, "false");
        Assert.assertEquals(FILE.size(), lines.size());
    }

    @Test
    public void replacesSeveralLines() throws Exception {
        List<String> lines = new ArrayList<>(FILE);
        PropertiesFile.replace(lines, "extra-keys", Arrays.asList("extra-keys = [[\"A\"]]"));
        Assert.assertEquals("[[\"A\"]]", value(lines, "extra-keys"));
        Assert.assertEquals("volume-keys=volume", lines.get(4));
        Assert.assertEquals(FILE.size() - 4, lines.size());
    }

}
