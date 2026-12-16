package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SmoothnessLogTest {

    private static final long MS = 1_000_000L;

    @Test
    public void lateDependsOnTheUsualRate() {
        // 120 Hz with one frame missed
        Assert.assertEquals(1, SmoothnessLog.late(Arrays.asList(8 * MS, 8 * MS, 9 * MS, 16 * MS, 8 * MS)));
        // 60 Hz
        Assert.assertEquals(0, SmoothnessLog.late(Arrays.asList(16 * MS, 17 * MS, 16 * MS)));
        Assert.assertEquals(0, SmoothnessLog.late(Collections.emptyList()));
    }

    @Test
    public void summary() {
        List<Long> gaps = Arrays.asList(10 * MS, 10 * MS, 10 * MS, 40 * MS);
        Assert.assertEquals("Theme: opens in 52 ms, then 4 frames at 100 Hz, 1 late, worst 40 ms | wait 1, layout 2, draw 3, gpu 4",
            SmoothnessLog.line("Theme", 52, gaps, new long[]{MS, 2 * MS, 3 * MS, 4 * MS}));
    }

}
