package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

public class TabWidthTest {

    @Test
    public void fitsUpToFive() {
        Assert.assertEquals(1000, TermuxSessionsTabBarController.tabWidth(1000, 1));
        Assert.assertEquals(500, TermuxSessionsTabBarController.tabWidth(1000, 2));
        Assert.assertEquals(200, TermuxSessionsTabBarController.tabWidth(1000, 5));
        Assert.assertEquals(1000, TermuxSessionsTabBarController.tabWidth(1000, 0));
    }

    @Test
    public void thenShowsHalfOfTheNext() {
        Assert.assertEquals(200, TermuxSessionsTabBarController.tabWidth(1100, 6));
        Assert.assertEquals(200, TermuxSessionsTabBarController.tabWidth(1100, 20));
    }

}
