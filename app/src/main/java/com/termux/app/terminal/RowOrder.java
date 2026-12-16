package com.termux.app.terminal;

import android.view.View;
import android.view.ViewGroup;

import com.termux.R;
import com.termux.app.TermuxActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The order from top to bottom of the terminal and the bars: menu keys, extra keys and sessions. */
public final class RowOrder {

    static final String TERMINAL = "terminal";
    static final String MENU = "menu";
    static final String EXTRA_KEYS = "extra";
    static final String SESSIONS = "sessions";
    static final List<String> DEFAULT = Collections.unmodifiableList(Arrays.asList(TERMINAL, MENU, EXTRA_KEYS, SESSIONS));

    private static final String KEY = "row_order";

    private RowOrder() {}

    /** A saved order, with what is missing added where it is by default and what is unknown left out. */
    static List<String> parse(String saved) {
        List<String> order = new ArrayList<>();
        if (saved != null)
            for (String row : saved.split(",")) if (DEFAULT.contains(row) && !order.contains(row)) order.add(row);
        if (order.isEmpty()) return new ArrayList<>(DEFAULT);
        for (String row : DEFAULT) if (!order.contains(row)) order.add(row);
        return order;
    }

    private static List<String> read(TermuxActivity activity) {
        return parse(TabBarFeatures.prefs(activity).getString(KEY, null));
    }

    private static int viewId(String row) {
        switch (row) {
            case TERMINAL: return R.id.drawer_layout;
            case MENU: return R.id.terminal_sessions_tab_bar;
            case EXTRA_KEYS: return R.id.terminal_toolbar_view_pager;
            default: return R.id.terminal_sessions_bottom_bar;
        }
    }

    /**
     * Put the rows in the saved order. Only the bars are taken out and put back: the terminal's
     * view would lose the focus.
     */
    static void apply(TermuxActivity activity) {
        ViewGroup parent = activity.findViewById(R.id.activity_termux_root_relative_layout);
        List<View> views = new ArrayList<>();
        for (String row : read(activity)) views.add(activity.findViewById(viewId(row)));
        boolean changed = false;
        for (int i = 0; i < views.size(); i++) changed |= parent.getChildAt(i) != views.get(i);
        if (!changed) return;
        View terminal = activity.findViewById(viewId(TERMINAL));
        for (View view : views) if (view != terminal) parent.removeView(view);
        int at = 0;
        for (View view : views) {
            if (view != terminal) parent.addView(view, at);
            at++;
        }
    }

    // ---- Arranging them ----

    static void showPanel(TermuxActivity activity) {
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_rows));
        panel.setDim(0);
        // Without a row of their own the sessions are part of the menu keys
        boolean ownRow = TabBarFeatures.isEnabled(activity, TabBarFeatures.TABS_AT_BOTTOM);
        List<String> order = read(activity);
        if (!ownRow) order.remove(SESSIONS);

        ExtraKeysGrid[] grid = new ExtraKeysGrid[1];
        Runnable[] changed = new Runnable[1];
        grid[0] = new ExtraKeysGrid(activity, new ExtraKeysGrid.Listener() {
            @Override
            public void onTap(int row, int index) {}

            @Override
            public void onMove(int fromRow, int fromIndex, int toRow, int toIndex) {
                // Up and down, from a screen reader
                onRowMove(fromRow, Math.max(0, Math.min(order.size() - 1, toRow)));
            }

            @Override
            public void onRowMove(int fromRow, int toRow) {
                order.add(toRow, order.remove(fromRow));
                changed[0].run();
            }
        });
        Runnable render = () -> {
            List<List<ExtraKeysGrid.Cell>> rows = new ArrayList<>();
            for (String row : order) rows.add(Collections.singletonList(new ExtraKeysGrid.Cell(activity.getString(label(row, ownRow)), null)));
            grid[0].setRows(rows, false, -1, -1);
        };
        changed[0] = () -> {
            List<String> full = new ArrayList<>(order);
            if (!ownRow) full.add(full.indexOf(MENU) + 1, SESSIONS);
            TabBarFeatures.prefs(activity).edit().putString(KEY, String.join(",", full)).apply();
            apply(activity);
            render.run();
        };
        render.run();
        panel.addFooter(activity.getString(R.string.msg_rows_help));
        panel.addContent(grid[0]);
        panel.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_rows_reset), TabBarPopup.Button.TEXT, () -> {
                order.clear();
                order.addAll(DEFAULT);
                if (!ownRow) order.remove(SESSIONS);
                changed[0].run();
            }),
            new TabBarPopup.Button(activity.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, panel::cancel));
        panel.showModal(true, null);
    }

    private static int label(String row, boolean ownRow) {
        switch (row) {
            case TERMINAL: return R.string.row_terminal;
            case MENU: return ownRow ? R.string.row_menu : R.string.row_menu_and_sessions;
            case EXTRA_KEYS: return R.string.row_extra_keys;
            default: return R.string.row_sessions;
        }
    }

}
