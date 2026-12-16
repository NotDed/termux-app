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
    private static boolean sEnabled;

    private SmoothnessLog() {}

    static boolean isEnabled() {
        return sEnabled;
    }

    static void setEnabled(boolean enabled) {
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
        new Watch(activity, name == null || name.isEmpty() ? "☰" : name, startNs, window != null ? window : activity.getWindow()).start();
    }

    private static final class Watch implements Choreographer.FrameCallback, Window.OnFrameMetricsAvailableListener {
        private final Activity mActivity;
        private final String mName;
        private final long mStart;
        private final Window mWindow;
        private final List<Long> mGaps = new ArrayList<>();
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
            mWorst[0] = Math.max(mWorst[0], metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION));
            mWorst[1] = Math.max(mWorst[1], metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + metrics.getMetric(FrameMetrics.ANIMATION_DURATION));
            mWorst[2] = Math.max(mWorst[2], metrics.getMetric(FrameMetrics.DRAW_DURATION) + metrics.getMetric(FrameMetrics.SYNC_DURATION));
            mWorst[3] = Math.max(mWorst[3], metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) + metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION));
        }

        @Override
        public void doFrame(long time) {
            if (mFirst == 0) mFirst = time;
            else mGaps.add(time - mLast);
            mLast = time;
            if (time - mFirst < WATCH_NS) {
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            try {
                mWindow.removeOnFrameMetricsAvailableListener(this);
            } catch (Exception ignored) {}
            float rate = mActivity.getWindowManager().getDefaultDisplay().getRefreshRate();
            LINES.add(line(mName, (mFirst - mStart) / MS, mGaps, rate, mWorst));
            while (LINES.size() > MAX_LINES) LINES.remove(0);
            save(mActivity);
        }
    }

    /** Frames that came later than the screen could have shown them. */
    static int late(List<Long> gapsNs, float refreshRate) {
        double frame = 1_000_000_000.0 / refreshRate;
        int late = 0;
        for (long gap : gapsNs) if (gap > 1.5 * frame) late++;
        return late;
    }

    static String line(String name, double readyMs, List<Long> gapsNs, float refreshRate, long[] worstNs) {
        long worst = 0;
        for (long gap : gapsNs) worst = Math.max(worst, gap);
        int late = late(gapsNs, refreshRate);
        return String.format(Locale.ROOT, "%s: ready %.0f ms, %d frames, %d late (%d%%), worst %.0f ms | wait %.0f, layout %.0f, draw %.0f, gpu %.0f",
            name, readyMs, gapsNs.size(), late, gapsNs.isEmpty() ? 0 : Math.round(100f * late / gapsNs.size()), worst / MS,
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
