package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ExtraKeysMacroTest {

    @Test
    public void stepsRoundTrip() {
        for (String macro : new String[]{"CTRL b (", "CTRL b S", "e x i t ENTER", "c l a u d e SPACE", "- -",
            "t m u x SPACE a ENTER", "CTRL ALT x", "SOMETHING_NEW a", "CTRL"})
            Assert.assertEquals(macro, ExtraKeysMacro.toMacro(ExtraKeysMacro.parse(macro)));
    }

    @Test
    public void textRoundTrip() {
        Assert.assertEquals("claude ", ExtraKeysMacro.toText("c l a u d e SPACE"));
        Assert.assertEquals("c l a u d e SPACE", ExtraKeysMacro.fromText("claude ", false));
        Assert.assertEquals("e x i t ENTER", ExtraKeysMacro.fromText("exit", true));
        Assert.assertEquals("exit", ExtraKeysMacro.toText("e x i t ENTER"));
        Assert.assertEquals("--", ExtraKeysMacro.toText("- -"));
        Assert.assertNull(ExtraKeysMacro.toText("CTRL b ("));
        Assert.assertNull(ExtraKeysMacro.toText("ENTER"));
    }

    @Test
    public void descriptions() {
        Assert.assertEquals("Ctrl+B, then (", ExtraKeysMacro.describe("", "CTRL b ("));
        Assert.assertEquals("Ctrl+B, then S", ExtraKeysMacro.describe("", "CTRL b S"));
        Assert.assertEquals("Types \"claude \"", ExtraKeysMacro.describe("", "c l a u d e SPACE"));
        Assert.assertEquals("Types \"exit\", then Enter", ExtraKeysMacro.describe("", "e x i t ENTER"));
        Assert.assertEquals("Page up", ExtraKeysMacro.describe("PGUP", ""));
        Assert.assertEquals("/", ExtraKeysMacro.describe("/", ""));
        Assert.assertEquals("^b (", ExtraKeysMacro.suggestLabel("CTRL b ("));
        Assert.assertEquals("claude", ExtraKeysMacro.suggestLabel("c l a u d e SPACE"));
    }

    private static List<List<String>> rows(String... rows) {
        List<List<String>> list = new ArrayList<>();
        for (String row : rows) list.add(new ArrayList<>(Arrays.asList(row.split(" "))));
        return list;
    }

    @Test
    public void moves() {
        List<List<String>> rows = rows("a b c", "d");
        Assert.assertArrayEquals(new int[]{0, 2}, ExtraKeysMacro.move(rows, 0, 0, 0, 2));
        Assert.assertEquals(rows("b c a", "d"), rows);
        Assert.assertArrayEquals(new int[]{1, 0}, ExtraKeysMacro.move(rows, 0, 1, 1, 0));
        Assert.assertEquals(rows("b a", "c d"), rows);
        Assert.assertArrayEquals(new int[]{2, 0}, ExtraKeysMacro.move(rows, 0, 0, 2, 0));
        Assert.assertEquals(rows("a", "c d", "b"), rows);
        // The emptied row goes away
        Assert.assertArrayEquals(new int[]{0, 2}, ExtraKeysMacro.move(rows, 0, 0, 1, 9));
        Assert.assertEquals(rows("c d a", "b"), rows);
    }

}
