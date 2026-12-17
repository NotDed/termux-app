package com.termux.app.terminal;

import android.app.Dialog;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.settings.properties.TermuxPropertyConstants;
import com.termux.shared.terminal.io.extrakeys.ExtraKeyButton;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;
import com.termux.shared.view.KeyboardUtils;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * A full screen to edit the extra keys: drag them around, tap one to change it, or ask Claude.
 * Further screens, like choosing what a key does, slide in over it. Nothing is written until Save.
 */
final class ExtraKeysEditor {

    private static final int MAX_UNDO = 20;
    /** Combinations longer than this don't fit as steps in a row, and are edited as code. */
    private static final int MAX_STEPS = 8;

    private static final int MODE_KEY = 0;
    private static final int MODE_TEXT = 1;
    private static final int MODE_COMBINATION = 2;
    private static final int MODE_CODE = 3;

    private final TermuxActivity mActivity;
    private final File mFile;
    private final boolean mKeyboardWasOpen;
    /** The panel this was opened from, or null. */
    @Nullable private final TabBarPopup.Back mBack;

    private Dialog mDialog;
    private boolean mClosed;
    private FrameLayout mFrame;
    private final Deque<View> mPages = new ArrayDeque<>();
    private ExtraKeysGrid mGrid;
    private TabBarPopup mOptions;
    private View mUndoButton;

    private List<List<ExtraKeysFile.Key>> mLayout;
    private String mSavedJson;
    private final Deque<List<List<ExtraKeysFile.Key>>> mUndo = new ArrayDeque<>();
    /** The selected key, or the whole row with index -1, or nothing with row -1. */
    private int mRow = -1;
    private int mIndex = -1;
    /** The result of the last action, shown until the next one. */
    @Nullable private String mMessage;
    private TabBarPopup.Kind mMessageKind = TabBarPopup.Kind.INFO;

    static void show(TermuxActivity activity) {
        new ExtraKeysEditor(activity).open();
    }

    private ExtraKeysEditor(TermuxActivity activity) {
        mActivity = activity;
        mKeyboardWasOpen = TabBarPopup.takeKeyboard();
        mBack = TabBarPopup.takeBack();
        mFile = PropertiesFile.current();

        String current = ExtraKeysFile.read(mFile);
        try {
            mLayout = ExtraKeysFile.parse(current != null ? current : TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS);
        } catch (Exception e) {
            mLayout = new ArrayList<>();
            try {
                mLayout = ExtraKeysFile.parse(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS);
            } catch (Exception ignored) {}
        }
        mSavedJson = toJson(mLayout);
    }

    // ---- The window and its pages ----

    private void open() {
        KeyboardUtils.hideSoftKeyboard(mActivity, mActivity.getWindow().getDecorView());
        TabBarPopup.sOverAnotherScreen = true;
        mFrame = new FrameLayout(mActivity);
        mFrame.setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);
        TabBarPopup.padForSystem(mFrame);

        mDialog = new Dialog(mActivity, R.style.TabBarSheetDialog) {
            @Override
            public void onBackPressed() {
                back();
            }
        };
        mDialog.setContentView(mFrame);
        Window window = mDialog.getWindow();
        if (window != null) {
            TabBarPopup.coverScreen(window);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        addMainPage();
        try {
            mDialog.show();
        } catch (Exception e) {
            TabBarPopup.sOverAnotherScreen = false;
            TabBarPopup.giveKeyboard(mActivity, mKeyboardWasOpen);
            return;
        }
        mFrame.setTranslationY(mActivity.getResources().getDisplayMetrics().heightPixels);
        mFrame.animate().translationY(0).setDuration(Motion.OPEN_MS).setInterpolator(Motion.STANDARD);
    }

