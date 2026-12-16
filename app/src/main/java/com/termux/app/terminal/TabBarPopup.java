package com.termux.app.terminal;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;
import com.termux.shared.view.KeyboardUtils;

/**
 * The panel used by every tab bar menu, a sheet at the bottom of the screen: over the terminal
 * ({@link #show(View)}), or as a dialog that dims what is behind ({@link #showModal}) for panels with
 * text fields or a decision to make. Rows added one after another are drawn as one rounded group
 * with dividers; headers, messages, footers and buttons end a group.
 */
final class TabBarPopup {



    enum Kind { INFO, WARN, ERROR }

    /** A row whose parts can be updated while the popup is showing. */
    static final class Row {
        private final View mView;
        private final TextView mDot;
        private final TextView mSub;
        private final CompoundButton mToggle;

        private Row(View view, TextView dot, TextView sub, CompoundButton toggle) {
            mView = view;
            mDot = dot;
            mSub = sub;
            mToggle = toggle;
        }

        void setDotColor(int color) {
            if (mDot != null) mDot.setTextColor(color);
        }

        void setSubtitle(@Nullable String text) {
            setSubtitle(text, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        }

        void setSubtitle(@Nullable String text, int color) {
            if (mSub == null) return;
            mSub.setText(text);
            mSub.setTextColor(color);
            mSub.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        }

        /** Set the switch or checkbox without running its listener. */
        void setChecked(boolean checked) {
            if (mToggle == null) return;
            mToggle.setTag(Boolean.TRUE);
            mToggle.setChecked(checked);
            mToggle.setTag(null);
        }

        boolean isChecked() {
            return mToggle != null && mToggle.isChecked();
        }

        void setEnabled(boolean enabled) {
            mView.setEnabled(enabled);
            mView.setAlpha(enabled ? 1f : 0.4f);
            if (mToggle != null) mToggle.setEnabled(enabled);
        }
    }

    /** A toggle listener. Not called for {@link Row#setChecked}. */
    interface OnToggle {
        void onToggle(boolean checked);
    }

    /** A button of {@link #addButtons}. */
    static final class Button {
        final String label;
        final int style;
        final Runnable action;

        static final int TEXT = 0;
        static final int PRIMARY = 1;
        static final int DANGER = 2;

        Button(String label, int style, @Nullable Runnable action) {
            this.label = label;
            this.style = style;
            this.action = action;
        }
    }

    /** A large button of {@link #addTiles}, like the ones in Quick Settings. */
    static final class Tile {
        final int icon;
        final String label;
        @Nullable final String status;
        final Runnable onClick;
        private boolean mToggle;
        private boolean mOn;
        private int mDotColor;

        Tile(int icon, String label, @Nullable String status, Runnable onClick) {
            this.icon = icon;
            this.label = label;
            this.status = status;
            this.onClick = onClick;
        }

        /** Light the tile up. */
        Tile on(boolean on) {
            mOn = on;
            return this;
        }

        /** Tapping switches something on and off, which screen readers then announce. */
        Tile toggle() {
            mToggle = true;
            return this;
        }

        /** A small status dot, or 0 for none. */
        Tile dot(int color) {
            mDotColor = color;
            return this;
        }
    }

    /** A tap outside that closes a popup, then reaches its key within this time, must not reopen it. */
    private static final long RETAP_GUARD_MS = 400;
    private static View sLastOutsideAnchor;
    private static long sLastOutsideAt;
    /** Popups currently showing in the order they opened, so they can all be closed when the activity stops. */
    private static final java.util.Set<TabBarPopup> sShowing = new java.util.LinkedHashSet<>();

    private static final int SHEET_MAX_WIDTH_DP = 640;
    /** Sheets at least this wide show four tiles in a row instead of two. */
    private static final int SHEET_WIDE_DP = 560;
    private final Context mContext;
    private final Root mRoot;
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final ImageView mBackButton;
    private final LinearLayout mHeaderActions;
    private final TextView mTitleView;
    private final ScrollView mScroll;
    private final LinearLayout mList;
    /** The group rows are currently added to, or null to start a new one. */
    private LinearLayout mGroup;

    private PopupWindow mWindow;
    private Dialog mDialog;
    /** Fills the window, with the sheet at its bottom. In a dialog, the keyboard's height is its padding. */
    private android.widget.FrameLayout mFrame;
    /** Behind the sheet of a dialog. */
    private ColorDrawable mDimmer = new ColorDrawable(0xFF000000);
    /** The panel a dialog window now shows. Panels that lead to each other share it, since a new window takes long to open. */
    private static final class Host {
        TabBarPopup owner;
    }

    private Host mHost;
    private boolean mCancelable;
    /** Another panel took over the window, so closing this one only takes it out of there. */
    private boolean mHandedOver;
    /** What waits for this panel's first frame, like the one before it moving away. */
    @Nullable private Runnable mAtFirstFrame;
    private static final float DIM = 0.45f;
    /** Another full screen is open over the terminal, so panels have to dim that one themselves. */
    static boolean sOverAnotherScreen;
    private final boolean mDimsItself = sOverAnotherScreen;
    /** Closed for everyone else, while it may still be moving out of the screen. */
    private boolean mClosed;
    /** The keyboard is closing, so the sheet already goes where the screen's bottom will be. */
    private boolean mKeyboardClosing;
    /** Finishes a change of height that is still moving. */
    @Nullable private Runnable mAfterResize;
    private final long mCreated = System.nanoTime();
    /** Which tiles were lit when they were last drawn, to fade the ones that change. */
    private final java.util.Map<String, Boolean> mTileStates = new java.util.HashMap<>();
    /** The anchor window's root view. */
    private View mRootView;
    private Runnable mOnDismiss;
    /** Whether dragging the sheet down closes it. */
    private boolean mDraggable;
    /** Whether the panel has a text field, and so needs the keyboard. */
    private boolean mHasInput;
    /** How much a modal panel darkens what is behind it. */
    private float mDim = DIM;
    private Runnable mOnSheetResize;

