package com.termux.app.terminal;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.TimeZone;

public class KeyUsageLogTest {

    private static final long TIME = 1765861526000L; // 2025-12-16T05:05:26Z
    private TimeZone mZone;

    @Before
    public void setZone() {
        mZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT-05:00"));
    }

    @After
    public void restoreZone() {
        TimeZone.setDefault(mZone);
    }

    @Test
    public void lines() {
        Assert.assertEquals("{\"t\":\"2025-12-16T00:05:26-05:00\",\"src\":\"extra\",\"key\":\"CL\",\"row\":0,\"col\":6,\"how\":\"tap\",\"n\":1}",
            KeyUsageLog.line(TIME, "extra", "CL", 0, 6, "tap", 1, null));
        Assert.assertEquals("{\"t\":\"2025-12-16T00:05:26-05:00\",\"src\":\"extra\",\"key\":\"LEFT\",\"row\":2,\"col\":4,\"how\":\"hold\",\"n\":12,\"mods\":\"CTRL\"}",
            KeyUsageLog.line(TIME, "extra", "LEFT", 2, 4, "hold", 12, "CTRL"));
        Assert.assertEquals("{\"t\":\"2025-12-16T00:05:26-05:00\",\"src\":\"shortcut\",\"key\":\"ssh\",\"how\":\"tap\",\"n\":1}",
            KeyUsageLog.line(TIME, "shortcut", "ssh", -1, -1, "tap", 1, null));
    }

    @Test
    public void escapesLabels() {
        String line = KeyUsageLog.line(TIME, "extra", "\"\\\n◀", 0, 0, "tap", 1, null);
        Assert.assertTrue(line, line.contains("\"key\":\"\\\"\\\\\\u000a◀\""));
    }

    @Test
    public void monthlyFile() {
        Assert.assertEquals("2025-12.jsonl", KeyUsageLog.fileName(TIME));
    }

}
