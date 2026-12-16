package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;

public class RowOrderTest {

    @Test
    public void keepsASavedOrder() {
        Assert.assertEquals(Arrays.asList("sessions", "terminal", "extra", "menu"), RowOrder.parse("sessions,terminal,extra,menu"));
    }

    @Test
    public void alwaysHasEveryRowOnce() {
        Assert.assertEquals(RowOrder.DEFAULT, RowOrder.parse(null));
        Assert.assertEquals(RowOrder.DEFAULT, RowOrder.parse(""));
        Assert.assertEquals(RowOrder.DEFAULT, RowOrder.parse("nonsense,,"));
        Assert.assertEquals(Arrays.asList("extra", "terminal", "menu", "sessions"), RowOrder.parse("extra,extra,other,terminal"));
    }

}