    TabBarPopup(Context context, @Nullable String title) {
        mContext = context;

        mRoot = new Root(context);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable background = new GradientDrawable();
        background.setColor(ExtraKeysStyle.SHEET_COLOR);
        float radius = dp(28);
        background.setCornerRadius(radius);
        // Equal corners are the quickest shape to draw, so the bottom ones are below the screen's edge
        mRoot.setBackground(new android.graphics.drawable.InsetDrawable(background, 0, 0, 0, -Math.round(radius)));
        mRoot.setPadding(0, 0, 0, 0);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(24), 0, dp(12), dp(8));
        mBackButton = icon(R.drawable.ic_tb_back, ExtraKeysStyle.KEY_TEXT_COLOR);
        mBackButton.setScaleType(ImageView.ScaleType.CENTER);
        mBackButton.setContentDescription(context.getString(R.string.action_back));
        mBackButton.setBackground(pressable(0, dp(20)));
        mBackButton.setOnClickListener(v -> cancel());
        mBackButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        backParams.leftMargin = -dp(10);
        backParams.rightMargin = dp(6);
        header.addView(mBackButton, backParams);
        mTitleView = new TextView(context);
        mTitleView.setTextColor(ExtraKeysStyle.KEY_TEXT_COLOR);
        mTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        mTitleView.setTypeface(MEDIUM);
        mTitleView.setMaxLines(2);
        mTitleView.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(mTitleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        mHeaderActions = new LinearLayout(context);
        mHeaderActions.setOrientation(LinearLayout.HORIZONTAL);
        header.addView(mHeaderActions);
        header.setMinimumHeight(dp(40));
        mRoot.addView(header);
        setTitle(title);

        mList = new LinearLayout(context);
        mList.setOrientation(LinearLayout.VERTICAL);
        mList.setPadding(dp(16), 0, dp(16), dp(16));
        mScroll = new ScrollView(context);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.addView(mList);
        // With a weight the list, and not the title, gets shorter when there isn't enough room
        mRoot.addView(mScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private int dp(float value) {
        return Math.round(ExtraKeysStyle.dp(mContext, value));
    }

    void setTitle(@Nullable String title) {
        mTitleView.setText(title);
        ((View) mTitleView.getParent()).setVisibility(TextUtils.isEmpty(title) && mHeaderActions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    void setOnDismiss(@Nullable Runnable onDismiss) {
        mOnDismiss = onDismiss;
    }

    /** Change how much a modal panel darkens what is behind it, 0 to see the colors there as they are. */
    void setDim(float dim) {
        mDim = dim;
    }

    /** For panels with a text field that isn't what they are mostly for. */
    void closeKeyboardAnyway() {
        mHasInput = false;
    }

    /** Add a small icon button to the title bar, like edit or refresh. */
    View addHeaderAction(int icon, String description, Runnable action) {
        ImageView button = icon(icon, ExtraKeysStyle.KEY_TEXT_COLOR);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setBackground(pressable(0, dp(20)));
        button.setOnClickListener(v -> action.run());
        mHeaderActions.addView(button, new LinearLayout.LayoutParams(dp(40), dp(40)));
        ((View) mTitleView.getParent()).setVisibility(View.VISIBLE);
        return button;
    }

    private ImageView icon(int icon, int color) {
        ImageView view = new ImageView(mContext);
        view.setImageResource(icon);
        view.setImageTintList(ColorStateList.valueOf(color));
        return view;
    }

    /** Change from one background to another, starting now. */
    static Drawable fade(Drawable from, Drawable to) {
        android.graphics.drawable.TransitionDrawable transition = new android.graphics.drawable.TransitionDrawable(new Drawable[]{from, to});
        transition.setPaddingMode(android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK);
        transition.setCrossFadeEnabled(true);
        transition.startTransition(Motion.FADE_MS);
        return transition;
    }

    private static GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    /** A background that is {@code color} (0 for none) with a ripple when touched. */
    private static Drawable pressable(int color, int radius) {
        return pressable(shape(color, radius), radius, ExtraKeysStyle.KEY_TEXT_COLOR);
    }

    private static Drawable pressable(Drawable content, int radius, int textColor) {
        return ExtraKeysStyle.ripple(content, shape(0xFFFFFFFF, radius), textColor);
    }

    /** Space beside a row's content. Without boxes it lines up with the titles. */
    private int rowSide() {
        return dp(ExtraKeysStyle.hasKeyBorders() ? 16 : 8);
    }

    /** The group to add a row to, starting one with a divider-less first row if needed. */
    private LinearLayout group() {
        if (mGroup == null) {
            mGroup = new LinearLayout(mContext);
            mGroup.setOrientation(LinearLayout.VERTICAL);
            mGroup.setBackground(shape(ExtraKeysStyle.REST_COLOR, dp(16)));
            mGroup.setClipToOutline(true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = dp(6);
            mList.addView(mGroup, params);
        } else {
            View divider = new View(mContext);
            divider.setBackgroundColor(ExtraKeysStyle.DIVIDER_COLOR);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            params.leftMargin = rowSide();
            mGroup.addView(divider, params);
        }
        return mGroup;
    }

    private void endGroup() {
        mGroup = null;
    }

    private TextView text(String value, float sp, int color) {
        TextView view = new TextView(mContext);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        return view;
    }

    /** Build a row with a dot, a label, a subtitle and a trailing view, added to the current group. */
    private Row buildRow(int icon, String label, @Nullable String subtitle, boolean withDot, @Nullable View trailing,
                         @Nullable CompoundButton toggle, @Nullable Runnable onClick, @Nullable Runnable onLongClick) {
        LinearLayout row = new LinearLayout(mContext);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(rowSide(), dp(8), rowSide() - dp(4), dp(8));
        if (onClick != null || onLongClick != null) row.setBackground(pressable(0, 0));

        if (icon != 0) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(22), dp(22));
            params.rightMargin = dp(14);
            row.addView(icon(icon, ExtraKeysStyle.KEY_TEXT_COLOR), params);
        }

        TextView dot = null;
        if (withDot) {
            dot = text("●", 11, ExtraKeysStyle.DISABLED_TEXT_COLOR);
            dot.setPadding(0, 0, dp(10), 0);
            row.addView(dot);
        }

        LinearLayout texts = new LinearLayout(mContext);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView labelView = text(label, 15, ExtraKeysStyle.KEY_TEXT_COLOR);
        labelView.setSingleLine(true);
        labelView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(labelView);

        TextView sub = text("", 13, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        sub.setMaxLines(3);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(1), 0, 0);
        texts.addView(sub);

        if (trailing != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.leftMargin = dp(8);
            row.addView(trailing, params);
        }

        if (onClick != null) row.setOnClickListener(v -> onClick.run());
        if (onLongClick != null) row.setOnLongClickListener(v -> {
            onLongClick.run();
            return true;
        });

        group().addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Row handle = new Row(row, dot, sub, toggle);
        handle.setSubtitle(subtitle);
        return handle;
    }

    private TextView chip(String text, @Nullable Runnable onClick) {
        TextView chip = text(text, 13, ExtraKeysStyle.ACCENT_COLOR);
        chip.setGravity(Gravity.CENTER);
        chip.setMinWidth(dp(44));
        chip.setPadding(dp(12), dp(7), dp(12), dp(7));
        boolean borders = ExtraKeysStyle.hasKeyBorders();
        GradientDrawable shape = shape(borders ? ExtraKeysStyle.KEY_PRESSED_COLOR : 0, dp(16));
        if (borders) shape.setStroke(Math.max(1, dp(1)), ExtraKeysStyle.withAlpha(ExtraKeysStyle.ACCENT_COLOR, 0x66));
        chip.setBackground(pressable(shape, dp(16), ExtraKeysStyle.ACCENT_COLOR));
        if (onClick != null) chip.setOnClickListener(v -> onClick.run());
        return chip;
    }

    /**
     * Add a row.
     *
     * @param withDot Show a status dot, initially grey.
     * @param chip Text of a small button at the end of the row, or {@code null}.
     */
    Row addRow(String label, @Nullable String subtitle, boolean withDot, @Nullable String chip,
               @Nullable Runnable onClick, @Nullable Runnable onLongClick, @Nullable Runnable onChipClick) {
        View trailing = chip != null ? chip(chip, onChipClick) : null;
        return buildRow(0, label, subtitle, withDot, trailing, null, onClick, onLongClick);
    }

    /** Add a row that does something right away. */
    Row addRow(int icon, String label, Runnable onClick) {
        return buildRow(icon, label, null, false, null, null, onClick, null);
    }

    /** Add a row that opens something, with a chevron at the end. */
    Row addLinkRow(String label, @Nullable String subtitle, Runnable onClick) {
        return addLinkRow(0, label, subtitle, onClick);
    }

    /** {@link #addLinkRow(String, String, Runnable)} with an icon, or 0 for none. */
    Row addLinkRow(int icon, String label, @Nullable String subtitle, Runnable onClick) {
        return buildRow(icon, label, subtitle, false, icon(R.drawable.ic_tb_chevron, ExtraKeysStyle.KEY_HINT_TEXT_COLOR), null, onClick, null);
    }

    /** Add a row with a switch, toggled by tapping anywhere on the row. */
    Row addSwitchRow(String label, @Nullable String subtitle, boolean withDot, boolean checked, OnToggle onToggle) {
        Switch toggle = new Switch(mContext);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{ExtraKeysStyle.ACCENT_COLOR, ExtraKeysStyle.CONTROL_COLOR}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{ExtraKeysStyle.withAlpha(ExtraKeysStyle.ACCENT_COLOR, 0x99), ExtraKeysStyle.withAlpha(ExtraKeysStyle.CONTROL_COLOR, 0x66)}));
        return addToggleRow(toggle, label, subtitle, withDot, checked, onToggle);
    }

    /** Add a row with a checkbox, toggled by tapping anywhere on the row. */
    Row addCheckRow(String label, @Nullable String subtitle, boolean checked, OnToggle onToggle) {
        CheckBox toggle = new CheckBox(mContext);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setButtonTintList(new ColorStateList(states, new int[]{ExtraKeysStyle.ACCENT_COLOR, ExtraKeysStyle.CONTROL_COLOR}));
        return addToggleRow(toggle, label, subtitle, false, checked, onToggle);
    }

    private Row addToggleRow(CompoundButton toggle, String label, @Nullable String subtitle, boolean withDot,
                             boolean checked, OnToggle onToggle) {
        toggle.setChecked(checked);
        toggle.setClickable(false);
        toggle.setFocusable(false);
        toggle.setOnCheckedChangeListener((button, isChecked) -> {
            if (button.getTag() == null && onToggle != null) onToggle.onToggle(isChecked);
        });
        return buildRow(0, label, subtitle, withDot, toggle, toggle, toggle::toggle, null);
    }

    /** Add a section label, like an account name or a settings group. */
    void addHeader(String text) {
        endGroup();
        TextView header = text(text, 13, ExtraKeysStyle.ACCENT_COLOR);
        header.setTypeface(MEDIUM);
        header.setSingleLine(true);
        header.setEllipsize(TextUtils.TruncateAt.END);
        header.setPadding(dp(8), dp(16), dp(8), dp(4));
        mList.addView(header);
    }

    /** Add something to know, like an error and how to fix it, with an optional action. */
    void addMessage(Kind kind, String message, @Nullable String action, @Nullable Runnable onAction) {
        ImageView icon = kind == Kind.ERROR ? icon(R.drawable.ic_tb_error, ExtraKeysStyle.ERROR_COLOR)
            : kind == Kind.WARN ? icon(R.drawable.ic_tb_warning, ExtraKeysStyle.WARN_COLOR) : icon(R.drawable.ic_tb_info, ExtraKeysStyle.ACCENT_COLOR);
        addBox(icon, kind == Kind.ERROR ? ExtraKeysStyle.ERROR_SOFT_COLOR : kind == Kind.WARN ? ExtraKeysStyle.WARN_SOFT_COLOR
            : ExtraKeysStyle.INFO_SOFT_COLOR, message, action, onAction);
    }

    /** Add what is being waited for, with a spinning ring. */
    void addProgress(String message) {
        android.widget.ProgressBar ring = new android.widget.ProgressBar(mContext);
        ring.setIndeterminateTintList(ColorStateList.valueOf(ExtraKeysStyle.ACCENT_COLOR));
        addBox(ring, ExtraKeysStyle.KEY_COLOR, message, null, null);
    }

    private void addBox(View icon, int color, String message, @Nullable String action, @Nullable Runnable onAction) {
        endGroup();
        LinearLayout box = new LinearLayout(mContext);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackground(shape(color, dp(16)));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(22), dp(22));
        iconParams.rightMargin = dp(12);
        box.addView(icon, iconParams);

        LinearLayout texts = new LinearLayout(mContext);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsParams.gravity = Gravity.CENTER_VERTICAL;
        box.addView(texts, textsParams);
        TextView messageView = text(message, 13, ExtraKeysStyle.KEY_TEXT_COLOR);
        messageView.setLineSpacing(0, 1.15f);
        texts.addView(messageView);
        if (action != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = dp(12);
            texts.addView(chip(action, onAction), params);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        mList.addView(box, params);
    }

    /** Add a sentence below the title, like what a question is about. */
    void addText(String text) {
        endGroup();
        TextView view = text(text, 15, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        view.setLineSpacing(0, 1.15f);
        view.setPadding(dp(8), 0, dp(8), dp(8));
        mList.addView(view);
    }

    /** Fill a panel that has nothing to show yet: what will be here, and how to start. */
    void addEmpty(int icon, String title, String text, @Nullable String action, @Nullable Runnable onAction) {
        endGroup();
        LinearLayout box = new LinearLayout(mContext);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(16), dp(24), dp(8));
        box.addView(icon(icon, ExtraKeysStyle.DISABLED_TEXT_COLOR), new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView titleView = text(title, 15, ExtraKeysStyle.KEY_TEXT_COLOR);
        titleView.setTypeface(MEDIUM);
        titleView.setGravity(Gravity.CENTER);
        titleView.setPadding(0, dp(12), 0, dp(4));
        box.addView(titleView);
        TextView textView = text(text, 13, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        textView.setGravity(Gravity.CENTER);
        box.addView(textView);
        mList.addView(box);
        if (action != null) addButtons(new Button(action, Button.PRIMARY, onAction));
    }

    /**
     * A panel that asks something. The title is the question.
     *
     * @param danger Whether {@code action} can't be undone.
     */
    static TabBarPopup question(Context context, String title, String text, String action, boolean danger, Runnable onAction) {
        TabBarPopup panel = new TabBarPopup(context, title);
        panel.addText(text);
        panel.addButtons(new Button(context.getString(R.string.action_cancel), Button.TEXT, panel::cancel),
            new Button(action, danger ? Button.DANGER : Button.PRIMARY, () -> {
                panel.dismiss();
                onAction.run();
            }));
        return panel;
    }

    /** Add a block of monospace text, like the last lines of a command's output. */
    void addOutput(String output) {
        endGroup();
        TextView view = text(output, 12, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ExtraKeysStyle.KEY_COLOR);
        shape.setCornerRadius(dp(12));
        view.setBackground(shape);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        mList.addView(view, params);
    }

    /** Add a row with a label, a percent and a bar showing that percent. */
    void addMeterRow(String label, int percent, @Nullable String subtitle, int color) {
        int clamped = Math.max(0, Math.min(100, percent));

        LinearLayout row = new LinearLayout(mContext);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(rowSide(), dp(10), rowSide(), dp(10));

        LinearLayout top = new LinearLayout(mContext);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView labelView = text(label, 13, ExtraKeysStyle.KEY_TEXT_COLOR);
        labelView.setSingleLine(true);
        labelView.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(labelView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!TextUtils.isEmpty(subtitle)) {
            TextView sub = text(subtitle, 12, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
            sub.setSingleLine(true);
            sub.setPadding(dp(8), 0, dp(8), 0);
            top.addView(sub);
        }
        TextView percentView = text(clamped + "%", 13, color);
        percentView.setTypeface(null, Typeface.BOLD);
        percentView.setMinWidth(dp(38));
        percentView.setGravity(Gravity.END);
        top.addView(percentView);
        row.addView(top);

        // Bar: a track with a filled part sized by weight
        LinearLayout track = new LinearLayout(mContext);
        track.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable trackShape = new GradientDrawable();
        trackShape.setColor(ExtraKeysStyle.KEY_PRESSED_COLOR);
        trackShape.setCornerRadius(dp(3));
        track.setBackground(trackShape);
        track.setWeightSum(100f);
        if (clamped > 0) {
            View fill = new View(mContext);
            GradientDrawable fillShape = new GradientDrawable();
            fillShape.setColor(color);
            fillShape.setCornerRadius(dp(3));
            fill.setBackground(fillShape);
            track.addView(fill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, clamped));
        }
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
        trackParams.topMargin = dp(7);
        row.addView(track, trackParams);

        group().addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** How many tiles fit next to each other, from the width a sheet gets. */
    private int tileColumns() {
        return sheetWidth() >= dp(SHEET_WIDE_DP) ? 4 : 2;
    }

    /** Add large buttons in a grid of two columns, or four on wide screens. */
    void addTiles(java.util.List<Tile> tiles) {
        endGroup();
        int columns = tileColumns();
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(mContext);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                params.topMargin = dp(8);
                mList.addView(row, params);
            }
            addTile(row, buildTile(tiles.get(i)), i % columns);
        }
        // Keep the last row's tiles the same size as the others
        for (int i = tiles.size(); row != null && i % columns != 0; i++) addTile(row, new View(mContext), i % columns);
    }

    private void addTile(LinearLayout row, View tile, int column) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (column > 0) params.leftMargin = dp(8);
        row.addView(tile, params);
    }

    private View buildTile(Tile tile) {
        int textColor = tile.mOn ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR;
        LinearLayout view = new LinearLayout(mContext);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinimumHeight(dp(64));
        view.setPadding(dp(16), dp(10), dp(12), dp(10));
        Drawable fill = shape(tile.mOn ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.REST_COLOR, dp(22));
        Boolean wasOn = mTileStates.put(tile.label, tile.mOn);
        if (wasOn != null && wasOn != tile.mOn)
            fill = fade(shape(wasOn ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.REST_COLOR, dp(22)), fill);
        view.setBackground(pressable(fill, dp(22), textColor));

        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
        iconParams.rightMargin = dp(12);
        view.addView(icon(tile.icon, textColor), iconParams);

        LinearLayout texts = new LinearLayout(mContext);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView label = text(tile.label, 15, textColor);
        label.setTypeface(MEDIUM);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(label);
        if (!TextUtils.isEmpty(tile.status)) {
            TextView status = text(tile.status, 13, tile.mOn ? textColor : ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
            status.setSingleLine(true);
            status.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(status);
        }
        view.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (tile.mDotColor != 0) {
            View dot = new View(mContext);
            dot.setBackground(shape(tile.mDotColor, dp(4)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(8), dp(8));
            params.leftMargin = dp(6);
            view.addView(dot, params);
        }

        view.setOnClickListener(v -> tile.onClick.run());
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName((tile.mToggle ? Switch.class : android.widget.Button.class).getName());
                info.setCheckable(tile.mToggle);
                info.setChecked(tile.mToggle && tile.mOn);
            }
        });
        return view;
    }

