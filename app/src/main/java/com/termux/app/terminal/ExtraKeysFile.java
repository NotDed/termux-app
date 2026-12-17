package com.termux.app.terminal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes the {@code extra-keys} entry of {@code ~/.termux/termux.properties}, keeping
 * every other line and comment of the file as it is.
 */
final class ExtraKeysFile {

    static final String PROPERTY = "extra-keys";

    /** One extra key: a key name or a macro, with an optional label, swipe-up popup and long-press variants. */
    static final class Key {
        String key = "";
        String macro = "";
        String display = "";
        Key popup;
        /** Shown when the key is held. */
        List<Key> variants = new ArrayList<>();

        Key copy() {
            Key copy = new Key();
            copy.key = key;
            copy.macro = macro;
            copy.display = display;
            copy.popup = popup == null ? null : popup.copy();
            for (Key variant : variants) copy.variants.add(variant.copy());
            return copy;
        }

        boolean isMacro() {
            return !macro.isEmpty();
        }

        /** What the key shows: its label, else its key name or macro. */
        String label() {
            if (!display.isEmpty()) return display;
            return isMacro() ? macro : key;
        }

        Object toJson() throws Exception {
            if (!isMacro() && display.isEmpty() && popup == null && variants.isEmpty()) return key;
            JSONObject object = new JSONObject();
            if (isMacro()) object.put("macro", macro);
            else object.put("key", key);
            if (!display.isEmpty()) object.put("display", display);
            if (popup != null) object.put("popup", popup.toJson());
            if (!variants.isEmpty()) {
                JSONArray array = new JSONArray();
                for (Key variant : variants) array.put(variant.toJson());
                object.put("variants", array);
            }
            return object;
        }

        static Key fromJson(Object value) {
            Key key = new Key();
            if (value instanceof JSONObject) {
                JSONObject object = (JSONObject) value;
                key.key = object.optString("key", "");
                key.macro = object.optString("macro", "");
                key.display = object.optString("display", "");
                if (object.has("popup") && !object.isNull("popup")) key.popup = fromJson(object.opt("popup"));
                JSONArray variants = object.optJSONArray("variants");
                if (variants != null)
                    for (int i = 0; i < variants.length(); i++) key.variants.add(fromJson(variants.opt(i)));
            } else if (value != null) {
                key.key = String.valueOf(value);
            }
            return key;
        }
    }

    private ExtraKeysFile() {}

    // ---- Layout <-> JSON ----

    static List<List<Key>> parse(String json) throws Exception {
        JSONArray rows = new JSONArray(json);
        List<List<Key>> layout = new ArrayList<>();
        for (int r = 0; r < rows.length(); r++) {
            JSONArray row = rows.getJSONArray(r);
            List<Key> keys = new ArrayList<>();
            for (int k = 0; k < row.length(); k++) keys.add(Key.fromJson(row.get(k)));
            layout.add(keys);
        }
        return layout;
    }

    static String toJson(List<List<Key>> layout) throws Exception {
        StringBuilder builder = new StringBuilder("[");
        for (int r = 0; r < layout.size(); r++) {
            if (r > 0) builder.append(", ");
            builder.append(rowToJson(layout.get(r)));
        }
        return builder.append("]").toString();
    }

    private static String rowToJson(List<Key> row) throws Exception {
        JSONArray array = new JSONArray();
        for (Key key : row) array.put(key.toJson());
        return array.toString();
    }

    static List<List<Key>> copy(List<List<Key>> layout) {
        List<List<Key>> copy = new ArrayList<>();
        for (List<Key> row : layout) {
            List<Key> keys = new ArrayList<>();
            for (Key key : row) keys.add(key.copy());
            copy.add(keys);
        }
        return copy;
    }

    // ---- File ----

    /** The current extra-keys value from the file, or null if it has none. */
    static String read(File file) {
        return PropertiesFile.read(file, PROPERTY);
    }

    /**
     * Replace the extra-keys entry in {@code file} with {@code layout}, or append it. Everything else
     * in the file stays as it is. Copies the file to {@code backup} first if that doesn't exist yet.
     */
    static void write(File file, File backup, List<List<Key>> layout) throws Exception {
        List<String> lines = PropertiesFile.readLines(file);
        PropertiesFile.replace(lines, PROPERTY, formatEntry(layout));
        PropertiesFile.write(file, backup, lines);
    }

    /**
     * Backslash continuations, like a hand-written entry: a row of plain keys on one line, and a
     * row with macros or labels one key per line.
     */
    static List<String> formatEntry(List<List<Key>> layout) throws Exception {
        List<String> lines = new ArrayList<>();
        lines.add(PROPERTY + " = [ \\");
        for (int r = 0; r < layout.size(); r++) {
            List<Key> row = layout.get(r);
            String rowEnd = r < layout.size() - 1 ? "], \\" : "] \\";
            boolean simple = true;
            for (Key key : row) if (!(key.toJson() instanceof String)) simple = false;
            if (simple) {
                String json = PropertiesFile.escape(rowToJson(row));
                lines.add("  " + json.substring(0, json.length() - 1) + rowEnd);
                continue;
            }
            lines.add("  [ \\");
            for (int k = 0; k < row.size(); k++) {
                Object json = row.get(k).toJson();
                String text = json instanceof String ? JSONObject.quote((String) json) : json.toString();
                lines.add("    " + PropertiesFile.escape(text) + (k < row.size() - 1 ? ", \\" : " \\"));
            }
            lines.add("  " + rowEnd);
        }
        lines.add("]");
        return lines;
    }

}
