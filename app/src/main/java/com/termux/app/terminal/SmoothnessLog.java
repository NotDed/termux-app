package com.termux.app.terminal;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.FrameMetrics;
import android.view.Window;

import androidx.annotation.Nullable;

import com.termux.BuildConfig;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Measures how smoothly panels open, to find out what makes them slow on a device. Off unless
 * turned on in the Settings. Keeps only the panels' titles and times.
 */
final class SmoothnessLog {

    private static final File FILE = new File("/storage/emulated/0/Documents/Termux/smoothness.txt");
    private static final int MAX_LINES = 60;
    /** How long after opening is measured, a bit more than any animation takes. */
    private static final long WATCH_NS = 700_000_000L;
    private static final double MS = 1_000_000.0;

    private static final List<String> LINES = new ArrayList<>();
    private static final String KEY = "measure_smoothness";
    /** Panels opened since Termux started. */
    private static final java.util.Set<String> SEEN = new java.util.HashSet<>();
    private static boolean sEnabled;
    /** The panel that was opened last, until it starts moving. */
    @Nullable private static Watch sOpening;
    @Nullable private static Watch sWatching;

    private SmoothnessLog() {}

    static boolean isEnabled() {
        return sEnabled;
    }

    /** It stays on when Termux restarts, since opening a panel for the first time is what takes longest. */
    static void load(Context context) {
        sEnabled = TabBarFeatures.isEnabled(context, KEY, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        TabBarFeatures.prefs(context).edit().putBoolean(KEY, enabled).apply();
        sEnabled = enabled;
        if (enabled) LINES.clear();
    }

    /**
     * Measure a panel that is about to be built.
     *
     * @param window The panel's own window if it has one, to know what the time goes to.
     */
    static void watch(Context context, @Nullable String name, long startNs, @Nullable Window window) {
        if (!sEnabled || !(context instanceof Activity)) return;
        Activity activity = (Activity) context;
        // What the next panel needs isn't the fault of the one before
        if (sWatching != null) sWatching.finish();
        String title = name == null || name.isEmpty() ? "☰" : name;
        sOpening = new Watch(activity, SEEN.add(title) ? title + " (first)" : title, startNs, window != null ? window : activity.getWindow());
        sWatching = sOpening;
        sOpening.start();
    }

    /** The panel has its first frame ready, and starts moving. A delay before this is seen as waiting, and after it as stuttering. */
    static void moving() {
        if (sOpening != null) sOpening.mMoving = System.nanoTime();
        sOpening = null;
    }

    private static final class Watch implements Choreographer.FrameCallback, Window.OnFrameMetricsAvailableListener {
        private final Activity mActivity;
        private final String mName;
        private final long mStart;
        private final Window mWindow;
        private final List<Long> mGaps = new ArrayList<>();
        /** When it started moving, or 0 before that. */
        private long mMoving;
        private long mFirst;
        private long mLast;
        /** The slowest part of any frame: waiting for the main thread, layout, drawing, and the graphics chip. */
        private final long[] mWorst = new long[4];

        Watch(Activity activity, String name, long startNs, Window window) {
            mActivity = activity;
            mName = name;
            mStart = startNs;
            mWindow = window;
        }

        void start() {
            try {
                mWindow.addOnFrameMetricsAvailableListener(this, new Handler(Looper.getMainLooper()));
            } catch (Exception ignored) {}
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        public void onFrameMetricsAvailable(Window window, FrameMetrics metrics, int dropped) {
            // Frames from while it was being built
            if (mMoving == 0 || (Build.VERSION.SDK_INT >= 26 && metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) < mMoving)) return;
            mWorst[0] = Math.max(mWorst[0], metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION));
            mWorst[1] = Math.max(mWorst[1], metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + metrics.getMetric(FrameMetrics.ANIMATION_DURATION));
            mWorst[2] = Math.max(mWorst[2], metrics.getMetric(FrameMetrics.DRAW_DURATION) + metrics.getMetric(FrameMetrics.SYNC_DURATION));
            mWorst[3] = Math.max(mWorst[3], metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) + metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION));
        }

        @Override
        public void doFrame(long time) {
            if (sWatching != this) return;
            if (mFirst == 0) mFirst = time;
            // The frame it started in belongs to opening it
            else if (mMoving != 0 && mLast >= mMoving) mGaps.add(time - mLast);
            mLast = time;
            if (time - mFirst < WATCH_NS) {
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            finish();
        }

        void finish() {
            sWatching = null;
            try {
                mWindow.removeOnFrameMetricsAvailableListener(this);
            } catch (Exception ignored) {}
            LINES.add(line(mName, mMoving == 0 ? 0 : (mMoving - mStart) / MS, mGaps, mWorst));
            while (LINES.size() > MAX_LINES) LINES.remove(0);
            save(mActivity);
        }
    }

    /**
     * The usual time between frames. Screens change their rate while something moves, so what the
     * system says it is can't be relied on.
     */
    static long usualGap(List<Long> gapsNs) {
        if (gapsNs.isEmpty()) return 0;
        List<Long> sorted = new ArrayList<>(gapsNs);
        java.util.Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    /** Frames that came clearly later than usual. */
    static int late(List<Long> gapsNs) {
        double usual = usualGap(gapsNs);
        int late = 0;
        for (long gap : gapsNs) if (gap > 1.5 * usual) late++;
        return late;
    }

    static String line(String name, double opensMs, List<Long> gapsNs, long[] worstNs) {
        long worst = 0;
        for (long gap : gapsNs) worst = Math.max(worst, gap);
        long usual = usualGap(gapsNs);
        return String.format(Locale.ROOT, "%s: opens in %.0f ms, then %d frames at %.0f Hz, %d late, worst %.0f ms | wait %.0f, layout %.0f, draw %.0f, gpu %.0f",
            name, opensMs, gapsNs.size(), usual == 0 ? 0 : 1_000_000_000.0 / usual, late(gapsNs), worst / MS,
            worstNs[0] / MS, worstNs[1] / MS, worstNs[2] / MS, worstNs[3] / MS);
    }

    /** Everything measured since it was turned on. */
    static String report(Activity activity) {
        DisplayMetrics screen = activity.getResources().getDisplayMetrics();
        boolean debuggable = (activity.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        return String.format(Locale.ROOT, "%s %s, Android %s, %dx%d at %.0f Hz\nTermux %s%s\n\n", Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE,
            screen.widthPixels, screen.heightPixels, activity.getWindowManager().getDefaultDisplay().getRefreshRate(),
            BuildConfig.VERSION_NAME, debuggable ? ", not optimized" : "") + String.join("\n", LINES);
    }

    private static void save(Activity activity) {
        String report = report(activity);
        android.os.AsyncTask.SERIAL_EXECUTOR.execute(() -> {
            try {
                File dir = FILE.getParentFile();
                if (dir != null) dir.mkdirs();
                Files.write(FILE.toPath(), report.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                // Without the storage permission it can still be shared from the Settings
            }
        });
    }

}
