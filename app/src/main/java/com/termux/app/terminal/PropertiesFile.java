package com.termux.app.terminal;

import androidx.annotation.Nullable;

import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Changes single options of {@code ~/.termux/termux.properties}, keeping every other line and
 * comment of the file as it is.
 */
final class PropertiesFile {

    /** Options the Settings add go below this line, so they can be taken out again without touching the user's own. */
    static final String MARKER = "### Added by Termux's Settings";

    private PropertiesFile() {}

    /** The file Termux reads. */
    static File current() {
        return !TermuxConstants.TERMUX_PROPERTIES_PRIMARY_FILE.isFile() && TermuxConstants.TERMUX_PROPERTIES_SECONDARY_FILE.isFile()
            ? TermuxConstants.TERMUX_PROPERTIES_SECONDARY_FILE : TermuxConstants.TERMUX_PROPERTIES_PRIMARY_FILE;
    }

    /** An option's value, or null if the file doesn't have it. */
    @Nullable
    static String read(File file, String key) {
        if (!file.isFile()) return null;
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (Exception e) {
            return null;
        }
        return properties.getProperty(key);
    }

    /**
     * Set an option.
     *
     * @param value The value, or null for the default one.
     * @param defaultValue What to write for the default if the user's own line has to stay.
     */
    static void set(File file, File backup, String key, @Nullable String value, String defaultValue) throws IOException {
        List<String> lines = readLines(file);
        set(lines, key, value, defaultValue);
        write(file, backup, lines);
    }

    static void set(List<String> lines, String key, @Nullable String value, String defaultValue) {
        int marker = lines.indexOf(MARKER);
        int[] entry = find(lines, key);
        boolean ours = marker >= 0 && entry != null && entry[0] > marker;
        if (value == null) {
            if (entry == null) return;
            if (ours) {
                lines.subList(entry[0], entry[1]).clear();
                return;
            }
            value = defaultValue;
        }
        if (entry == null && marker < 0) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) lines.add("");
            lines.add(MARKER);
        }
        replace(lines, key, Collections.singletonList(key + " = " + escape(value)));
    }

    /** Put {@code entry} in the place of an option's lines, or at the end if it has none. */
    static void replace(List<String> lines, String key, List<String> entry) {
        int[] at = find(lines, key);
        if (at == null) {
            lines.addAll(entry);
            return;
        }
        lines.subList(at[0], at[1]).clear();
        lines.addAll(at[0], entry);
    }

    /** The first line of an option and the one after its last, or null. The last one in the file counts, as when it is read. */
    @Nullable
    private static int[] find(List<String> lines, String key) {
        Pattern start = Pattern.compile("^\\s*" + Pattern.quote(key) + "(\\s*[=:].*|\\s+.*|\\s*)$");
        int[] found = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int end = i;
            // Comments don't continue on the next line, whatever they end with
            if (!line.trim().startsWith("#") && !line.trim().startsWith("!"))
                while (end < lines.size() - 1 && continues(lines.get(end))) end++;
            if (start.matcher(line).matches()) found = new int[]{i, end + 1};
            i = end;
        }
        return found;
    }

    static List<String> readLines(File file) throws IOException {
        return file.isFile() ? new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) : new ArrayList<>();
    }

    /** Write the whole file, after copying it to {@code backup} if that doesn't exist yet. */
    static void write(File file, File backup, List<String> lines) throws IOException {
        if (file.isFile() && !backup.exists()) Files.copy(file.toPath(), backup.toPath());
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        File temp = new File(file.getPath() + ".tmp");
        Files.write(temp.toPath(), lines, StandardCharsets.UTF_8);
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** A properties line continues on the next one when it ends with an odd number of backslashes. */
    private static boolean continues(String line) {
        int count = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) count++;
        return count % 2 == 1;
    }

    /** Escape backslashes for the properties format. Non-ASCII stays as is, the file is UTF-8. */
    static String escape(String value) {
        return value.replace("\\", "\\\\");
    }

}