    /** Add a page with a title bar over the others. {@code actions} go at the end of the bar. */
    private void addPage(String title, View content, View... actions) {
        LinearLayout page = new LinearLayout(mActivity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);
        page.setClickable(true);

        LinearLayout bar = new LinearLayout(mActivity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(12), dp(4));
        bar.addView(iconButton(R.drawable.ic_tb_back, R.string.action_back, this::back), new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView titleView = new TextView(mActivity);
        titleView.setText(title);
        titleView.setTextColor(ExtraKeysStyle.KEY_TEXT_COLOR);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        for (View action : actions) bar.addView(action);
        page.addView(bar);

        ScrollView scroll = new ScrollView(mActivity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        boolean first = mPages.isEmpty();
        mPages.push(page);
        mFrame.addView(page);
        if (first) return;
        page.setTranslationX(mFrame.getWidth());
        page.animate().translationX(0).setDuration(Motion.FORWARD_MS).setInterpolator(Motion.STANDARD);
    }

    private void closePage() {
        if (mPages.size() < 2) return;
        View page = mPages.pop();
        KeyboardUtils.hideSoftKeyboard(mActivity, page);
        page.animate().translationX(mFrame.getWidth()).setDuration(Motion.BACK_MS).setInterpolator(Motion.STANDARD).withEndAction(() -> mFrame.removeView(page));
    }

    private void back() {
        if (mPages.size() > 1) closePage();
        else if (!hasChanges()) close(true);
        else confirmLeaving();
    }

    private boolean hasChanges() {
        String json = toJson(mLayout);
        return json != null && !json.equals(mSavedJson);
    }

    private void confirmLeaving() {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_extra_keys_unsaved));
        panel.addText(mActivity.getString(R.string.msg_extra_keys_unsaved));
        panel.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_discard), TabBarPopup.Button.TEXT, () -> {
                panel.dismiss();
                close(true);
            }),
            new TabBarPopup.Button(mActivity.getString(R.string.action_save), TabBarPopup.Button.PRIMARY, () -> {
                panel.dismiss();
                save();
            }));
        panel.showModal(true, null);
    }

    private void close(boolean goBack) {
        if (mClosed) return;
        mClosed = true;
        TabBarPopup.sOverAnotherScreen = false;
        TabBarPopup.giveKeyboard(mActivity, mKeyboardWasOpen);
        if (mDialog.getWindow() != null)
            mDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        // Shown under this screen, which then uncovers it
        if (goBack && mBack != null) TabBarPopup.goBack(mBack);
        mFrame.animate().translationY(mFrame.getHeight()).setDuration(Motion.CLOSE_MS).setInterpolator(Motion.LEAVE).withEndAction(() -> {
            try {
                mDialog.dismiss();
            } catch (Exception ignored) {}
        });
    }

    private void save() {
        String json = toJson(mLayout);
        if (json == null || mActivity.parseExtraKeys(json) == null) {
            showMessage(TabBarPopup.Kind.ERROR, mActivity.getString(R.string.msg_extra_keys_invalid));
            return;
        }
        try {
            ExtraKeysFile.write(mFile, new File(mFile.getPath() + ".before-editor"), mLayout);
        } catch (Exception e) {
            showMessage(TabBarPopup.Kind.ERROR, mActivity.getString(R.string.msg_extra_keys_save_failed, e.getClass().getSimpleName()));
            return;
        }
        close(false);
        mActivity.reloadStyling();
    }

    // ---- Changes and undo ----

    private interface Change {
        /** Change the layout, and return what to select after as {row, index}, or null for nothing. */
        @Nullable int[] apply(List<List<ExtraKeysFile.Key>> layout);
    }

    /** Apply a change to a copy of the draft; keep it only if Termux can read the result. */
    private void change(Change change) {
        List<List<ExtraKeysFile.Key>> next = ExtraKeysFile.copy(mLayout);
        int[] selection = change.apply(next);
        setLayout(next, selection);
    }

    private boolean setLayout(List<List<ExtraKeysFile.Key>> next, @Nullable int[] selection) {
        String json = toJson(next);
        if (json == null || mActivity.parseExtraKeys(json) == null) {
            showMessage(TabBarPopup.Kind.ERROR, mActivity.getString(R.string.msg_extra_keys_invalid));
            return false;
        }
        mUndo.push(mLayout);
        while (mUndo.size() > MAX_UNDO) mUndo.removeLast();
        mLayout = next;
        mMessage = null;
        select(selection == null ? -1 : selection[0], selection == null ? -1 : selection[1]);
        return true;
    }

    private void undo() {
        if (mUndo.isEmpty()) return;
        mLayout = mUndo.pop();
        mMessage = null;
        select(-1, -1);
    }

    private void select(int row, int index) {
        mRow = row;
        mIndex = index;
        render();
    }

    private void showMessage(TabBarPopup.Kind kind, String message) {
        mMessage = message;
        mMessageKind = kind;
        render();
    }

    private static String toJson(List<List<ExtraKeysFile.Key>> layout) {
        try {
            return ExtraKeysFile.toJson(layout);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- The main page ----

    private void addMainPage() {
        mGrid = new ExtraKeysGrid(mActivity, true, new ExtraKeysGrid.Listener() {
            @Override
            public void onTap(int row, int index) {
                mMessage = null;
                if (row == mRow && index == mIndex) select(-1, -1);
                else select(row, index);
            }

            @Override
            public void onMove(int fromRow, int fromIndex, int toRow, int toIndex) {
                change(layout -> ExtraKeysMacro.move(layout, fromRow, fromIndex, toRow, toIndex));
            }

            @Override
            public void onRowTap(int row) {
                onTap(row, -1);
            }

            @Override
            public void onRowMove(int fromRow, int toRow) {
                change(layout -> {
                    layout.add(toRow, layout.remove(fromRow));
                    return new int[]{toRow, -1};
                });
            }
        });
        mOptions = new TabBarPopup(mActivity, null);

        LinearLayout content = new LinearLayout(mActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gridParams.setMargins(dp(4), dp(8), dp(4), dp(4));
        content.addView(mGrid, gridParams);
        content.setClipChildren(false);
        content.addView(mOptions.content());

        mUndoButton = iconButton(R.drawable.ic_tb_undo, R.string.action_undo, this::undo);
        mUndoButton.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView save = new TextView(mActivity);
        save.setText(R.string.action_save);
        save.setTextColor(ExtraKeysStyle.ON_ACCENT_TEXT_COLOR);
        save.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        save.setTypeface(null, android.graphics.Typeface.BOLD);
        save.setGravity(Gravity.CENTER);
        save.setPadding(dp(18), 0, dp(18), 0);
        save.setBackground(TabBarPopup.pill(ExtraKeysStyle.ACCENT_COLOR, dp(20), ExtraKeysStyle.ON_ACCENT_TEXT_COLOR));
        save.setOnClickListener(v -> save());
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        saveParams.leftMargin = dp(4);
        save.setLayoutParams(saveParams);

        addPage(mActivity.getString(R.string.title_extra_keys_editor), content, mUndoButton, save);
        render();
    }

    /** Show the draft's keys as they will look, and the options for what is selected. */
    private void render() {
        ExtraKeyButton[][] buttons = mActivity.parseExtraKeys(toJson(mLayout));
        List<List<ExtraKeysGrid.Cell>> cells = new ArrayList<>();
        for (int r = 0; r < mLayout.size(); r++) {
            List<ExtraKeysGrid.Cell> row = new ArrayList<>();
            for (int k = 0; k < mLayout.get(r).size(); k++) {
                ExtraKeyButton button = buttons == null ? null : buttons[r][k];
                ExtraKeysGrid.Cell cell = button == null ? new ExtraKeysGrid.Cell(mLayout.get(r).get(k).label(), null)
                    : new ExtraKeysGrid.Cell(button.getDisplay(), button.getPopup() == null ? null : button.getPopup().getDisplay());
                row.add(cell.withVariants(!mLayout.get(r).get(k).variants.isEmpty()));
            }
            cells.add(row);
        }
        mGrid.setRows(cells, mActivity.getProperties().shouldExtraKeysTextBeAllCaps(), mRow, mIndex);
        mUndoButton.setAlpha(mUndo.isEmpty() ? 0.35f : 1f);
        mUndoButton.setEnabled(!mUndo.isEmpty());

        mOptions.clearRows();
        List<String> actions = new ArrayList<>(Arrays.asList(mActivity.getString(R.string.action_extra_keys_add_key),
            mActivity.getString(R.string.action_extra_keys_add_row)));
        if (ClaudeAiPanels.isEnabled(mActivity)) actions.add(mActivity.getString(R.string.tile_ask_ai));
        mOptions.addChoices(actions, actions.size(), i -> false, i -> {
            if (i == 0) addKey(false);
            else if (i == 1) addKey(true);
            else showAskPage();
        });
        if (mMessage != null) mOptions.addMessage(mMessageKind, mMessage, null, null);
        if (mRow >= 0 && mIndex >= 0) addKeyOptions(cells.get(mRow).get(mIndex).label);
        else if (mRow >= 0) addRowOptions();
        else mOptions.addFooter(mActivity.getString(R.string.msg_extra_keys_help));
    }

    private void addKeyOptions(String shownLabel) {
        final int row = mRow, index = mIndex;
        ExtraKeysFile.Key key = mLayout.get(row).get(index);
        mOptions.addHeader(mActivity.getString(R.string.label_extra_keys_selected, shownLabel));
        mOptions.addLinkRow(R.drawable.ic_tb_keyboard, mActivity.getString(R.string.label_extra_keys_does),
            ExtraKeysMacro.describe(key.key, key.macro), () ->
                showActionPage(mActivity.getString(R.string.label_extra_keys_does), key.copy(), null, edited -> setKey(row, index, edited)));
        mOptions.addLinkRow(R.drawable.ic_tb_edit, mActivity.getString(R.string.label_extra_keys_label),
            key.display.isEmpty() ? mActivity.getString(R.string.msg_extra_keys_label_auto, shownLabel) : key.display, () -> showLabelPage(row, index));
        mOptions.addLinkRow(R.drawable.ic_tb_share, mActivity.getString(R.string.label_extra_keys_popup),
            key.popup == null ? mActivity.getString(R.string.msg_extra_keys_no_popup) : ExtraKeysMacro.describe(key.popup.key, key.popup.macro), () -> {
                Runnable remove = key.popup == null ? null : () -> {
                    ExtraKeysFile.Key edited = key.copy();
                    edited.popup = null;
                    setKey(row, index, edited);
                };
                showActionPage(mActivity.getString(R.string.title_extra_keys_popup), key.popup == null ? new ExtraKeysFile.Key() : key.popup.copy(), remove, popup -> {
                    ExtraKeysFile.Key edited = key.copy();
                    edited.popup = popup;
                    setKey(row, index, edited);
                });
            });
        mOptions.addLinkRow(R.drawable.ic_tb_extra_keys, mActivity.getString(R.string.label_extra_keys_variants),
            describeVariants(key), () -> showVariantsPage(row, index));
        mOptions.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_duplicate), TabBarPopup.Button.TEXT, () -> change(layout -> {
                layout.get(row).add(index + 1, key.copy());
                return new int[]{row, index + 1};
            })),
            new TabBarPopup.Button(mActivity.getString(R.string.action_delete), TabBarPopup.Button.DANGER, () -> change(layout -> {
                layout.get(row).remove(index);
                if (layout.get(row).isEmpty()) layout.remove(row);
                return null;
            })));
    }

    private void addRowOptions() {
        final int row = mRow;
        mOptions.addHeader(mActivity.getString(R.string.label_extra_keys_row, row + 1));
        mOptions.addFooter(mActivity.getString(R.string.msg_extra_keys_row_help));
        mOptions.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_delete_row), TabBarPopup.Button.DANGER, () -> change(layout -> {
            layout.remove(row);
            return null;
        })));
    }

    private String describeVariants(ExtraKeysFile.Key key) {
        if (key.variants.isEmpty()) return mActivity.getString(R.string.msg_extra_keys_no_popup);
        StringBuilder labels = new StringBuilder();
        for (ExtraKeysFile.Key variant : key.variants) labels.append(' ').append(variant.label());
        return key.variants.size() + ":" + labels;
    }

    /** The keys shown when this one is held: drag to reorder, tap to change or remove, or add one. */
    private void showVariantsPage(int row, int index) {
        TabBarPopup page = new TabBarPopup(mActivity, null);
        ExtraKeysFile.Key working = mLayout.get(row).get(index).copy();
        int[] selected = {working.variants.isEmpty() ? -1 : 0};
        Runnable[] render = new Runnable[1];
        Runnable apply = () -> {
            setKey(row, index, working.copy());
            render[0].run();
        };
        render[0] = () -> {
            page.clearRows();
            page.addFooter(mActivity.getString(R.string.msg_extra_keys_variants_help));
            if (!working.variants.isEmpty()) {
                selected[0] = Math.max(0, Math.min(selected[0], working.variants.size() - 1));
                ExtraKeysGrid grid = new ExtraKeysGrid(mActivity, false, new ExtraKeysGrid.Listener() {
                    @Override
                    public void onTap(int r, int i) {
                        selected[0] = i;
                        render[0].run();
                    }

                    @Override
                    public void onMove(int fromRow, int fromIndex, int toRow, int toIndex) {
                        working.variants.add(toIndex, working.variants.remove(fromIndex));
                        selected[0] = toIndex;
                        apply.run();
                    }
                });
                List<ExtraKeysGrid.Cell> cells = new ArrayList<>();
                for (ExtraKeysFile.Key variant : working.variants) cells.add(new ExtraKeysGrid.Cell(variant.label(), null));
                grid.setRows(Collections.singletonList(cells), mActivity.getProperties().shouldExtraKeysTextBeAllCaps(), 0, selected[0]);
                page.addContent(grid);
                final int chosen = selected[0];
                page.addButtons(
                    new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_remove_variant), TabBarPopup.Button.DANGER, () -> {
                        working.variants.remove(chosen);
                        apply.run();
                    }),
                    new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_change_variant), TabBarPopup.Button.TEXT, () ->
                        showActionPage(mActivity.getString(R.string.title_extra_keys_variant), working.variants.get(chosen).copy(), null, edited -> {
                            working.variants.set(chosen, edited);
                            apply.run();
                        })));
            }
            if (working.variants.size() < ExtraKeyButton.MAX_VARIANTS) {
                page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_add_variant), TabBarPopup.Button.PRIMARY, () ->
                    showActionPage(mActivity.getString(R.string.title_extra_keys_variant), new ExtraKeysFile.Key(), null, added -> {
                        working.variants.add(added);
                        selected[0] = working.variants.size() - 1;
                        apply.run();
                    })));
            }
        };
        addPage(mActivity.getString(R.string.label_extra_keys_variants), page.content());
        render[0].run();
    }

    private void setKey(int row, int index, ExtraKeysFile.Key key) {
        change(layout -> {
            layout.get(row).set(index, key);
            return new int[]{row, index};
        });
    }

    /** Choose what a new key does, then add it after the selected one, or in a row of its own. */
    private void addKey(boolean newRow) {
        showActionPage(mActivity.getString(R.string.title_extra_keys_new), new ExtraKeysFile.Key(), null, key -> change(layout -> {
            if (newRow || layout.isEmpty()) {
                layout.add(new ArrayList<>(Collections.singletonList(key)));
                return new int[]{layout.size() - 1, 0};
            }
            int row = mRow >= 0 ? mRow : layout.size() - 1;
            int index = mRow >= 0 && mIndex >= 0 ? mIndex + 1 : layout.get(row).size();
            layout.get(row).add(index, key);
            return new int[]{row, index};
        }));
    }

    private void showLabelPage(int row, int index) {
        ExtraKeysFile.Key key = mLayout.get(row).get(index).copy();
        TabBarPopup page = new TabBarPopup(mActivity, null);
        EditText[] input = new EditText[1];
        Runnable done = () -> {
            key.display = input[0].getText().toString().trim();
            closePage();
            setKey(row, index, key);
        };
        input[0] = page.addInput(mActivity.getString(R.string.msg_extra_keys_hint_label), key.display, false, done);
        page.addFooter(mActivity.getString(R.string.msg_extra_keys_label_help));
        page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, done));
        addPage(mActivity.getString(R.string.label_extra_keys_label), page.content());
        focus(input[0]);
    }

    // ---- Choosing what a key does ----

    private interface OnKey {
        void done(ExtraKeysFile.Key key);
    }

    /** The state of the page that chooses what a key does. */
    private final class ActionPage {
        final TabBarPopup page = new TabBarPopup(mActivity, null);
        final ExtraKeysFile.Key key;
        final OnKey onDone;
        @Nullable final Runnable onRemove;
        /** The label follows what the key does until the user sets one. */
        final boolean autoLabel;
        int mode;
        List<ExtraKeysMacro.Step> steps;
        int step;

        ActionPage(ExtraKeysFile.Key key, @Nullable Runnable onRemove, OnKey onDone) {
            this.key = key;
            this.onRemove = onRemove;
            this.onDone = onDone;
            autoLabel = key.display.isEmpty() || (key.isMacro() && key.display.equals(ExtraKeysMacro.suggestLabel(key.macro)));
            steps = ExtraKeysMacro.parse(key.macro);
            mode = !key.isMacro() ? MODE_KEY : ExtraKeysMacro.toText(key.macro) != null ? MODE_TEXT
                : steps.size() > MAX_STEPS ? MODE_CODE : MODE_COMBINATION;
        }

        void setKey(String name) {
            key.key = name;
            key.macro = "";
            finish("");
        }

        void setMacro(String macro) {
            key.key = "";
            key.macro = macro;
            finish(ExtraKeysMacro.suggestLabel(macro));
        }

        private void finish(String label) {
            if (autoLabel) key.display = label;
            closePage();
            onDone.done(key);
        }

        void render() {
            page.clearRows();
            page.addSegments(new String[]{mActivity.getString(R.string.label_extra_keys_mode_key),
                mActivity.getString(R.string.label_extra_keys_mode_text), mActivity.getString(R.string.label_extra_keys_mode_combination)},
                Math.min(mode, MODE_COMBINATION), selected -> {
                    mode = selected;
                    render();
                });
            if (mode == MODE_KEY) renderKeys();
            else if (mode == MODE_TEXT) renderText();
            else if (mode == MODE_COMBINATION) renderCombination();
            else renderCode();
            if (onRemove != null) {
                page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_remove_popup), TabBarPopup.Button.DANGER, () -> {
                    closePage();
                    onRemove.run();
                }));
            }
        }

        private void renderKeys() {
            for (Map.Entry<String, Map<String, String>> section : ExtraKeysMacro.SECTIONS.entrySet()) {
                page.addHeader(section.getKey());
                addKeyChoices(section.getValue(), key.key, this::setKey);
            }
            page.addHeader(mActivity.getString(R.string.label_extra_keys_symbol));
            EditText[] input = new EditText[1];
            Runnable use = () -> {
                String symbol = input[0].getText().toString().trim();
                if (symbol.isEmpty()) input[0].setError(mActivity.getString(R.string.msg_extra_keys_empty));
                else setKey(symbol);
            };
            boolean isSymbol = !key.key.isEmpty() && ExtraKeysMacro.name(key.key).equals(key.key) && !key.key.matches("F\\d+");
            input[0] = page.addInput(mActivity.getString(R.string.msg_extra_keys_hint_symbol), isSymbol ? key.key : null, false, use);
            page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_use_symbol), TabBarPopup.Button.PRIMARY, use));
        }

        private void addKeyChoices(Map<String, String> keys, String current, java.util.function.Consumer<String> onPick) {
            List<String> names = new ArrayList<>(keys.keySet());
            List<String> labels = new ArrayList<>(keys.values());
            int longest = 0;
            for (String label : labels) longest = Math.max(longest, label.length());
            page.addChoices(labels, longest > 12 ? 2 : longest > 3 ? 4 : 6, i -> names.get(i).equals(current), i -> onPick.accept(names.get(i)));
        }

        private void renderText() {
            String text = ExtraKeysMacro.toText(key.macro);
            boolean[] enter = {text != null && ExtraKeysMacro.endsWithEnter(key.macro)};
            EditText[] input = new EditText[1];
            Runnable done = () -> {
                String value = input[0].getText().toString();
                if (value.isEmpty()) input[0].setError(mActivity.getString(R.string.msg_extra_keys_empty));
                else setMacro(ExtraKeysMacro.fromText(value, enter[0]));
            };
            input[0] = page.addInput(mActivity.getString(R.string.msg_extra_keys_hint_text), text, false, done);
            page.addCheckRow(mActivity.getString(R.string.label_extra_keys_press_enter), mActivity.getString(R.string.msg_extra_keys_press_enter),
                enter[0], checked -> enter[0] = checked);
            page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, done));
            focus(input[0]);
        }

        private void renderCombination() {
            if (steps.isEmpty()) {
                ExtraKeysMacro.Step first = new ExtraKeysMacro.Step();
                first.ctrl = true;
                steps.add(first);
            }
            step = Math.max(0, Math.min(step, steps.size() - 1));
            ExtraKeysMacro.Step current = steps.get(step);

            page.addFooter(mActivity.getString(R.string.msg_extra_keys_steps_help));
            ExtraKeysGrid grid = new ExtraKeysGrid(mActivity, false, new ExtraKeysGrid.Listener() {
                @Override
                public void onTap(int row, int index) {
                    step = index;
                    render();
                }

                @Override
                public void onMove(int fromRow, int fromIndex, int toRow, int toIndex) {
                    steps.add(toIndex, steps.remove(fromIndex));
                    step = toIndex;
                    render();
                }
            });
            showSteps(grid);
            page.addContent(grid);

            List<TabBarPopup.Button> stepButtons = new ArrayList<>();
            if (steps.size() > 1) {
                stepButtons.add(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_remove_step), TabBarPopup.Button.TEXT, () -> {
                    steps.remove(step);
                    render();
                }));
            }
            if (steps.size() < MAX_STEPS) {
                stepButtons.add(new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_add_step), TabBarPopup.Button.TEXT, () -> {
                    steps.add(step + 1, new ExtraKeysMacro.Step());
                    step++;
                    render();
                }));
            }
            page.addButtons(stepButtons.toArray(new TabBarPopup.Button[0]));

            page.addHeader(mActivity.getString(R.string.label_extra_keys_step, step + 1));
            page.addChoices(Arrays.asList("Ctrl", "Alt", "Shift"), 3, i -> i == 0 ? current.ctrl : i == 1 ? current.alt : current.shift, i -> {
                if (i == 0) current.ctrl = !current.ctrl;
                else if (i == 1) current.alt = !current.alt;
                else current.shift = !current.shift;
                render();
            });
            boolean isNamed = !ExtraKeysMacro.name(current.key).equals(current.key);
            EditText symbol = page.addInput(mActivity.getString(R.string.msg_extra_keys_hint_step), isNamed ? null : current.key, false, null);
            symbol.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {}

                @Override
                public void afterTextChanged(Editable value) {
                    // Spaces separate the keys of a macro, so they can't be part of one
                    current.key = value.toString().replaceAll("\\s+", "");
                    showSteps(grid);
                }
            });
            for (String section : new String[]{"Common", "Arrows and paging"})
                addKeyChoices(ExtraKeysMacro.SECTIONS.get(section), current.key, name -> {
                    current.key = name;
                    render();
                });

            page.addButtons(
                new TabBarPopup.Button(mActivity.getString(R.string.action_extra_keys_code), TabBarPopup.Button.TEXT, () -> {
                    key.macro = ExtraKeysMacro.toMacro(steps);
                    mode = MODE_CODE;
                    render();
                }),
                new TabBarPopup.Button(mActivity.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, () -> {
                    for (ExtraKeysMacro.Step each : steps) {
                        if (!each.key.isEmpty()) continue;
                        step = steps.indexOf(each);
                        render();
                        page.addMessage(TabBarPopup.Kind.WARN, mActivity.getString(R.string.msg_extra_keys_step_empty, step + 1), null, null);
                        return;
                    }
                    setMacro(ExtraKeysMacro.toMacro(steps));
                }));
        }

        private void showSteps(ExtraKeysGrid grid) {
            List<ExtraKeysGrid.Cell> cells = new ArrayList<>();
            for (ExtraKeysMacro.Step each : steps) cells.add(new ExtraKeysGrid.Cell(each.describe(), null));
            grid.setRows(Collections.singletonList(cells), false, 0, step);
        }

        private void renderCode() {
            EditText[] input = new EditText[1];
            Runnable done = () -> {
                String macro = input[0].getText().toString().trim().replaceAll("\\s+", " ");
                if (macro.isEmpty()) input[0].setError(mActivity.getString(R.string.msg_extra_keys_empty));
                else setMacro(macro);
            };
            input[0] = page.addInput(mActivity.getString(R.string.msg_extra_keys_hint_macro), key.macro, false, done);
            page.addFooter(mActivity.getString(R.string.msg_extra_keys_macro_help));
            page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, done));
        }
    }

    private void showActionPage(String title, ExtraKeysFile.Key key, @Nullable Runnable onRemove, OnKey onDone) {
        ActionPage action = new ActionPage(key, onRemove, onDone);
        addPage(title, action.page.content());
        action.render();
    }

    // ---- Claude ----

    private void showAskPage() {
        TabBarPopup page = new TabBarPopup(mActivity, null);
        addPage(mActivity.getString(R.string.title_extra_keys_claude), page.content());
        renderAskPage(page, null, null);
    }

    private void renderAskPage(TabBarPopup page, @Nullable String request, @Nullable String error) {
        page.clearRows();
        EditText[] input = new EditText[1];
        Runnable ask = () -> {
            String wanted = input[0].getText().toString().trim();
            if (wanted.isEmpty()) return;
            if (!ClaudeApiKeyStore.hasKey(mActivity)) {
                ClaudeAiPanels.showKeyEditor(mActivity, null);
                return;
            }
            String json = toJson(mLayout);
            if (json == null) return;
            View shown = mPages.peek();
            KeyboardUtils.hideSoftKeyboard(mActivity, input[0]);
            page.clearRows();
            page.addProgress(mActivity.getString(R.string.msg_ai_asking));
            ClaudeAssistant.editExtraKeys(mActivity, json, ClaudeAssistant.mask(wanted), answer -> {
                // Ignored if the user left the page meanwhile
                if (mClosed || !mDialog.isShowing() || mPages.peek() != shown) return;
                if (answer.error != null || answer.layoutJson == null) {
                    renderAskPage(page, wanted, answer.error != null ? answer.error : mActivity.getString(R.string.msg_ai_no_answer));
                    return;
                }
                boolean applied = false;
                try {
                    applied = setLayout(ExtraKeysFile.parse(answer.layoutJson), null);
                } catch (Exception ignored) {}
                if (!applied) {
                    renderAskPage(page, wanted, mActivity.getString(R.string.msg_extra_keys_invalid));
                    return;
                }
                closePage();
                showMessage(TabBarPopup.Kind.INFO, (answer.summary != null ? answer.summary + " · " : "")
                    + mActivity.getString(R.string.msg_extra_keys_claude_review));
            });
        };
        if (error != null) page.addMessage(TabBarPopup.Kind.ERROR, error, null, null);
        input[0] = page.addInput(mActivity.getString(R.string.msg_extra_keys_claude_hint), request, false, ask);
        page.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_ai_ask), TabBarPopup.Button.PRIMARY, ask));
        focus(input[0]);
    }

    // ---- Views ----

    private int dp(float value) {
        return Math.round(ExtraKeysStyle.dp(mActivity, value));
    }

    private View iconButton(int icon, int description, Runnable action) {
        ImageView button = new ImageView(mActivity);
        button.setImageResource(icon);
        button.setColorFilter(ExtraKeysStyle.KEY_TEXT_COLOR);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(mActivity.getString(description));
        button.setBackground(TabBarPopup.pill(0, dp(22), ExtraKeysStyle.KEY_TEXT_COLOR));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    /** Put the cursor in a field and open the keyboard, once its page is on screen. */
    private void focus(EditText input) {
        input.postDelayed(() -> {
            if (!input.isAttachedToWindow()) return;
            input.requestFocus();
            InputMethodManager manager = (InputMethodManager) mActivity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (manager != null) manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }, Motion.FORWARD_MS);
    }

}