    /** A grid of tappable cells, like a row of quick-pick emojis. Each tap runs {@code onPick}. */
    void addGrid(java.util.List<String> items, int columns, java.util.function.Consumer<String> onPick) {
        endGroup();
        LinearLayout grid = new LinearLayout(mContext);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0, dp(4), 0, dp(4));
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(mContext);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
            }
            String item = items.get(i);
            TextView cell = text(item, 22, ExtraKeysStyle.KEY_TEXT_COLOR);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(pressable(0, dp(12)));
            cell.setOnClickListener(v -> onPick.accept(item));
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        // Keep the last row's cells the same size as the others
        int missing = items.isEmpty() ? 0 : (columns - items.size() % columns) % columns;
        for (int i = 0; i < missing && row != null; i++)
            row.addView(new View(mContext), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        mList.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** A row of choices where one is selected, like Key / Macro / Text. */
    void addSegments(String[] labels, int selected, java.util.function.IntConsumer onSelect) {
        endGroup();
        mList.addView(segments(labels, selected, onSelect), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** A titled row of choices that shows the one picked. */
    void addOptions(String title, String[] labels, int selected, java.util.function.IntConsumer onPick) {
        addHeader(title);
        android.widget.FrameLayout holder = new android.widget.FrameLayout(mContext);
        java.util.function.IntConsumer[] pick = new java.util.function.IntConsumer[1];
        int[] shown = {selected};
        pick[0] = picked -> {
            if (picked == shown[0]) return;
            shown[0] = picked;
            holder.removeAllViews();
            holder.addView(segments(labels, picked, pick[0]));
            onPick.accept(picked);
        };
        holder.addView(segments(labels, selected, pick[0]));
        mList.addView(holder, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** A row with a number and buttons to lower and raise it. Tapping the number goes back to the default. */
    void addStepper(String label, @Nullable String subtitle, int value, int min, int max, int step, int defaultValue,
                    java.util.function.IntFunction<String> format, java.util.function.IntConsumer onChange) {
        LinearLayout controls = new LinearLayout(mContext);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        TextView number = text(format.apply(value), 15, ExtraKeysStyle.KEY_TEXT_COLOR);
        number.setTypeface(MEDIUM);
        number.setGravity(Gravity.CENTER);
        number.setBackground(pressable(0, dp(12)));
        TextView[] buttons = {stepButton("−", mContext.getString(R.string.action_less, label)), stepButton("+", mContext.getString(R.string.action_more, label))};
        int[] current = {value};
        java.util.function.IntConsumer set = next -> {
            int clamped = Math.max(min, Math.min(max, next));
            if (clamped == current[0]) return;
            current[0] = clamped;
            number.setText(format.apply(clamped));
            for (int i = 0; i < 2; i++) buttons[i].setAlpha(clamped == (i == 0 ? min : max) ? 0.35f : 1f);
            onChange.accept(clamped);
        };
        buttons[0].setOnClickListener(v -> set.accept(current[0] - step));
        buttons[1].setOnClickListener(v -> set.accept(current[0] + step));
        number.setContentDescription(null);
        number.setOnClickListener(v -> set.accept(defaultValue));
        controls.addView(buttons[0], new LinearLayout.LayoutParams(dp(40), dp(36)));
        controls.addView(number, new LinearLayout.LayoutParams(dp(56), dp(36)));
        controls.addView(buttons[1], new LinearLayout.LayoutParams(dp(40), dp(36)));
        String reset = mContext.getString(R.string.msg_stepper_reset, format.apply(defaultValue));
        buildRow(0, label, subtitle == null ? reset : subtitle + " · " + reset, false, controls, null, null, null);
    }

    private TextView stepButton(String sign, String description) {
        TextView button = text(sign, 18, ExtraKeysStyle.KEY_TEXT_COLOR);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(description);
        button.setBackground(pressable(ExtraKeysStyle.hasKeyBorders() ? ExtraKeysStyle.KEY_PRESSED_COLOR : 0, dp(18)));
        return button;
    }

    private LinearLayout segments(String[] labels, int selected, java.util.function.IntConsumer onSelect) {
        LinearLayout bar = new LinearLayout(mContext);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(4), 0, dp(6));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == selected;
            TextView segment = text(labels[i], 13, on ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR);
            segment.setGravity(Gravity.CENTER);
            segment.setSingleLine(true);
            segment.setEllipsize(TextUtils.TruncateAt.END);
            segment.setSelected(on);
            segment.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            segment.setPadding(dp(6), dp(9), dp(6), dp(9));
            segment.setBackground(pressable(on ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.REST_COLOR, dp(18)));
            segment.setOnClickListener(v -> onSelect.accept(index));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) params.leftMargin = dp(6);
            bar.addView(segment, params);
        }
        return bar;
    }

    /** Add a small note below what it is about, like when the numbers were updated. */
    TextView addFooter(String text) {
        endGroup();
        TextView footer = text(text, 12, ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        footer.setPadding(dp(8), dp(12), dp(8), dp(4));
        mList.addView(footer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return footer;
    }

    /**
     * Add a text field. With {@code password} the text is masked and an eye toggles showing it.
     * {@code onDone} runs on the keyboard's done key.
     */
    EditText addInput(@Nullable String hint, @Nullable String text, boolean password, @Nullable Runnable onDone) {
        mHasInput = true;
        endGroup();
        LinearLayout box = new LinearLayout(mContext);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);

        EditText input = new EditText(mContext);
        input.setSingleLine(true);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setTextColor(ExtraKeysStyle.KEY_TEXT_COLOR);
        input.setHintTextColor(ExtraKeysStyle.DISABLED_TEXT_COLOR);
        input.setHint(hint);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT);
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cursor = new GradientDrawable();
            cursor.setColor(ExtraKeysStyle.ACCENT_COLOR);
            cursor.setSize(dp(2), dp(18));
            input.setTextCursorDrawable(cursor);
        }
        input.setHighlightColor(ExtraKeysStyle.withAlpha(ExtraKeysStyle.ACCENT_COLOR, 0x66));
        if (text != null) {
            input.setText(text);
            input.setSelection(input.getText().length());
        }
        if (onDone != null) {
            input.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    onDone.run();
                    return true;
                }
                return false;
            });
        }
        box.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (password) {
            TextView eye = text("show", 13, ExtraKeysStyle.ACCENT_COLOR);
            eye.setGravity(Gravity.CENTER);
            eye.setPadding(dp(10), dp(8), dp(12), dp(8));
            eye.setOnClickListener(v -> {
                boolean masked = (input.getInputType() & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
                input.setInputType(masked ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                input.setTypeface(Typeface.DEFAULT);
                input.setSelection(input.getText().length());
                eye.setText(masked ? "hide" : "show");
            });
            box.addView(eye);
        }

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(ExtraKeysStyle.KEY_COLOR);
        focused.setCornerRadius(dp(16));
        focused.setStroke(Math.max(1, dp(1.5f)), ExtraKeysStyle.ACCENT_COLOR);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(ExtraKeysStyle.KEY_COLOR);
        normal.setCornerRadius(dp(16));
        normal.setStroke(Math.max(1, dp(1)), ExtraKeysStyle.BORDER_COLOR);
        input.setBackground(null);
        box.setBackground(normal);
        input.setOnFocusChangeListener((v, hasFocus) -> box.setBackground(hasFocus ? focused : normal));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        mList.addView(box, params);
        return input;
    }

    /** Add a row of equally wide buttons. Buttons dismiss the popup unless their action is null. */
    void addButtons(Button... buttons) {
        endGroup();
        LinearLayout bar = new LinearLayout(mContext);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(16), 0, 0);
        for (Button button : buttons) {
            boolean primary = button.style == Button.PRIMARY, danger = button.style == Button.DANGER;
            int textColor = primary ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : danger ? ExtraKeysStyle.ERROR_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR;
            int fill = primary ? ExtraKeysStyle.ACCENT_COLOR : danger ? ExtraKeysStyle.ERROR_SOFT_COLOR
                : ExtraKeysStyle.hasKeyBorders() ? ExtraKeysStyle.KEY_PRESSED_COLOR : 0;
            TextView view = text(button.label, 15, textColor);
            view.setTypeface(MEDIUM);
            view.setGravity(Gravity.CENTER);
            view.setSingleLine(true);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setPadding(dp(12), 0, dp(12), 0);
            if (Build.VERSION.SDK_INT >= 26) view.setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, TypedValue.COMPLEX_UNIT_SP);
            view.setBackground(pressable(shape(fill, dp(24)), dp(24), textColor));
            view.setOnClickListener(v -> {
                if (button.action != null) button.action.run();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1f);
            if (bar.getChildCount() > 0) params.leftMargin = dp(8);
            bar.addView(view, params);
        }
        mList.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Remove everything below the title, so the content can be rebuilt while showing. */
    void clearRows() {
        mList.removeAllViews();
        endGroup();
    }

    private int screenWidth() {
        return mContext.getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeight() {
        return mContext.getResources().getDisplayMetrics().heightPixels;
    }

    /** The content's height at {@code width}, at most {@code maxHeight}. */
    private int measureHeight(int width, int maxHeight) {
        mRoot.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return Math.min(maxHeight, mRoot.getMeasuredHeight());
    }

    /** The part of the activity above the keyboard and navigation bar, whose bottom the sheet sits on. */
    @Nullable private View mSheetArea;
    private final View.OnLayoutChangeListener mSheetAreaListener = (v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
        // Rotated, or the keyboard opened or closed
        if (r - l == oldR - oldL && b - t == oldB - oldT) return;
        v.post(() -> {
            if (!isShowing()) return;
            if (r - l != oldR - oldL && mOnSheetResize != null) mOnSheetResize.run();
            relayout();
        });
    };

    /** Runs when the width for the sheet changes, to rebuild content that depends on its width. */
    void setOnSheetResize(@Nullable Runnable onSheetResize) {
        mOnSheetResize = onSheetResize;
    }

    @Nullable
    private View sheetArea() {
        return mContext instanceof android.app.Activity
            ? ((android.app.Activity) mContext).findViewById(R.id.activity_termux_root_relative_layout) : null;
    }

    private int sheetWidth() {
        int width = mContext instanceof android.app.Activity ? ((android.app.Activity) mContext).getWindow().getDecorView().getWidth() : 0;
        if (width <= 0) width = screenWidth();
        return Math.min(width, dp(SHEET_MAX_WIDTH_DP));
    }

    /** {width, height}. The sheet goes to the window's bottom, with its content above the navigation bar. */
    private int[] sheetBounds() {
        int bottom = mRootView.getHeight();
        if (mSheetArea != null) {
            int[] location = new int[2];
            mSheetArea.getLocationInWindow(location);
            bottom = location[1] + mSheetArea.getHeight();
        }
        android.view.WindowInsets insets = mRootView.getRootWindowInsets();
        if (mKeyboardClosing && insets != null) {
            int bar = Build.VERSION.SDK_INT >= 30 ? insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                : insets.getStableInsetBottom();
            bottom = Math.max(bottom, mRootView.getHeight() - bar - dp(1));
        }
        int top = insets == null ? 0 : insets.getSystemWindowInsetTop();
        int maxHeight = Math.max(dp(160), Math.min(Math.round(mRootView.getHeight() * 0.75f), bottom - top - dp(8)));
        int width = sheetWidth();
        int bar = mRootView.getHeight() - bottom;
        mRoot.setPadding(0, 0, 0, bar);
        return new int[]{width, measureHeight(width, maxHeight + bar)};
    }

    /**
     * Show the panel as a sheet over the terminal. Swiping it down, tapping outside and Back close it.
     *
     * @param anchor The key that opened it: tapping it again closes the sheet instead of reopening it.
     */
    void show(View anchor) {
        if (!sOpening && anchor == sLastOutsideAnchor && android.os.SystemClock.uptimeMillis() - sLastOutsideAt < RETAP_GUARD_MS) {
            sLastOutsideAnchor = null;
            return;
        }
        if (!anchor.isAttachedToWindow()) return;
        mRootView = anchor.getRootView();
        mSheetArea = sheetArea();
        onShowing();
        addHandle(true);

        int[] bounds = sheetBounds();
        mFrame = new android.widget.FrameLayout(mContext);
        mFrame.addView(mRoot, sheetParams(ViewGroup.LayoutParams.MATCH_PARENT, bounds[1]));
        // Not focusable, so a tap outside closes the sheet and still reaches what is under it
        mWindow = new PopupWindow(mFrame, bounds[0], bounds[1], false);
        mWindow.setBackgroundDrawable(new ColorDrawable(0));
        mWindow.setOutsideTouchable(true);
        mWindow.setAnimationStyle(0);
        mWindow.setTouchInterceptor((v, event) -> {
            if (event.getAction() != MotionEvent.ACTION_OUTSIDE) return false;
            sLastOutsideAnchor = anchor;
            sLastOutsideAt = android.os.SystemClock.uptimeMillis();
            dismiss();
            return true;
        });
        mWindow.setOnDismissListener(this::onDismissed);
        sShowing.add(this);
        try {
            mWindow.showAtLocation(anchor, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, 0);
        } catch (Exception ignored) {
            // Activity going away
            sShowing.remove(this);
            scheduleKeyboard();
            return;
        }
        if (mSheetArea != null) mSheetArea.addOnLayoutChangeListener(mSheetAreaListener);
        SmoothnessLog.watch(mContext, title(), mCreated, null);
        enter(bounds[0], bounds[1]);
    }

    /** It is closed, though it may still be seen moving out. */
    private void onDismissed() {
        if (mClosed) return;
        mClosed = true;
        sShowing.remove(this);
        if (mSheetArea != null) mSheetArea.removeOnLayoutChangeListener(mSheetAreaListener);
        if (mOnDismiss != null) mOnDismiss.run();
        if (sShowing.isEmpty()) scheduleKeyboard();
    }

    // ---- Going from one panel to another, and back ----

    /** How to get back to the panel another one was opened from. */
    static final class Back {
        private final Runnable mReopen;
        private final int mScrollY;
        @Nullable private final Back mParent;

        private Back(Runnable reopen, int scrollY, @Nullable Back parent) {
            mReopen = reopen;
            mScrollY = scrollY;
            mParent = parent;
        }
    }

    /** Where the back arrow and the Back gesture go, or null to just close. */
    @Nullable private Back mBack;
    /** Another panel is taking this one's place. */
    private boolean mLeaving;

    /** How a panel comes and goes. */
    private enum Move {
        /** From and to the bottom of the screen. */
        UP,
        /** To another panel: the new one comes from the right. */
        FORWARD,
        /** Back to the previous panel: this one leaves to the right. */
        BACK,
        /** In the place of another one, without it being noticed. */
        NONE
    }

    private Move mEnter = Move.UP;

    /** Set while {@link #open} runs: the first panel shown then belongs to it. */
    private static boolean sOpening;
    private static Move sOpeningMove = Move.UP;
    @Nullable private static Back sOpeningBack;
    @Nullable private static TabBarPopup sOpened;
    /** The panel that is being left for another one. */
    @Nullable private static TabBarPopup sFrom;

    /** Run {@code open}, and give the panel it shows its way back. Returns that panel, or null if it showed none. */
    @Nullable
    private static TabBarPopup open(@Nullable TabBarPopup from, @Nullable Back back, Move move, Runnable open) {
        sOpening = true;
        sFrom = from;
        sOpeningMove = move;
        sOpeningBack = back;
        sOpened = null;
        try {
            open.run();
            return sOpened;
        } finally {
            sOpening = false;
            sOpeningBack = null;
            sOpened = null;
            sFrom = null;
        }
    }

    /**
     * Go from this panel to the one {@code open} shows, which gets a back arrow.
     *
     * @param reopen Shows this panel again with current values.
     */
    void navigate(Runnable reopen, Runnable open) {
        if (mLeaving) return;
        mLeaving = true;
        TabBarPopup opened = open(this, new Back(reopen, mScroll.getScrollY(), mBack), Move.FORWARD, open);
        if (opened == null) dismiss();
        else close(Move.FORWARD, Motion.FORWARD_MS, opened);
    }

    /** Go back to the panel this one was opened from, or close it if it wasn't. */
    void cancel() {
        if (mLeaving) return;
        if (mBack == null) {
            dismiss();
            return;
        }
        mLeaving = true;
        close(Move.BACK, Motion.BACK_MS, show(this, mBack, Move.BACK));
    }

    /** Show the panel again in its place with {@code reopen}, like in new colors. */
    void replace(Runnable reopen) {
        if (mLeaving) return;
        mLeaving = true;
        close(Move.NONE, 0, show(this, new Back(reopen, mScroll.getScrollY(), mBack), Move.NONE));
    }

    boolean hasBack() {
        return mBack != null;
    }

    /** Show the panel {@code back} leads to. */
    static void goBack(Back back) {
        show(null, back, Move.BACK);
    }

    @Nullable
    private static TabBarPopup show(@Nullable TabBarPopup from, Back back, Move move) {
        TabBarPopup opened = open(from, back.mParent, move, back.mReopen);
        if (opened != null) opened.mScroll.post(() -> opened.mScroll.scrollTo(0, back.mScrollY));
        return opened;
    }

    /** For screens that aren't panels but are opened from one: the way back to it, or null. */
    @Nullable
    static Back takeBack() {
        return sOpening ? sOpeningBack : null;
    }

    private void onShowing() {
        if (sOpening && sOpened == null) {
            sOpened = this;
            mBack = sOpeningBack;
            mEnter = sOpeningMove;
        }
        if (mBack != null) {
            mBackButton.setVisibility(View.VISIBLE);
            ((View) mTitleView.getParent()).setVisibility(View.VISIBLE);
        }
        rememberKeyboard();
        hideKeyboard();
    }

    // ---- The keyboard comes back when the last panel closes ----

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final int KEYBOARD_RETRY_MS = 100;
    private static final int KEYBOARD_TRIES = 15;
    /** Longer than the keyboard takes to go away. */
    private static final int KEYBOARD_CLOSE_MS = 600;
    private static final Runnable KEYBOARD = TabBarPopup::restoreKeyboard;
    /** The terminal keeps its size from the first panel until the keyboard is back, see {@link #unfreezeTerminal}. */
    private static final Runnable UNFREEZE = TabBarPopup::unfreezeTerminal;
    /** Whether the keyboard was open before the first of the panels now showing. */
    private static boolean sKeyboardWasOpen;
    /** The keyboard is about to be shown again, so it being closed now means nothing. */
    private static boolean sKeyboardPending;
    private static int sKeyboardTries;
    private static java.lang.ref.WeakReference<TermuxActivity> sKeyboardActivity = new java.lang.ref.WeakReference<>(null);

    private void rememberKeyboard() {
        if (!(mContext instanceof TermuxActivity)) return;
        TermuxActivity activity = (TermuxActivity) mContext;
        if (!sKeyboardPending && sShowing.isEmpty()) sKeyboardWasOpen = KeyboardUtils.isSoftKeyboardVisible(activity);
        MAIN.removeCallbacks(UNFREEZE);
        activity.getTerminalView().setSizeFrozen(true);
        sKeyboardActivity = new java.lang.ref.WeakReference<>(activity);
        sKeyboardPending = false;
        MAIN.removeCallbacks(KEYBOARD);
    }

    private static void scheduleKeyboard() {
        sKeyboardPending = true;
        sKeyboardTries = KEYBOARD_TRIES;
        MAIN.removeCallbacks(KEYBOARD);
        MAIN.postDelayed(KEYBOARD, 50);
    }

    private static void restoreKeyboard() {
        TermuxActivity activity = sKeyboardActivity.get();
        if (sKeyboardWasOpen && activity != null && !activity.hasWindowFocus() && --sKeyboardTries > 0) {
            // A dialog's window takes a moment to give the focus back. Without it the keyboard can't
            // be shown, and it never comes when the user went to another app
            MAIN.postDelayed(KEYBOARD, KEYBOARD_RETRY_MS);
            return;
        }
        sKeyboardPending = false;
        if (sKeyboardWasOpen && activity != null && activity.hasWindowFocus()) {
            View focused = activity.getCurrentFocus();
            if (focused == null) {
                focused = activity.getTerminalView();
                focused.requestFocus();
            }
            KeyboardUtils.showSoftKeyboard(activity, focused);
            sKeyboardWasOpen = false;
            MAIN.postDelayed(UNFREEZE, KEYBOARD_CLOSE_MS);
            return;
        }
        sKeyboardWasOpen = false;
        unfreezeTerminal();
    }

    private static void unfreezeTerminal() {
        TermuxActivity activity = sKeyboardActivity.get();
        // The extra keys editor brings the keyboard back itself when it closes
        if (activity != null && sShowing.isEmpty() && !sOverAnotherScreen) activity.getTerminalView().setSizeFrozen(false);
    }

    /** Take over bringing the keyboard back: returns whether it was open, and forgets it. */
    static boolean takeKeyboard() {
        boolean wasOpen = sKeyboardWasOpen;
        sKeyboardWasOpen = false;
        return wasOpen;
    }

    /** Bring the keyboard back if {@code wasOpen}, once no panel is showing. */
    static void giveKeyboard(TermuxActivity activity, boolean wasOpen) {
        sKeyboardWasOpen = wasOpen;
        sKeyboardActivity = new java.lang.ref.WeakReference<>(activity);
        if (sShowing.isEmpty()) scheduleKeyboard();
    }

    // ---- Coming and going ----

    /** Panels still moving out of the screen. */
    private static final java.util.Set<TabBarPopup> sClosing = new java.util.HashSet<>();

    private void enter(int width, int height) {
        int duration = mEnter == Move.UP ? Motion.OPEN_MS : mEnter == Move.FORWARD ? Motion.FORWARD_MS : Motion.BACK_MS;
        if (mEnter == Move.NONE) {
            dim(0);
            return;
        }
        // Only moved, without fading: that needs a picture of the whole panel first, which is slow to
        // make on big screens, while drawing the panel itself takes next to nothing
        if (mEnter == Move.UP) mRoot.setTranslationY(height);
        else mRoot.setTranslationX(mEnter == Move.FORWARD ? width : -width);
        // From the first frame that is ready, so the time it took to get there isn't cut from the animation
        mRoot.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                mRoot.getViewTreeObserver().removeOnPreDrawListener(this);
                SmoothnessLog.moving();
                firstFrame();
                if (mClosed) return true;
                mRoot.animate().translationX(0).translationY(0).setDuration(duration).setInterpolator(Motion.STANDARD)
                    .withEndAction(TabBarPopup.this::finishResize);
                dim(duration);
                return true;
            }
        });
    }

    private void firstFrame() {
        Runnable waiting = mAtFirstFrame;
        mAtFirstFrame = null;
        if (waiting != null) waiting.run();
    }

    private String title() {
        return mTitleView.getText().toString();
    }

    /** Darken what is behind the panels as much as the last one showing wants, or not at all without one. */
    private void dim(long duration) {
        if (mDimsItself) {
            if (mHandedOver) return;
            android.animation.ObjectAnimator.ofInt(mDimmer, "alpha", mDimmer.getAlpha(), mClosed ? 0 : Math.round(mDim * 255)).setDuration(duration).start();
            return;
        }
        if (!(mContext instanceof android.app.Activity)) return;
        float target = 0;
        for (TabBarPopup popup : sShowing) if (!popup.mDimsItself) target = popup.mDim;
        // One view for all of them, so going from one panel to another doesn't flicker
        ViewGroup decor = (ViewGroup) ((android.app.Activity) mContext).getWindow().getDecorView();
        View scrim = decor.findViewWithTag(SCRIM);
        if (scrim == null) {
            if (target == 0) return;
            scrim = new View(mContext);
            scrim.setTag(SCRIM);
            scrim.setBackgroundColor(0xFF000000);
            scrim.setAlpha(0);
            scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            decor.addView(scrim, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        View view = scrim;
        boolean gone = target == 0;
        view.setVisibility(View.VISIBLE);
        // A picture of the terminal meanwhile, instead of drawing all of its text for every step
        View terminal = mContext instanceof TermuxActivity ? ((TermuxActivity) mContext).getTerminalView() : null;
        if (terminal != null && duration > 0) terminal.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        view.animate().alpha(target).setDuration(duration).setInterpolator(Motion.STANDARD).withEndAction(() -> {
            view.setVisibility(gone ? View.GONE : View.VISIBLE);
            if (terminal != null) terminal.setLayerType(View.LAYER_TYPE_NONE, null);
        });
    }

    private static final String SCRIM = "tab_bar_scrim";

    /** Close now for everyone else, and then move out of the screen. */
    private void close(Move move, long duration) {
        close(move, duration, null);
    }

    /** @param next The panel taking its place, whose first frame this one waits for before moving. */
    private void close(Move move, long duration, @Nullable TabBarPopup next) {
        if (mClosed || mFrame == null) return;
        // The rest of the app gets touches and the focus back right away
        if (mWindow != null) {
            mWindow.setTouchable(false);
            mWindow.update();
        } else if (mHandedOver) {
            mRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        } else if (mDialog.getWindow() != null) {
            mDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        onDismissed();
        sClosing.add(this);
        // In case it closes before it was ever drawn
        firstFrame();
        if (move == Move.NONE) {
            // Once the one taking its place has been drawn
            MAIN.postDelayed(this::removeWindow, 50);
            return;
        }
        Runnable leave = () -> leave(move, duration);
        if (next != null && !next.mClosed) next.mAtFirstFrame = leave;
        else leave.run();
    }

    private void leave(Move move, long duration) {
        dim(duration);
        mAfterResize = null;
        android.view.ViewPropertyAnimator animator = mRoot.animate().setDuration(duration).withEndAction(this::removeWindow);
        int width = mRoot.getWidth();
        if (move == Move.UP) animator.translationY(mRoot.getHeight()).setInterpolator(Motion.LEAVE);
        else animator.translationX(move == Move.BACK ? width : -width).setInterpolator(Motion.STANDARD);
    }

    private void removeWindow() {
        sClosing.remove(this);
        mAfterResize = null;
        try {
            if (mWindow != null) mWindow.dismiss();
            if (mHandedOver) mFrame.removeView(mRoot);
            else if (mDialog != null) mDialog.dismiss();
        } catch (Exception ignored) {}
    }

    /** The space above the title, with a drag handle if the sheet can be closed by dragging it. */
    private void addHandle(boolean draggable) {
        mDraggable = draggable;
        android.widget.FrameLayout handle = new android.widget.FrameLayout(mContext);
        if (draggable) {
            View bar = new View(mContext);
            bar.setBackground(shape(ExtraKeysStyle.KEY_HINT_TEXT_COLOR, dp(2)));
            handle.addView(bar, new android.widget.FrameLayout.LayoutParams(dp(32), dp(4), Gravity.CENTER));
            // Screen readers can't swipe the sheet away
            handle.setContentDescription(mContext.getString(R.string.action_close));
            handle.setOnClickListener(v -> dismiss());
        }
        mRoot.addView(handle, 0, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(draggable ? 28 : 16)));
    }

    /** Close the keyboard for panels that don't need it, so they get the whole screen. */
    private void hideKeyboard() {
        if (mHasInput || !(mContext instanceof android.app.Activity)) return;
        if (KeyboardUtils.isSoftKeyboardVisible((android.app.Activity) mContext)) {
            mKeyboardClosing = true;
            MAIN.postDelayed(() -> {
                mKeyboardClosing = false;
                if (!isShowing()) return;
                if (mDialog != null) mFrame.requestApplyInsets();
                else relayout();
            }, KEYBOARD_CLOSE_MS);
        }
        KeyboardUtils.hideSoftKeyboard(mContext, ((android.app.Activity) mContext).getWindow().getDecorView());
    }

    /** The panel's root view. Dragging it down moves it and may close it, see {@link #mDraggable}. */
    private final class Root extends LinearLayout {
        private final int mTouchSlop;
        private float mDownX;
        private float mDownY;
        private boolean mDragging;
        private VelocityTracker mVelocity;
        /** The most height to take, or 0 for no limit besides the window's. */
        private int mMaxHeight;

        Root(Context context) {
            super(context);
            mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(heightSpec);
            if (mMaxHeight > 0 && mode != MeasureSpec.EXACTLY)
                heightSpec = MeasureSpec.makeMeasureSpec(mode == MeasureSpec.UNSPECIFIED ? mMaxHeight
                    : Math.min(mMaxHeight, MeasureSpec.getSize(heightSpec)), MeasureSpec.AT_MOST);
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            // On its way out of a window that now shows another panel
            return mClosed || (mDraggable && track(event));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (mClosed) return true;
            if (!mDraggable) return super.onTouchEvent(event);
            track(event);
            return true;
        }

        /** Follow a touch, and return whether it is dragging the sheet. Uses screen positions, since the view itself moves. */
        private boolean track(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownX = event.getRawX();
                    mDownY = event.getRawY();
                    mDragging = false;
                    if (mVelocity != null) mVelocity.recycle();
                    mVelocity = VelocityTracker.obtain();
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dy = event.getRawY() - mDownY;
                    // Only once the list is at its top, otherwise the list scrolls
                    if (!mDragging && dy > mTouchSlop && dy > Math.abs(event.getRawX() - mDownX) && mScroll.getScrollY() == 0) {
                        mDragging = true;
                        mDownY += mTouchSlop;
                        dy -= mTouchSlop;
                        animate().cancel();
                        finishResize();
                    }
                    if (mDragging) setTranslationY(Math.max(0, dy));
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (mDragging) {
                        mVelocity.computeCurrentVelocity(1000);
                        boolean close = event.getActionMasked() == MotionEvent.ACTION_UP
                            && (mVelocity.getYVelocity() > dp(800) || getTranslationY() > getHeight() * 0.3f);
                        if (close) {
                            // Goes on as fast as the finger was moving
                            float left = getHeight() - getTranslationY();
                            float speed = Math.max(dp(800), mVelocity.getYVelocity());
                            TabBarPopup.this.close(Move.UP, Math.max(120, Math.min(Motion.CLOSE_MS, Math.round(1500 * left / speed))));
                        } else {
                            animate().translationY(0).setDuration(Motion.SETTLE_MS).setInterpolator(Motion.STANDARD);
                        }
                    }
                    mDragging = false;
                    return false;
            }
            if (mVelocity != null) {
                MotionEvent raw = MotionEvent.obtain(event);
                raw.setLocation(event.getRawX(), event.getRawY());
                mVelocity.addMovement(raw);
                raw.recycle();
            }
            return mDragging;
        }
    }

    private int navigationBar() {
        if (!(mContext instanceof android.app.Activity)) return 0;
        android.view.WindowInsets insets = ((android.app.Activity) mContext).getWindow().getDecorView().getRootWindowInsets();
        if (insets == null) return 0;
        return Build.VERSION.SDK_INT >= 30 ? insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom : insets.getStableInsetBottom();
    }

    /** Make a {@code TabBarSheetDialog} window cover the screen and report the keyboard's size. */
    static void coverScreen(Window window) {
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
    }

    /** Keep what is inside {@code frame} clear of the system bars and above the keyboard. */
    static void padForSystem(View frame) {
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets space = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.ime());
                top = space.top;
                bottom = space.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            return insets.consumeSystemWindowInsets();
        });
    }

    /** The rows alone, to build part of another screen with them. The panel itself is then not shown. */
    View content() {
        mScroll.removeView(mList);
        return mList;
    }

    /** Add any view below the rows. */
    void addContent(View view) {
        endGroup();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        mList.addView(view, params);
    }

    /** Add pills to choose from, in rows of {@code columns}. */
    void addChoices(java.util.List<String> labels, int columns, java.util.function.IntPredicate isOn, java.util.function.IntConsumer onPick) {
        endGroup();
        LinearLayout row = null;
        for (int i = 0; i < labels.size() || i % columns != 0; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(mContext);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
                params.topMargin = dp(6);
                mList.addView(row, params);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i % columns > 0) params.leftMargin = dp(6);
            if (i >= labels.size()) {
                // Keeps the last row's pills the same size as the others
                row.addView(new View(mContext), params);
                continue;
            }
            final int index = i;
            boolean on = isOn.test(i);
            int textColor = on ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR;
            TextView pill = text(labels.get(i), 13, textColor);
            pill.setGravity(Gravity.CENTER);
            pill.setSingleLine(true);
            pill.setEllipsize(TextUtils.TruncateAt.END);
            pill.setPadding(dp(4), 0, dp(4), 0);
            pill.setSelected(on);
            pill.setBackground(pill(on ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.REST_COLOR, dp(14), textColor));
            pill.setOnClickListener(v -> onPick.accept(index));
            row.addView(pill, params);
        }
    }

    /** A rounded background with a ripple, {@code color} 0 for only the ripple. */
    static Drawable pill(int color, int radius, int textColor) {
        return pressable(shape(color, radius), radius, textColor);
    }

    private static android.widget.FrameLayout.LayoutParams sheetParams(int width, int height) {
        return new android.widget.FrameLayout.LayoutParams(width, height, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    }

    /** At most 85% of the screen, so it stays clear that the terminal is behind. */
    private int modalMaxHeight() {
        return Math.round(screenHeight() * 0.85f);
    }

    /**
     * Show the panel as a sheet that dims what is behind and takes the focus, as text fields need.
     * It sits above the keyboard.
     *
     * @param cancelable Whether swiping down, tapping outside and Back close it.
     * @param focusInput An input to focus with the keyboard shown, or {@code null}.
     */
    void showModal(boolean cancelable, @Nullable EditText focusInput) {
        if (sRehearsing) {
            rehearse();
            return;
        }
        mSheetArea = sheetArea();
        onShowing();
        addHandle(cancelable);
        mCancelable = cancelable;
        TabBarPopup from = sOpened == this && sFrom != null && sFrom.mDialog != null && sFrom.isShowing() && !sFrom.mHandedOver
            && sFrom.mDimsItself == mDimsItself && sFrom.mContext == mContext ? sFrom : null;
        boolean onKeyboard = from != null && from.mFrame.getPaddingBottom() > 0;
        mRoot.setPadding(0, 0, 0, onKeyboard ? 0 : navigationBar());
        int height = measureHeight(sheetWidth(), modalMaxHeight());
        mRoot.mMaxHeight = modalMaxHeight();

        sShowing.add(this);
        if (from != null) {
            takeWindow(from);
            if (onKeyboard && !mHasInput) KeyboardUtils.hideSoftKeyboard(mContext, mFrame);
        } else if (!openWindow()) {
            return;
        }
        Window window = mDialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (focusInput != null ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                : mHasInput ? WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
        }
        if (mSheetArea != null) mSheetArea.addOnLayoutChangeListener(mSheetAreaListener);
        SmoothnessLog.watch(mContext, title(), mCreated, window);
        enter(sheetWidth(), height);
        if (focusInput != null) {
            // Asking for the keyboard right away is often ignored while the dialog window is
            // still being attached, so focus and ask again once it is on screen
            focusInput.requestFocus();
            focusInput.postDelayed(() -> {
                if (!focusInput.isAttachedToWindow()) return;
                focusInput.requestFocus();
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    mContext.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(focusInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }, 150);
        }
    }

    // ---- Getting ready before the first one is opened ----

    /** Panels are built but not shown, see {@link #rehearse(Runnable)}. */
    private static boolean sRehearsing;

    static boolean isAnyShowing() {
        return !sShowing.isEmpty() || !sClosing.isEmpty() || sOverAnotherScreen;
    }

    /**
     * Build the panel {@code open} would show, without showing it. The first time, Android has to
     * load the code and resources of everything in it, which is slow enough to be seen.
     */
    static void rehearse(Runnable open) {
        sRehearsing = true;
        try {
            open.run();
        } catch (Exception ignored) {
            // It will be tried for real when it is opened
        } finally {
            sRehearsing = false;
        }
    }

    /** Do everything that showing this panel needs, up to drawing it where nobody sees it. */
    void rehearse() {
        addHandle(true);
        int width = sheetWidth(), height = measureHeight(width, modalMaxHeight());
        mRoot.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mRoot.layout(0, 0, width, height);
        android.graphics.Picture picture = new android.graphics.Picture();
        mRoot.draw(picture.beginRecording(width, height));
        picture.endRecording();
    }

    /** The same for the window of the panels. */
    static void rehearseWindow(Context context) {
        Window window = new Dialog(context, R.style.TabBarSheetDialog).getWindow();
        if (window != null) window.getDecorView();
    }

    /** Show this panel in the window of the one it was opened from. */
    private void takeWindow(TabBarPopup from) {
        mHost = from.mHost;
        mDialog = from.mDialog;
        mFrame = from.mFrame;
        mDimmer = from.mDimmer;
        from.mHandedOver = true;
        mHost.owner = this;
        mFrame.addView(mRoot, sheetParams(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /**
     * Open a window for this panel and the ones it leads to. Android doesn't move small dialog
     * windows above the keyboard, so it covers the screen and makes room for the keyboard itself.
     *
     * @return Whether it could be shown.
     */
    private boolean openWindow() {
        Host host = new Host();
        host.owner = this;
        mHost = host;
        mFrame = new android.widget.FrameLayout(mContext);
        mFrame.addView(mRoot, sheetParams(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT));
        mDimmer.setAlpha(0);
        mFrame.setBackground(mDimmer);
        mFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            host.owner.fitToInsets(v, insets);
            return insets.consumeSystemWindowInsets();
        });
        mFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mFrame.setOnClickListener(v -> {
            if (host.owner.mCancelable) host.owner.dismiss();
        });

        mDialog = new Dialog(mContext, R.style.TabBarSheetDialog) {
            @Override
            public void onBackPressed() {
                if (host.owner.mCancelable) host.owner.cancel();
            }
        };
        mDialog.setContentView(mFrame);
        mDialog.setOnDismissListener(d -> host.owner.onDismissed());
        Window window = mDialog.getWindow();
        if (window != null) {
            coverScreen(window);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
        }
        try {
            mDialog.show();
            return true;
        } catch (Exception ignored) {
            sShowing.remove(this);
            scheduleKeyboard();
            return false;
        }
    }

    private void fitToInsets(View frame, android.view.WindowInsets insets) {
        int top = insets.getSystemWindowInsetTop(), bar, keyboard;
        if (Build.VERSION.SDK_INT >= 30) {
            top = insets.getInsets(android.view.WindowInsets.Type.systemBars()).top;
            bar = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
            keyboard = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
        } else {
            bar = insets.getStableInsetBottom();
            keyboard = insets.getSystemWindowInsetBottom() > bar ? insets.getSystemWindowInsetBottom() : 0;
        }
        if (mKeyboardClosing) keyboard = 0;
        int moved = keyboard - frame.getPaddingBottom();
        frame.setPadding(0, top + dp(8), 0, keyboard);
        // The sheet itself goes behind the navigation bar, or stands on the keyboard
        mRoot.setPadding(0, 0, 0, keyboard > 0 ? 0 : bar);
        if (moved != 0 && frame.isLaidOut() && !mClosed) {
            // Follow the keyboard instead of jumping over it
            mRoot.setTranslationY(mRoot.getTranslationY() + moved);
            // This replaces a change of height that was still moving, so it has to finish it too
            mRoot.animate().translationY(0).setDuration(Motion.SETTLE_MS).setInterpolator(Motion.STANDARD).withEndAction(this::finishResize);
        }
    }

    /** Fit the size and position to new content after it was rebuilt while showing. */
    void relayout() {
        if (!isShowing()) return;
        finishResize();
        int from = mRoot.getHeight(), to;
        if (mWindow != null) {
            int[] bounds = sheetBounds();
            to = bounds[1];
            mRoot.setLayoutParams(sheetParams(ViewGroup.LayoutParams.MATCH_PARENT, to));
            // Room for both heights while it changes
            mWindow.update(0, 0, bounds[0], Math.max(from, to));
            if (from > to) mAfterResize = () -> mWindow.update(0, 0, bounds[0], to);
        } else {
            mRoot.mMaxHeight = modalMaxHeight();
            int room = mFrame.getHeight() - mFrame.getPaddingTop() - mFrame.getPaddingBottom();
            to = measureHeight(sheetWidth(), room > 0 ? Math.min(room, modalMaxHeight()) : modalMaxHeight());
            mRoot.setLayoutParams(sheetParams(sheetWidth(), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (from > 0 && from != to) moveToHeight(from, to);
        else finishResize();
    }

    /**
     * Show the sheet, which already has its new height, growing or shrinking to it. It is only moved,
     * since laying it out for every step is slow.
     */
    private void moveToHeight(int from, int to) {
        if (from > to) {
            // The sheet comes down from where its edge was, over more of the same color
            View below = new View(mContext);
            below.setBackgroundColor(ExtraKeysStyle.SHEET_COLOR);
            mFrame.addView(below, 0, sheetParams(mRoot.getWidth(), from - to));
            Runnable resizeWindow = mAfterResize;
            mAfterResize = () -> {
                mFrame.removeView(below);
                if (resizeWindow != null) resizeWindow.run();
            };
        }
        if (Math.abs(to - from) > dp(80)) {
            // Mostly new content: let it appear, instead of riding along with the edge
            mList.setAlpha(0);
            mList.animate().alpha(1).setDuration(Motion.SETTLE_MS).setInterpolator(Motion.STANDARD).withLayer();
        }
        mRoot.setTranslationY(mRoot.getTranslationY() + to - from);
        mRoot.animate().translationX(0).translationY(0).setDuration(Motion.SETTLE_MS).setInterpolator(Motion.STANDARD).withEndAction(this::finishResize);
    }

    private void finishResize() {
        Runnable after = mAfterResize;
        mAfterResize = null;
        if (after != null && !mClosed) after.run();
    }

    boolean isShowing() {
        return !mClosed && ((mWindow != null && mWindow.isShowing()) || (mDialog != null && mDialog.isShowing()));
    }

    /** Go back from the last sheet opened over the terminal, or close it, and return whether there was one. Modal ones get Back themselves. */
    static boolean closeTop() {
        TabBarPopup top = null;
        for (TabBarPopup popup : sShowing) if (popup.mWindow != null && popup.mWindow.isShowing()) top = popup;
        if (top == null) return false;
        top.cancel();
        return true;
    }

    /** Close every popup and panel, e.g. when the activity stops, so none outlives it. */
    static void dismissAll() {
        TabBarPopup last = null;
        for (TabBarPopup popup : new java.util.ArrayList<>(sShowing)) {
            last = popup;
            popup.onDismissed();
            popup.removeWindow();
        }
        for (TabBarPopup popup : new java.util.ArrayList<>(sClosing)) popup.removeWindow();
        sShowing.clear();
        if (last != null) last.dim(0);
        // Whatever happens to the keyboard, the terminal must not stay at an old size
        TermuxActivity activity = sKeyboardActivity.get();
        if (activity != null) activity.getTerminalView().setSizeFrozen(false);
        sLastOutsideAnchor = null;
    }

    void dismiss() {
        close(Move.UP, Motion.CLOSE_MS);
    }

}
