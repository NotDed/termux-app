package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class SmoothnessLogTest {

    private static final long MS = 1_000_000L;

    @Test
    public void lateDependsOnTheScreen() {
        List<Long> gaps = Arrays.asList(7 * MS, 7 * MS, 16 * MS, 40 * MS);
        Assert.assertEquals(2, SmoothnessLog.late(gaps, 144));
        Assert.assertEquals(1, SmoothnessLog.late(gaps, 60));
        Assert.assertEquals(0, SmoothnessLog.late(Arrays.asList(16_700_000L, 16_600_000L), 60));
    }

    @Test
    public void summary() {
        Assert.assertEquals("Theme: ready 12 ms, 4 frames, 1 late (25%), worst 40 ms | wait 1, layout 2, draw 3, gpu 4",
            SmoothnessLog.line("Theme", 12, Arrays.asList(7 * MS, 7 * MS, 16 * MS, 40 * MS), 60, new long[]{MS, 2 * MS, 3 * MS, 4 * MS}));
    }

}
