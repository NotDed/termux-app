package com.termux.app.terminal;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes what an extra key sends, for the editor. A macro is keys separated by spaces,
 * where CTRL, ALT, SHIFT and FN go with the next one, like {@code CTRL b (}.
 */
final class ExtraKeysMacro {

    /** Keys by section, with readable names. */
    static final Map<String, Map<String, String>> SECTIONS = new LinkedHashMap<>();
    private static final Map<String, String> NAMES = new LinkedHashMap<>();

    static {
        section("Common", "ESC", "Esc", "TAB", "Tab", "ENTER", "Enter", "SPACE", "Space",
            "BKSP", "Backspace", "DEL", "Delete", "INS", "Insert");
        section("Arrows and paging", "UP", "Up", "DOWN", "Down", "LEFT", "Left", "RIGHT", "Right",
            "HOME", "Home", "END", "End", "PGUP", "Page up", "PGDN", "Page down");
        section("Modifiers", "CTRL", "Ctrl", "ALT", "Alt", "SHIFT", "Shift", "FN", "Fn");
        section("Termux", "KEYBOARD", "Show or hide keyboard", "DRAWER", "Tools menu", "PASTE", "Paste");
        section("Function keys", "F1", "F1", "F2", "F2", "F3", "F3", "F4", "F4", "F5", "F5", "F6", "F6",
            "F7", "F7", "F8", "F8", "F9", "F9", "F10", "F10", "F11", "F11", "F12", "F12");
    }

    private static void section(String title, String... keysAndNames) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (int i = 0; i < keysAndNames.length; i += 2) keys.put(keysAndNames[i], keysAndNames[i + 1]);
        SECTIONS.put(title, keys);
        NAMES.putAll(keys);
    }

    private ExtraKeysMacro() {}

    /** One key of a macro, with the modifiers held down for it. */
    static final class Step {
        boolean ctrl;
        boolean alt;
        boolean shift;
        boolean fn;
        String key = "";

        /** Like Ctrl+B. */
        String describe() {
            StringBuilder text = new StringBuilder();
            if (ctrl) text.append("Ctrl+");
            if (alt) text.append("Alt+");
            if (shift) text.append("Shift+");
            if (fn) text.append("Fn+");
            if (key.isEmpty()) return text.append("…").toString();
            // Shortcuts are usually written in capitals, but alone the case is what gets typed
            return text.append(text.length() > 0 && key.length() == 1 ? key.toUpperCase(java.util.Locale.ROOT) : name(key)).toString();
        }
    }

    /** A key's readable name, or itself for characters and unknown keys. */
    static String name(String key) {
        String name = NAMES.get(key);
        return name != null ? name : key;
    }

    static List<Step> parse(String macro) {
        List<Step> steps = new ArrayList<>();
        Step step = new Step();
        boolean open = false;
        for (String token : macro.trim().split("\\s+")) {
            if (token.isEmpty()) continue;
            open = true;
            switch (token) {
                case "CTRL": step.ctrl = true; break;
                case "ALT": step.alt = true; break;
                case "SHIFT": step.shift = true; break;
                case "FN": step.fn = true; break;
                default:
                    step.key = token;
                    steps.add(step);
                    step = new Step();
                    open = false;
            }
        }
        // Modifiers with nothing after them
        if (open) steps.add(step);
        return steps;
    }

    static String toMacro(List<Step> steps) {
        List<String> tokens = new ArrayList<>();
        for (Step step : steps) {
            if (step.ctrl) tokens.add("CTRL");
            if (step.alt) tokens.add("ALT");
            if (step.shift) tokens.add("SHIFT");
            if (step.fn) tokens.add("FN");
            if (!step.key.isEmpty()) tokens.add(step.key);
        }
        return String.join(" ", tokens);
    }

    /** "git st" + enter becomes "g i t SPACE s t ENTER". */
    static String fromText(String text, boolean enter) {
        StringBuilder macro = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            if (macro.length() > 0) macro.append(' ');
            macro.append(codePoint == ' ' ? "SPACE" : new String(Character.toChars(codePoint)));
        }
        if (enter) macro.append(macro.length() > 0 ? " ENTER" : "ENTER");
        return macro.toString();
    }

    /** The text a macro types, if it only types characters (and maybe enter at the end), else null. */
    @Nullable
    static String toText(@Nullable String macro) {
        if (macro == null || macro.trim().isEmpty()) return null;
        String[] tokens = macro.trim().split("\\s+");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.equals("ENTER") && i == tokens.length - 1) break;
            if (token.equals("SPACE")) text.append(' ');
            else if (token.codePointCount(0, token.length()) == 1) text.append(token);
            else return null;
        }
        return text.length() == 0 ? null : text.toString();
    }

    static boolean endsWithEnter(String macro) {
        return macro.equals("ENTER") || macro.endsWith(" ENTER");
    }

    /** What a key does, in words. */
    static String describe(String key, String macro) {
        if (macro.isEmpty()) return name(key);
        String text = toText(macro);
        if (text != null) return "Types \"" + text + "\"" + (endsWithEnter(macro) ? ", then Enter" : "");
        List<String> steps = new ArrayList<>();
        for (Step step : parse(macro)) steps.add(step.describe());
        return String.join(", then ", steps);
    }

    /** A short label for a macro that has none. */
    static String suggestLabel(String macro) {
        String text = toText(macro);
        if (text == null) {
            StringBuilder label = new StringBuilder();
            for (Step step : parse(macro)) {
                if (label.length() > 0) label.append(' ');
                if (step.ctrl) label.append('^');
                if (step.alt) label.append("A-");
                if (step.shift) label.append("S-");
                label.append(step.key);
            }
            text = label.toString();
        }
        text = text.trim();
        return text.codePointCount(0, text.length()) <= 6 ? text : text.substring(0, text.offsetByCodePoints(0, 6)).trim();
    }

    /**
     * Move an item between rows, removing the row it leaves if that is then empty.
     *
     * @param toRow The row to move to, or the number of rows to make a new one at the end.
     * @param toIndex The position in that row, counted without the moved item.
     * @return Where the item ended up, as {row, index}.
     */
    static <T> int[] move(List<List<T>> rows, int fromRow, int fromIndex, int toRow, int toIndex) {
        T item = rows.get(fromRow).remove(fromIndex);
        if (toRow >= rows.size()) {
            toRow = rows.size();
            rows.add(new ArrayList<>());
        }
        int index = Math.max(0, Math.min(toIndex, rows.get(toRow).size()));
        rows.get(toRow).add(index, item);
        if (rows.get(fromRow).isEmpty()) {
            rows.remove(fromRow);
            if (fromRow < toRow) toRow--;
        }
        return new int[]{toRow, index};
    }

}
