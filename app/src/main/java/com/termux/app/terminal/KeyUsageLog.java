package com.termux.app.terminal;

import android.content.Context;

import androidx.annotation.Nullable;

import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * A register of which extra keys and shortcut keys are used, one JSON line per press, kept outside
 * the app so updates and reinstalls don't lose it. Other apps can read it there, so it holds only
 * key labels: never typed text, the command of a custom key, or which session it was for.
 */
public final class KeyUsageLog {

    public static final String SOURCE_EXTRA = "extra";
    public static final String SOURCE_SHORTCUT = "shortcut";

    private static final File DIR = new File("/storage/emulated/0/Documents/Termux/key-usage");
    /** Used without the storage permission. Survives updates, but not uninstalling. */
    private static final File FALLBACK_DIR = new File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".local/share/termux-key-usage");
    private static final int FLUSH_SECONDS = 5;

    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor();
    /** Lines not written yet, by file name. Only used on the executor. */
    private static final Map<String, StringBuilder> PENDING = new LinkedHashMap<>();

    private KeyUsageLog() {}

    /** Record a tap on a key of the shortcut row. */
    static void shortcut(Context context, String key) {
        record(context, SOURCE_SHORTCUT, key, -1, -1, "tap", 1, null);
    }

    /**
     * Record a press.
     *
     * @param row The key's row from 0, or -1 if it has no position.
     * @param how tap, hold or swipe.
     * @param count How many times it was sent, more than 1 when held to repeat.
     * @param mods The modifier keys that were active, like {@code CTRL+ALT}, or {@code null}.
     */
    public static void record(Context context, String source, String key, int row, int col, String how, int count, @Nullable String mods) {
        if (!TabBarFeatures.isEnabled(context, TabBarFeatures.RECORD_KEY_USE)) return;
        long now = System.currentTimeMillis();
        EXECUTOR.execute(() -> {
            boolean first = PENDING.isEmpty();
            PENDING.computeIfAbsent(fileName(now), k -> new StringBuilder())
                .append(line(now, source, key, row, col, how, count, mods)).append('\n');
            if (first) EXECUTOR.schedule(KeyUsageLog::write, FLUSH_SECONDS, TimeUnit.SECONDS);
        });
    }

    /** Write what is pending now, when the app may be closed soon. */
    static void flush() {
        EXECUTOR.execute(KeyUsageLog::write);
    }

    private static void write() {
        for (Map.Entry<String, StringBuilder> entry : PENDING.entrySet()) {
            byte[] lines = entry.getValue().toString().getBytes(StandardCharsets.UTF_8);
            if (!append(DIR, entry.getKey(), lines)) append(FALLBACK_DIR, entry.getKey(), lines);
        }
        PENDING.clear();
    }

    private static boolean append(File dir, String name, byte[] lines) {
        dir.mkdirs();
        try (OutputStream out = new FileOutputStream(new File(dir, name), true)) {
            out.write(lines);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** One file a month, like 2026-12.jsonl. */
    static String fileName(long time) {
        return new SimpleDateFormat("yyyy-MM", Locale.ROOT).format(new Date(time)) + ".jsonl";
    }

    static String line(long time, String source, String key, int row, int col, String how, int count, @Nullable String mods) {
        List<String> fields = new ArrayList<>();
        fields.add("\"t\":" + quote(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).format(new Date(time))));
        fields.add("\"src\":" + quote(source));
        fields.add("\"key\":" + quote(key));
        if (row >= 0) {
            fields.add("\"row\":" + row);
            fields.add("\"col\":" + col);
        }
        fields.add("\"how\":" + quote(how));
        fields.add("\"n\":" + count);
        if (mods != null) fields.add("\"mods\":" + quote(mods));
        return "{" + String.join(",", fields) + "}";
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }

}
