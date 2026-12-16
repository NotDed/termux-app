package com.termux.app.terminal;

import android.animation.TimeInterpolator;

/** Times and curves of every animation of the panels and keys, so that all of them move alike. */
final class Motion {

    /** A panel coming up. */
    static final int OPEN_MS = 400;
    /** Going from one panel to another, and back. */
    static final int FORWARD_MS = 350;
    static final int BACK_MS = 300;
    static final int CLOSE_MS = 250;
    /** Something let go of, or whose size changed, taking its place. */
    static final int SETTLE_MS = 300;
    /** Keys and rows making room for a dragged one. */
    static final int MOVE_MS = 250;
    static final int FADE_MS = 200;

    /** For what arrives or changes: a soft start and a long landing. */
    static final TimeInterpolator STANDARD = bezier(0.3f, 0f, 0.1f, 1f);
    /** For what leaves the screen: a soft start, without slowing down at the end. */
    static final TimeInterpolator LEAVE = bezier(0.3f, 0f, 0.8f, 0.7f);

    private Motion() {}

    /** A curve from 0,0 to 1,1 with these control points, like Android's PathInterpolator. */
    static TimeInterpolator bezier(float x1, float y1, float x2, float y2) {
        return time -> {
            if (time <= 0) return 0;
            if (time >= 1) return 1;
            float low = 0, high = 1, t = time;
            for (int i = 0; i < 20; i++) {
                t = (low + high) / 2;
                if (at(t, x1, x2) < time) low = t;
                else high = t;
            }
            return at(t, y1, y2);
        };
    }

    private static float at(float t, float a, float b) {
        float rest = 1 - t;
        return 3 * rest * rest * t * a + 3 * rest * t * t * b + t * t * t;
    }

}
