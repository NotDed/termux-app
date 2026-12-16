package com.termux.app.terminal;

import android.animation.TimeInterpolator;

import org.junit.Assert;
import org.junit.Test;

public class MotionTest {

    @Test
    public void curvesAreSmooth() {
        for (TimeInterpolator curve : new TimeInterpolator[]{Motion.STANDARD, Motion.LEAVE}) {
            Assert.assertEquals(0, curve.getInterpolation(0), 0);
            Assert.assertEquals(1, curve.getInterpolation(1), 0);
            float last = 0;
            for (int i = 1; i <= 1000; i++) {
                float value = curve.getInterpolation(i / 1000f);
                Assert.assertTrue("goes back at " + i, value >= last - 1e-4f);
                Assert.assertTrue("jumps at " + i, value - last < 0.01f);
                last = value;
            }
            // Starting too fast is what feels rushed
            Assert.assertTrue(curve.getInterpolation(0.1f) < 0.1f);
            Assert.assertTrue(curve.getInterpolation(0.2f) < 0.35f);
        }
    }

}
