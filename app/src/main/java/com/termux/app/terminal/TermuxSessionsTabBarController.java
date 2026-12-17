package com.termux.app.terminal;

import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.shell.TermuxSession;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;
import com.termux.shared.termux.TermuxConstants;
import com.termux.terminal.TerminalSession;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Taskbar-like row of session tabs shown above the extra keys toolbar, so that sessions can be
 * switched without swiping in the left drawer from the screen edge (which conflicts with gesture
 * navigation). There are two layouts, see {@link #applyLayout}: the tabs in their own bar below the
 * extra keys with a row of shortcuts above them, or a single bar with fixed-size tabs that scroll on
 * the left and only the pinned keys on the right. The tools key opens everything else.
 */
public class TermuxSessionsTabBarController {

    /** How long to wait for a killed session to actually exit before removing it. */
    private static final int CLOSE_POLL_INTERVAL_MS = 50;
    private static final int CLOSE_POLL_MAX_TRIES = 60;
    private static final int SAVE_DEBOUNCE_MS = 1000;
    /** Width of every tab in the bar shared with the keys. */
    private static final int TAB_WIDTH_DP = 60;
    /** In their own bar this many tabs share the width, see {@link #tabWidth}. */
    private static final int MAX_FITTED_TABS = 5;

    /** Quick picks in the emoji picker, 3 rows of 8. */
    private static final List<String> QUICK_EMOJIS = java.util.Arrays.asList(
        "🐚", "🐺", "🦊", "🐙", "🐧", "🦉", "🐝", "🐢",
        "🌿", "🌊", "🔥", "⚡", "🌙", "⭐", "💎", "🍀",
        "🖥", "💻", "🛰", "🧪", "🔧", "📦", "🚀", "🎯");

    private final TermuxActivity mActivity;
    private final List<TermuxSession> mSessions;
    private final TermuxSessionsTabBarView mBarRoot;
    /** Holds the tabs while {@link TabBarFeatures#TABS_AT_BOTTOM} is on. */
    private final TermuxSessionsTabBarView mBottomBar;
    private final View mDivider;
    private final LinearLayout mTabsContainer;
    private final HorizontalScrollView mTabsScroll;
    private final View mToolsButton;
    private TabBarPopup mToolsSheet;
    /** Commands of Claude accounts that don't ring the terminal bell yet, so their prompts can't set red dots. */
    private List<String> mClaudeWithoutBell = new java.util.ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mProbeExecutor = Executors.newFixedThreadPool(4);

    private final VpnToggleController mVpnToggleController;
    private final ForwardsController mForwardsController;
    private final ClaudeUsageController mClaudeUsageController;
    private final TextView mClaudeUsageButton;
    private final View mSshButton;
    private final View mPasteImageButton;
    private final View mNewSessionButton;
    private final View mVpnButton;
    private final View mForwardsButton;
    private final View mSnippetsButton;
    private final View mAskAiButton;

    /** The session whose tab was last drawn as the current one. */
    private TerminalSession mShownCurrent;

    private final Runnable mSaveRunnable = this::saveSessions;

    public TermuxSessionsTabBarController(TermuxActivity activity, List<TermuxSession> sessions,
                                          TermuxSessionsTabBarView barRoot, TermuxSessionsTabBarView bottomBar) {
        mActivity = activity;
        mSessions = sessions;
        mBarRoot = barRoot;
        mBottomBar = bottomBar;
        mDivider = barRoot.findViewById(R.id.terminal_sessions_tab_bar_divider);
        mTabsContainer = barRoot.findViewById(R.id.terminal_sessions_tabs);
        mTabsScroll = barRoot.findViewById(R.id.terminal_sessions_tabs_scroll);
        mToolsButton = barRoot.findViewById(R.id.tools_tab_button);

        TermuxSessionsTabBarView.SwipeListener swipe = forward -> {
            TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
            if (client != null) client.switchToSession(forward);
        };
        barRoot.setSwipeListener(swipe);
        bottomBar.setSwipeListener(swipe);
        // The tabs share the bar's width, which changes when rotating and is unknown at first
        bottomBar.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL) mHandler.post(this::update);
        });

        // The VPN and forwards controllers get a detached view to style, and open their popups from
        // the tools key: their own keys are styled here like their tiles, and may be hidden
        mVpnToggleController = new VpnToggleController(mActivity, new TextView(mActivity));
        mVpnToggleController.setAnchor(mToolsButton);
        mVpnToggleController.setOnStateChanged(this::onToolsStateChanged);

        mClaudeUsageButton = barRoot.findViewById(R.id.claude_usage_tab_button);
        mClaudeUsageController = new ClaudeUsageController(mActivity, mClaudeUsageButton);
        mVpnToggleController.addTickListener(() -> {
            if (TabBarFeatures.isEnabled(mActivity, TabBarFeatures.CLAUDE_USAGE)) mClaudeUsageController.onTick();
        });

        mForwardsController = new ForwardsController(mActivity, new TextView(mActivity),
            () -> openEditor("forwards", ForwardsController.PATH));
        mForwardsController.setAnchor(mToolsButton);
        mForwardsController.setOnStateChanged(this::onToolsStateChanged);
        mVpnToggleController.addTickListener(() -> {
            if (TabBarFeatures.isEnabled(mActivity, TabBarFeatures.FORWARDS)) mForwardsController.refresh();
        });

        mSshButton = barRoot.findViewById(R.id.ssh_hosts_tab_button);
        mSshButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "ssh");
            showSshHostsPopup(v);
        });

        mPasteImageButton = barRoot.findViewById(R.id.paste_image_tab_button);
        mPasteImageButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "attach");
            ImagePaste.showPopup(mActivity, v);
        });

        mNewSessionButton = barRoot.findViewById(R.id.new_session_tab_button);
        mNewSessionButton.setOnClickListener(v -> {
            TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
            if (client != null) client.addNewSession(false, null);
        });
        mNewSessionButton.setOnLongClickListener(v -> {
            showNewSessionMenu(v);
            return true;
        });

        mVpnButton = barRoot.findViewById(R.id.vpn_tab_button);
        mVpnButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "vpn");
            mVpnToggleController.toggle();
        });
        mVpnButton.setOnLongClickListener(v -> {
            mVpnToggleController.showStatus();
            return true;
        });

        mForwardsButton = barRoot.findViewById(R.id.forwards_tab_button);
        mForwardsButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "forwards");
            mForwardsController.open();
        });

        mSnippetsButton = barRoot.findViewById(R.id.snippets_tab_button);
        mSnippetsButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "snippets");
            showSnippetsPopup(v);
        });

        mAskAiButton = barRoot.findViewById(R.id.ask_ai_tab_button);
        mAskAiButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "ai");
            ClaudeAiPanels.command(mActivity, mActivity.getCurrentSession());
        });

        mToolsButton.setOnClickListener(v -> {
            KeyUsageLog.shortcut(mActivity, "tools");
            showToolsSheet();
        });

        restyle();
        SmoothnessLog.load(mActivity);
        warmUp();
    }

    /** After starting, once the terminal has had its turn. */
    private static final int WARM_UP_DELAY_MS = 1500;
    private static final int WARM_UP_PAUSE_MS = 50;
    private static boolean sWarmedUp;

    /** Build the menus once while nothing else is going on, so opening them the first time is as quick as later. */
    private void warmUp() {
        if (sWarmedUp) return;
        sWarmedUp = true;
        java.util.ArrayDeque<Runnable> steps = new java.util.ArrayDeque<>();
        steps.add(() -> TabBarPopup.rehearseWindow(mActivity));
        steps.add(() -> {
            TabBarPopup sheet = new TabBarPopup(mActivity, null);
            fillToolsSheet(sheet);
            sheet.rehearse();
        });
        steps.addAll(SettingsPanels.pages(mActivity));
        mHandler.postDelayed(() -> warmUpNext(steps), WARM_UP_DELAY_MS);
    }

    private void warmUpNext(java.util.ArrayDeque<Runnable> steps) {
        if (steps.isEmpty() || mActivity.isFinishing() || mActivity.isDestroyed()) return;
        if (!mActivity.isVisible() || TabBarPopup.isAnyShowing()) {
            mHandler.postDelayed(() -> warmUpNext(steps), WARM_UP_DELAY_MS);
            return;
        }
        // One at a time and only when the main thread has nothing to do, so typing isn't held up
        Looper.myQueue().addIdleHandler(() -> {
            if (!TabBarPopup.isAnyShowing()) TabBarPopup.rehearse(steps.remove());
            mHandler.postDelayed(() -> warmUpNext(steps), WARM_UP_PAUSE_MS);
            return false;
        });
    }

    private void styleKey(View key, Drawable background) {
        styleKey(key, background, ExtraKeysStyle.KEY_TEXT_COLOR);
    }

    private void styleKey(View key, Drawable background, int iconColor) {
        key.setBackground(ExtraKeysStyle.keyRipple(mActivity, background, iconColor));
        if (key instanceof ImageView)
            ((ImageView) key).setImageTintList(ColorStateList.valueOf(iconColor));
    }

    /** A key that lights up while something is on, with a status dot or 0 for none. */
    private void styleToggleKey(View key, boolean on, int dotColor) {
        Drawable cap = on ? ExtraKeysStyle.keyBackground(mActivity, ExtraKeysStyle.ACCENT_COLOR, 0) : keycap();
        styleKey(key, dotColor == 0 ? cap : withDot(cap, dotColor, 6),
            on ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR);
    }

    /** {@code key} with a dot in its top corner. */
    private Drawable withDot(Drawable key, int color, int sizeDp) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{key, dot});
        int size = Math.round(ExtraKeysStyle.dp(mActivity, sizeDp));
        int end = ExtraKeysStyle.insetHorizontalPx(mActivity) + Math.round(ExtraKeysStyle.dp(mActivity, 3));
        int top = ExtraKeysStyle.insetVerticalPx(mActivity) + Math.round(ExtraKeysStyle.dp(mActivity, 3));
        layers.setLayerGravity(1, Gravity.TOP | Gravity.END);
        layers.setLayerSize(1, size, size);
        layers.setLayerInset(1, 0, top, end, 0);
        return layers;
    }

    private Drawable keycap() {
        return ExtraKeysStyle.keyBackground(mActivity, ExtraKeysStyle.REST_COLOR, 0);
    }

    /** The text field on the extra keys' second page. */
    public static void styleTextInput(EditText input) {
        input.setBackground(ExtraKeysStyle.keyBackground(input.getContext(), ExtraKeysStyle.KEY_COLOR, 0));
        input.setTextColor(ExtraKeysStyle.KEY_TEXT_COLOR);
        input.setHighlightColor(ExtraKeysStyle.withAlpha(ExtraKeysStyle.ACCENT_COLOR, 0x66));
        int side = Math.round(ExtraKeysStyle.dp(input.getContext(), 16));
        input.setPadding(side, 0, side, 0);
    }

    /** Draw everything with the current {@link ExtraKeysStyle} colors. */
    public void restyle() {
        mBarRoot.setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);
        mBottomBar.setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);
        mDivider.setBackgroundColor(ExtraKeysStyle.BORDER_COLOR);
        mActivity.getTerminalToolbarViewPager().setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);
        com.termux.view.textselection.TextSelectionHandleView.setColor(ExtraKeysStyle.ACCENT_COLOR);
        EditText textInput = mActivity.findViewById(R.id.terminal_toolbar_text_input);
        if (textInput != null) styleTextInput(textInput);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            GradientDrawable thumb = new GradientDrawable();
            thumb.setColor(ExtraKeysStyle.withAlpha(ExtraKeysStyle.KEY_HINT_TEXT_COLOR, 0x80));
            thumb.setCornerRadius(ExtraKeysStyle.dp(mActivity, 2));
            thumb.setSize(Math.round(ExtraKeysStyle.dp(mActivity, 4)), 0);
            mActivity.getTerminalView().setVerticalScrollbarThumbDrawable(thumb);
        }
        styleKey(mSshButton, keycap());
        styleKey(mPasteImageButton, keycap());
        styleKey(mNewSessionButton, keycap());
        styleKey(mSnippetsButton, keycap());
        styleKey(mAskAiButton, keycap());
        mClaudeUsageController.applyButton();
        applyFeatures();
    }

    /** Show or hide keys according to the enabled features and redraw the tabs. */
    public void applyFeatures() {
        mClaudeUsageButton.setVisibility(TabBarFeatures.isEnabled(mActivity, TabBarFeatures.CLAUDE_USAGE) ? View.VISIBLE : View.GONE);
        mSshButton.setVisibility(TabBarFeatures.isEnabled(mActivity, TabBarFeatures.SSH) ? View.VISIBLE : View.GONE);
        mPasteImageButton.setVisibility(TabBarFeatures.isEnabled(mActivity, TabBarFeatures.PASTE_IMAGE) ? View.VISIBLE : View.GONE);
        applyLayout();
        update();
        updateToolsKey();
        refreshTools();
    }

    /**
     * Put the tabs where the setting says: in their own bar below the extra keys, which leaves the
     * upper bar to equally wide shortcuts, or in the upper bar next to a few small keys.
     */
    private void applyLayout() {
        boolean bottom = TabBarFeatures.isEnabled(mActivity, TabBarFeatures.TABS_AT_BOTTOM);
        TermuxSessionsTabBarView bar = bottom ? mBottomBar : mBarRoot;
        if (mTabsScroll.getParent() != bar) {
            ((ViewGroup) mTabsScroll.getParent()).removeView(mTabsScroll);
            bar.addView(mTabsScroll, 0);
        }
        // + stays in place while the tabs scroll in their own bar, and follows the last tab in the shared one
        ViewGroup newSessionParent = bottom ? mBottomBar : (ViewGroup) mTabsContainer.getParent();
        if (mNewSessionButton.getParent() != newSessionParent) {
            ((ViewGroup) mNewSessionButton.getParent()).removeView(mNewSessionButton);
            newSessionParent.addView(mNewSessionButton);
        }
        RowOrder.apply(mActivity);
        mBottomBar.setVisibility(bottom ? View.VISIBLE : View.GONE);
        mDivider.setVisibility(bottom ? View.GONE : View.VISIBLE);
        // update() allows swipes on the bar with the tabs
        mBarRoot.setSwipeEnabled(false);
        mBottomBar.setSwipeEnabled(false);

        showShortcut(mVpnButton, bottom, TabBarFeatures.VPN, TabBarFeatures.KEY_VPN);
        showShortcut(mForwardsButton, bottom, TabBarFeatures.FORWARDS, TabBarFeatures.KEY_FORWARDS);
        showShortcut(mSnippetsButton, bottom, TabBarFeatures.SNIPPETS, TabBarFeatures.KEY_SNIPPETS);
        showShortcut(mAskAiButton, bottom, TabBarFeatures.AI, TabBarFeatures.KEY_ASK_AI);

        for (View key : new View[]{mClaudeUsageButton, mSshButton, mPasteImageButton, mVpnButton, mForwardsButton,
            mSnippetsButton, mAskAiButton, mToolsButton}) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) key.getLayoutParams();
            params.width = bottom ? 0 : Math.round(ExtraKeysStyle.dp(mActivity, key == mClaudeUsageButton ? 40 : 36));
            params.weight = bottom ? 1 : 0;
            key.setLayoutParams(params);
        }
    }

    private void showShortcut(View key, boolean bottom, String feature, String shortcut) {
        key.setVisibility(bottom && TabBarFeatures.isEnabled(mActivity, feature) && TabBarFeatures.isEnabled(mActivity, shortcut)
            ? View.VISIBLE : View.GONE);
    }

    /** Close the sheet on top, for Back. Returns whether there was one. */
    public static boolean closeTopSheet() {
        return TabBarPopup.closeTop();
    }

    /** VPN or forwards state changed: update the tools key's dot and an open tools sheet. */
    private void onToolsStateChanged() {
        updateToolsKey();
        refreshTools();
    }

    /**
     * Light up the VPN and forwards keys. The tools key gets a small dot for those without a visible key:
     * red if a forward failed, amber while the VPN connects, accent when the VPN or a forward is on.
     */
    private void updateToolsKey() {
        VpnToggleController.State vpnState = mVpnToggleController.getState();
        ((ImageView) mVpnButton).setImageResource(vpnState == VpnToggleController.State.ON ? R.drawable.ic_tb_vpn_on : R.drawable.ic_tb_vpn);
        styleToggleKey(mVpnButton, vpnState == VpnToggleController.State.ON,
            vpnState == VpnToggleController.State.CONNECTING ? ExtraKeysStyle.WARN_COLOR : 0);
        styleToggleKey(mForwardsButton, mForwardsController.getActiveCount() > 0,
            mForwardsController.hasPendingFailure() ? ExtraKeysStyle.ERROR_COLOR : 0);

        boolean vpn = TabBarFeatures.isEnabled(mActivity, TabBarFeatures.VPN) && mVpnButton.getVisibility() != View.VISIBLE;
        boolean forwards = TabBarFeatures.isEnabled(mActivity, TabBarFeatures.FORWARDS) && mForwardsButton.getVisibility() != View.VISIBLE;

        int dotColor = 0;
        if (forwards && mForwardsController.hasPendingFailure()) dotColor = ExtraKeysStyle.ERROR_COLOR;
        else if (vpn && vpnState == VpnToggleController.State.CONNECTING) dotColor = ExtraKeysStyle.WARN_COLOR;
        else if ((vpn && vpnState == VpnToggleController.State.ON) || (forwards && mForwardsController.getActiveCount() > 0))
            dotColor = ExtraKeysStyle.ACCENT_COLOR;

        styleToggleKey(mToolsButton, false, dotColor);
    }

    /** Open or close the tools sheet, for the DRAWER extra key and Ctrl+Alt+arrows that used to open the drawer. */
    public void toggleToolsSheet() {
        if (isToolsSheetShowing()) mToolsSheet.dismiss();
        else showToolsSheet();
    }

    public boolean isToolsSheetShowing() {
        return mToolsSheet != null && mToolsSheet.isShowing();
    }

    /** Long-press + : a named session, or a failsafe one for when the shell setup won't start. */
    private void showNewSessionMenu(View anchor) {
        TabBarPopup menu = new TabBarPopup(mActivity, mActivity.getString(R.string.action_new_session));
        menu.addLinkRow(R.drawable.ic_tb_add, mActivity.getString(R.string.action_new_named_session), null, () -> {
            menu.navigate(() -> showNewSessionMenu(mNewSessionButton), this::showNewNamedSession);
        });
        menu.addLinkRow(R.drawable.ic_tb_terminal, mActivity.getString(R.string.action_failsafe_session), mActivity.getString(R.string.msg_failsafe_desc), () -> {
            menu.dismiss();
            TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
            if (client != null) client.addNewSession(true, "Failsafe");
        });
        menu.addFooter(mActivity.getString(R.string.msg_failsafe_shortcut));
        menu.show(anchor);
    }

    private void showNewNamedSession() {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_create_named_session));
        EditText[] holder = new EditText[1];
        Runnable create = () -> {
            String name = holder[0].getText().toString().trim();
            panel.dismiss();
            TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
            if (client == null) return;
            TerminalSession session = client.addNewSession(false, name.isEmpty() ? null : name, null, null, null);
            // A name the user chose shows instead of the default tab emoji
            if (session != null && !name.isEmpty()) {
                SessionMeta.markRenamed(session, true);
                update();
            }
        };
        holder[0] = panel.addInput(mActivity.getString(R.string.msg_rename_session_hint), null, false, create);
        panel.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(mActivity.getString(R.string.action_create), TabBarPopup.Button.PRIMARY, create));
        panel.showModal(true, holder[0]);
    }

    /** The sheet behind the tools key: tiles for the everyday tools, then a list of settings. */
    private void showToolsSheet() {
        TabBarPopup sheet = new TabBarPopup(mActivity, null);
        mToolsSheet = sheet;
        sheet.setOnDismiss(() -> { if (mToolsSheet == sheet) mToolsSheet = null; });
        fillToolsSheet(sheet);
        sheet.setOnSheetResize(this::refreshTools);
        sheet.show(mToolsButton);
        checkClaudeBell();
    }

    /** Find Claude accounts not set to ring the terminal bell, off the main thread, then refresh the sheet. */
    private void checkClaudeBell() {
        mProbeExecutor.execute(() -> {
            List<String> missing = new java.util.ArrayList<>();
            for (ClaudeUsage.Account account : ClaudeUsage.discoverAccounts(TermuxConstants.TERMUX_HOME_DIR_PATH)) {
                if (!ringsBell(account)) missing.add(account.command());
            }
            mHandler.post(() -> {
                if (missing.equals(mClaudeWithoutBell)) return;
                mClaudeWithoutBell = missing;
                refreshTools();
            });
        });
    }

    /** Whether Claude Code for this account sends a terminal bell when it needs input. */
    private static boolean ringsBell(ClaudeUsage.Account account) {
        // The default account keeps its settings in ~/.claude.json, others inside their folder
        java.io.File config = "personal".equals(account.name) || account.configDir.getName().equals(".claude")
            ? new java.io.File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".claude.json")
            : new java.io.File(account.configDir, ".claude.json");
        if (!config.isFile()) return true; // Never set up, nothing to tell
        try {
            String json = new String(java.nio.file.Files.readAllBytes(config.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            String channel = new org.json.JSONObject(json).optString("preferredNotifChannel", "");
            return "terminal_bell".equals(channel) || "iterm2_with_bell".equals(channel);
        } catch (Exception e) {
            return true;
        }
    }

    /** How to make Claude ring the bell, so its prompts mark tabs with a red dot. */
    private void showClaudeBellHelp() {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_claude_bell));
        panel.addMessage(TabBarPopup.Kind.INFO, mActivity.getString(R.string.msg_claude_bell_why), null, null);
        panel.addOutput(mActivity.getString(R.string.msg_claude_bell_steps, TextUtils.join(", ", mClaudeWithoutBell)));
        panel.addButtons(new TabBarPopup.Button(mActivity.getString(R.string.action_ok), TabBarPopup.Button.PRIMARY, panel::dismiss));
        panel.showModal(true, null);
    }

    /** Rebuild an open tools sheet, so its VPN and forwards rows stay current. */
    private void refreshTools() {
        TabBarPopup sheet = mToolsSheet;
        if (sheet == null || !sheet.isShowing()) return;
        sheet.clearRows();
        fillToolsSheet(sheet);
        sheet.relayout();
    }

    private void fillToolsSheet(TabBarPopup sheet) {
        List<TabBarPopup.Tile> tiles = new java.util.ArrayList<>();
        if (TabBarFeatures.isEnabled(mActivity, TabBarFeatures.VPN)) {
            VpnToggleController.State state = mVpnToggleController.getState();
            boolean connecting = state == VpnToggleController.State.CONNECTING;
            tiles.add(new TabBarPopup.Tile(state == VpnToggleController.State.ON ? R.drawable.ic_tb_vpn_on : R.drawable.ic_tb_vpn, mActivity.getString(R.string.feature_vpn),
                mActivity.getString(connecting ? R.string.tile_vpn_connecting
                    : state == VpnToggleController.State.ON ? R.string.tile_vpn_on : R.string.tile_off), () -> {
                    sheet.navigate(this::showToolsSheet, () -> mVpnToggleController.toggle());
                }).toggle().on(state == VpnToggleController.State.ON).dot(connecting ? ExtraKeysStyle.WARN_COLOR : 0));
        }

        if (TabBarFeatures.isEnabled(mActivity, TabBarFeatures.FORWARDS)) {
            int active = mForwardsController.getActiveCount();
            boolean failed = mForwardsController.hasPendingFailure();
            tiles.add(new TabBarPopup.Tile(R.drawable.ic_tb_forwards, mActivity.getString(R.string.tile_forwards),
                failed ? mActivity.getString(R.string.tile_forwards_failed)
                    : active > 0 ? mActivity.getResources().getQuantityString(R.plurals.msg_tools_forwards_active, active, active)
                    : mActivity.getString(R.string.tile_off), () -> {
                    sheet.navigate(this::showToolsSheet, () -> mForwardsController.open());
                }).on(active > 0).dot(failed ? ExtraKeysStyle.ERROR_COLOR : 0));
        }

        if (TabBarFeatures.isEnabled(mActivity, TabBarFeatures.SNIPPETS)) {
            tiles.add(new TabBarPopup.Tile(R.drawable.ic_tb_snippets, mActivity.getString(R.string.feature_snippets), null, () -> {
                sheet.navigate(this::showToolsSheet, () -> showSnippetsPopup(mToolsButton));
            }));
        }

        if (ClaudeAiPanels.isEnabled(mActivity)) {
            tiles.add(new TabBarPopup.Tile(R.drawable.ic_tb_ai, mActivity.getString(R.string.tile_ask_ai), null, () -> {
                sheet.navigate(this::showToolsSheet, () -> ClaudeAiPanels.command(mActivity, mActivity.getCurrentSession()));
            }));
        }

        tiles.add(new TabBarPopup.Tile(R.drawable.ic_tb_keyboard, mActivity.getString(R.string.tile_keyboard), null, () -> {
            // The sheet already closed the keyboard, so closing it only takes not opening it again
            boolean wasOpen = TabBarPopup.takeKeyboard();
            sheet.dismiss();
            TermuxTerminalViewClient viewClient = mActivity.getTermuxTerminalViewClient();
            if (viewClient != null && (!wasOpen || mActivity.getProperties().shouldEnableDisableSoftKeyboardOnToggle()))
                viewClient.onToggleSoftKeyboardRequest();
        }));

        boolean extraKeys = mActivity.isTerminalToolbarShown();
        tiles.add(new TabBarPopup.Tile(R.drawable.ic_tb_extra_keys, mActivity.getString(R.string.action_tools_extra_keys),
            mActivity.getString(extraKeys ? R.string.tile_on : R.string.tile_off), () -> {
                mActivity.toggleTerminalToolbar();
                refreshTools();
            }).toggle().on(extraKeys));
        sheet.addTiles(tiles);

        if (!mClaudeWithoutBell.isEmpty()) {
            sheet.addLinkRow(R.drawable.ic_tb_bell, mActivity.getString(R.string.title_claude_bell),
                mActivity.getString(R.string.msg_tools_claude_bell, TextUtils.join(", ", mClaudeWithoutBell)), () -> {
                    sheet.navigate(this::showToolsSheet, () -> showClaudeBellHelp());
                });
        }
        addToolsLink(sheet, R.drawable.ic_tb_emoji, R.string.title_tab_emojis, this::showTabEmojisList);
        addToolsLink(sheet, R.drawable.ic_tb_edit, R.string.action_edit_extra_keys, () -> ExtraKeysEditor.show(mActivity));
        addToolsLink(sheet, R.drawable.ic_tb_share, R.string.action_settings_export_row, () -> SettingsTransfer.showExport(mActivity));
        addToolsLink(sheet, R.drawable.ic_tb_import, R.string.action_settings_import_row, () -> SettingsTransfer.startImport(mActivity));
        addToolsLink(sheet, R.drawable.ic_tb_settings, R.string.action_tabbar_settings, () -> SettingsPanels.show(mActivity));
    }

    private void addToolsLink(TabBarPopup sheet, int icon, int label, Runnable open) {
        sheet.addLinkRow(icon, mActivity.getString(label), null, () -> {
            sheet.navigate(this::showToolsSheet, open);
        });
    }

    /** Start refreshing the VPN and forwards state while the activity is visible. */
    public void onStart() {
        mVpnToggleController.startPolling();
    }

    public void onStop() {
        TabBarPopup.dismissAll();
        mVpnToggleController.stopPolling();
        mHandler.removeCallbacks(mSaveRunnable);
        saveSessions();
        KeyUsageLog.flush();
    }

    private void saveSessions() {
        SessionRestore.save(mActivity, mSessions);
    }

    /**
     * The width of each tab in the bottom bar: all of them fit up to {@link #MAX_FITTED_TABS}, and
     * with more the row scrolls and half of the next tab shows that it does.
     */
    static int tabWidth(int available, int count) {
        return count > MAX_FITTED_TABS ? Math.round(available / (MAX_FITTED_TABS + 0.5f)) : available / Math.max(1, count);
    }

    /** Rebuild the tabs from the current sessions list. Must be called on the main thread. */
    public void update() {
        int count = mSessions.size();
        mBarRoot.setVisibility(View.VISIBLE);
        mTabsContainer.removeAllViews();

        TerminalSession current = mActivity.getCurrentSession();
        float density = mActivity.getResources().getDisplayMetrics().density;
        int padding = Math.round(4 * density);
        View currentTab = null;
        int tabWidth = Math.round(TAB_WIDTH_DP * density);
        if (mTabsScroll.getParent() == mBottomBar) {
            int barWidth = mBottomBar.getWidth() > 0 ? mBottomBar.getWidth() : mActivity.getResources().getDisplayMetrics().widthPixels;
            tabWidth = tabWidth(barWidth - mNewSessionButton.getLayoutParams().width, count);
        }

        for (int i = 0; i < count; i++) {
            TermuxSession termuxSession = mSessions.get(i);
            TerminalSession session = termuxSession == null ? null : termuxSession.getTerminalSession();
            if (session == null) continue;

            TextView tab = new TextView(mActivity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                tabWidth, LinearLayout.LayoutParams.MATCH_PARENT);
            tab.setLayoutParams(params);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(padding, 0, padding, 0);
            tab.setSingleLine(true);
            tab.setEllipsize(TextUtils.TruncateAt.END);
            String emoji = getTabEmoji(session);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, emoji != null ? 16 : 13);
            tab.setText(emoji != null ? emoji : getTabTitle(i, session));

            boolean isCurrent = session == current;
            boolean changed = mShownCurrent != null && isCurrent != (session == mShownCurrent);
            tab.setBackground(ExtraKeysStyle.keyRipple(mActivity, getTabBackground(isCurrent, changed, SessionAttention.has(session)),
                ExtraKeysStyle.KEY_TEXT_COLOR));
            tab.setTypeface(null, isCurrent ? Typeface.BOLD : Typeface.NORMAL);

            boolean running = session.isRunning();
            if (running)
                tab.setPaintFlags(tab.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            else
                tab.setPaintFlags(tab.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);

            int textColor = isCurrent ? ExtraKeysStyle.ON_SOFT_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_HINT_TEXT_COLOR;
            if (!running && session.getExitStatus() != 0) textColor = ExtraKeysStyle.ERROR_COLOR;
            tab.setTextColor(textColor);

            tab.setOnClickListener(v -> {
                TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
                if (client != null) client.setCurrentSession(session);
            });
            tab.setOnLongClickListener(v -> {
                showTabMenu(v, session);
                return true;
            });

            mTabsContainer.addView(tab);
            if (isCurrent) currentTab = tab;
        }

        mShownCurrent = current;

        // Keep the current tab in view, and let swipes switch sessions only while nothing scrolls
        final View shownTab = currentTab;
        mTabsScroll.post(() -> {
            View content = mTabsScroll.getChildAt(0);
            boolean overflows = content != null && content.getWidth() > mTabsScroll.getWidth();
            ((TermuxSessionsTabBarView) mTabsScroll.getParent()).setSwipeEnabled(!overflows);
            if (overflows && shownTab != null) {
                int left = shownTab.getLeft();
                int right = shownTab.getRight();
                int scroll = mTabsScroll.getScrollX();
                int width = mTabsScroll.getWidth();
                if (left < scroll) mTabsScroll.smoothScrollTo(left, 0);
                else if (right > scroll + width) mTabsScroll.smoothScrollTo(right - width, 0);
            }
        });

        mHandler.removeCallbacks(mSaveRunnable);
        mHandler.postDelayed(mSaveRunnable, SAVE_DEBOUNCE_MS);
    }

    /**
     * A tab's background: a keycap filled with the soft accent for the current tab, dim for the others, plus a red dot in the top corner when the session needs attention.
     */
    private Drawable getTabBackground(boolean isCurrent, boolean changed, boolean attention) {
        Drawable key = ExtraKeysStyle.keyBackground(mActivity,
            isCurrent ? ExtraKeysStyle.SOFT_ACCENT_COLOR : ExtraKeysStyle.REST_COLOR, 0);
        if (changed) key = TabBarPopup.fade(ExtraKeysStyle.keyBackground(mActivity,
            isCurrent ? ExtraKeysStyle.REST_COLOR : ExtraKeysStyle.SOFT_ACCENT_COLOR, 0), key);
        return attention ? withDot(key, ExtraKeysStyle.ERROR_COLOR, 7) : key;
    }

    /**
     * The emoji to show as the whole tab label, or {@code null} for the usual title. A name the
     * user gave the tab wins, then the SSH host's emoji, then the default emoji for local tabs.
     */
    private String getTabEmoji(TerminalSession session) {
        if (SessionMeta.isRenamed(session)) return null;
        SessionMeta meta = SessionMeta.get(session);
        if (meta != null) return TabEmojis.getHost(mActivity, meta.host);
        return TabEmojis.getDefault(mActivity);
    }

    /**
     * The emoji picker: a quick-pick grid (one tap saves), a field for any other emoji with the
     * keyboard open, and Clear. With {@code fromList} choosing goes back to the list of tab emojis. {@code save} gets the new emoji, or null to clear it.
     */
    private void showEmojiPicker(String title, String scope, String current, boolean fromList, java.util.function.Consumer<String> save) {
        TabBarPopup panel = new TabBarPopup(mActivity, title);
        panel.addFooter(scope);
        Runnable[] done = new Runnable[1];
        java.util.function.Consumer<String> pick = emoji -> {
            save.accept(emoji);
            if (fromList) panel.cancel();
            else panel.dismiss();
            update();
        };
        panel.addGrid(QUICK_EMOJIS, 8, pick);
        EditText input = panel.addInput(mActivity.getString(R.string.msg_emoji_hint), current, false,
            () -> done[0].run());
        done[0] = () -> pick.accept(input.getText().toString());
        panel.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_clear), TabBarPopup.Button.TEXT, () -> pick.accept(null)),
            new TabBarPopup.Button(mActivity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(mActivity.getString(R.string.action_save), TabBarPopup.Button.PRIMARY, () -> done[0].run()));
        panel.showModal(true, input);
    }

    /** Picker for the emoji of every tab of an SSH host. */
    private void showHostEmojiPicker(String host, boolean fromList) {
        showEmojiPicker(mActivity.getString(R.string.title_host_emoji, host),
            mActivity.getString(R.string.msg_emoji_scope_host, host), TabEmojis.getHost(mActivity, host), fromList,
            emoji -> TabEmojis.setHost(mActivity, host, emoji));
    }

    /** Picker for the emoji of every local tab. */
    private void showDefaultEmojiPicker(boolean fromList) {
        showEmojiPicker(mActivity.getString(R.string.title_default_tab_emoji),
            mActivity.getString(R.string.msg_emoji_scope_local), TabEmojis.getDefault(mActivity), fromList,
            emoji -> TabEmojis.setDefault(mActivity, emoji));
    }

    /** All tab emojis in one place: local tabs, then every SSH host. */
    private void showTabEmojisList() {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_tab_emojis));
        String none = mActivity.getString(R.string.msg_emoji_none);
        String local = TabEmojis.getDefault(mActivity);
        panel.addLinkRow((local != null ? local + "  " : "") + mActivity.getString(R.string.label_local_tabs),
            local != null ? null : none, () ->
                panel.navigate(this::showTabEmojisList, () -> showDefaultEmojiPicker(true)));
        List<SshConfigHosts.HostEntry> hosts = SshConfigHosts.read();
        if (!hosts.isEmpty()) panel.addHeader(mActivity.getString(R.string.label_ssh_hosts));
        for (SshConfigHosts.HostEntry host : hosts) {
            String emoji = TabEmojis.getHost(mActivity, host.alias);
            panel.addLinkRow((emoji != null ? emoji + "  " : "") + host.alias, emoji != null ? null : none, () ->
                panel.navigate(this::showTabEmojisList, () -> showHostEmojiPicker(host.alias, true)));
        }
        panel.show(mToolsButton);
    }

    private static String getTabTitle(int index, TerminalSession session) {
        String name = session.mSessionName;
        String title = session.getTitle();
        String label = !TextUtils.isEmpty(name) ? name : (!TextUtils.isEmpty(title) ? title : "");
        return (index + 1) + (label.isEmpty() ? "" : " " + label);
    }

    private void openEditor(String name, String path) {
        TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
        if (client != null) client.addNewEditorSession(name, path);
    }

    /** Show the hosts from ~/.ssh/config with reachability dots and a tmux shortcut. */
    private void showSshHostsPopup(View anchor) {
        List<SshConfigHosts.HostEntry> hosts = SshConfigHosts.read();
        TabBarPopup popup = new TabBarPopup(mActivity, mActivity.getString(R.string.title_ssh_hosts));
        popup.addHeaderAction(R.drawable.ic_tb_edit, mActivity.getString(R.string.action_edit_file, "~/.ssh/config"), () -> {
            popup.dismiss();
            openEditor("ssh config", TermuxConstants.TERMUX_HOME_DIR_PATH + "/.ssh/config");
        });

        if (hosts.isEmpty()) {
            popup.addEmpty(R.drawable.ic_tb_ssh, mActivity.getString(R.string.title_no_ssh_hosts), mActivity.getString(R.string.msg_no_ssh_hosts),
                mActivity.getString(R.string.action_add_hosts), () -> {
                    popup.dismiss();
                    openEditor("ssh config", TermuxConstants.TERMUX_HOME_DIR_PATH + "/.ssh/config");
                });
            popup.show(anchor);
            return;
        }

        boolean probe = TabBarFeatures.isEnabled(mActivity, TabBarFeatures.SSH_REACHABILITY);
        for (SshConfigHosts.HostEntry host : hosts) {
            String emoji = TabEmojis.getHost(mActivity, host.alias);
            TabBarPopup.Row row = popup.addRow((emoji != null ? emoji + "  " : "") + host.alias, host.describe(), probe, "tmux",
                () -> openSsh(popup, host, false), null,
                () -> openSsh(popup, host, true));
            if (probe) {
                mProbeExecutor.execute(() -> {
                    SshConfigHosts.Reachability reachability = SshConfigHosts.probe(host);
                    mHandler.post(() -> {
                        row.setDotColor(getReachabilityColor(reachability));
                        if (reachability == SshConfigHosts.Reachability.NEEDS_VPN)
                            row.setSubtitle(host.describe() + " · " + mActivity.getString(R.string.msg_ssh_needs_vpn_short), ExtraKeysStyle.WARN_COLOR);
                    });
                });
            }
        }
        popup.addFooter(mActivity.getString(R.string.msg_ssh_hint));
        popup.show(anchor);
    }

    private static int getReachabilityColor(SshConfigHosts.Reachability reachability) {
        switch (reachability) {
            case REACHABLE: return ExtraKeysStyle.OK_COLOR;
            case UNREACHABLE: return ExtraKeysStyle.ERROR_COLOR;
            case NEEDS_VPN: return ExtraKeysStyle.WARN_COLOR;
            default: return ExtraKeysStyle.DISABLED_TEXT_COLOR;
        }
    }

    /**
     * Open an SSH host. If it goes through the VPN and that is off, the popup asks first whether
     * to connect it.
     */
    private void openSsh(TabBarPopup popup, SshConfigHosts.HostEntry host, boolean tmux) {
        TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
        if (client == null) return;

        Runnable open = () -> client.addNewSshSession(host.alias, tmux);
        if (host.getLocalSocksPort() <= 0 || mVpnToggleController.isOn()) {
            popup.dismiss();
            open.run();
            return;
        }

        popup.navigate(() -> showSshHostsPopup(mSshButton), () -> askForVpn(host.alias, open));
    }

    /** Ask whether to connect the VPN before opening a host that goes through it. */
    private void askForVpn(String host, Runnable open) {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_ssh_needs_vpn));
        panel.addText(mActivity.getString(R.string.msg_ssh_needs_vpn, host));
        panel.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_open_anyway), TabBarPopup.Button.TEXT, () -> {
                panel.dismiss();
                open.run();
            }),
            new TabBarPopup.Button(mActivity.getString(R.string.action_connect_vpn), TabBarPopup.Button.PRIMARY, () ->
                panel.navigate(() -> askForVpn(host, open), () -> mVpnToggleController.connectThen(open))));
        panel.show(mToolsButton);
    }

    /** Show the saved commands from ~/.termux/snippets. Tapping types a command, ▶ runs it. */
    private void showSnippetsPopup(View anchor) {
        List<Snippets.Snippet> snippets = Snippets.read();
        TabBarPopup popup = new TabBarPopup(mActivity, mActivity.getString(R.string.title_snippets));
        Runnable edit = () -> {
            popup.dismiss();
            Snippets.createExample();
            openEditor("snippets", Snippets.PATH);
        };
        popup.addHeaderAction(R.drawable.ic_tb_edit, mActivity.getString(R.string.action_edit_file, Snippets.DISPLAY_PATH), edit);

        if (snippets.isEmpty()) {
            popup.addEmpty(R.drawable.ic_tb_snippets, mActivity.getString(R.string.title_snippets_empty), mActivity.getString(R.string.msg_snippets_empty),
                mActivity.getString(R.string.action_create_list), edit);
        } else {
            for (Snippets.Snippet snippet : snippets) {
                popup.addRow(snippet.label, snippet.label.equals(snippet.command) ? null : snippet.command, false,
                    mActivity.getString(R.string.action_run),
                    () -> { popup.dismiss(); typeIntoCurrentSession(snippet.command, false); }, null,
                    () -> { popup.dismiss(); typeIntoCurrentSession(snippet.command, true); });
            }
            popup.addFooter(mActivity.getString(R.string.msg_snippets_hint));
        }
        popup.show(anchor);
    }

    private void typeIntoCurrentSession(String command, boolean run) {
        TerminalSession session = mActivity.getCurrentSession();
        if (session == null || !session.isRunning()) return;
        session.write(run ? command + "\r" : command);
    }

    /** The long-press menu of a tab: rename, reconnect (SSH tabs) and close. */
    private void showTabMenu(View anchor, TerminalSession session) {
        int index = indexOf(session);
        TabBarPopup popup = new TabBarPopup(mActivity, getTabTitle(index, session));
        // The tab's own view may be gone by then
        Runnable reopen = () -> showTabMenu(mToolsButton, session);
        SessionMeta tabMeta = SessionMeta.get(session);
        String tabEmoji = tabMeta != null ? TabEmojis.getHost(mActivity, tabMeta.host) : TabEmojis.getDefault(mActivity);
        popup.addLinkRow(R.drawable.ic_tb_emoji, (tabEmoji != null ? tabEmoji + "  " : "") + mActivity.getString(R.string.action_tab_emoji),
            tabMeta != null ? mActivity.getString(R.string.msg_emoji_menu_host, tabMeta.host)
                : mActivity.getString(R.string.msg_emoji_menu_local), () -> {
                popup.navigate(reopen, () -> {
                    if (tabMeta != null) showHostEmojiPicker(tabMeta.host, false);
                    else showDefaultEmojiPicker(false);
                });
            });
        if (ClaudeAiPanels.isEnabled(mActivity)) {
            popup.addLinkRow(R.drawable.ic_tb_ai, mActivity.getString(R.string.action_ai_explain), mActivity.getString(R.string.msg_ai_explain_desc), () -> {
                popup.navigate(reopen, () -> ClaudeAiPanels.explain(mActivity, session));
            });
            int saved = AiHistory.list(mActivity, session).size();
            if (saved > 0) {
                popup.addLinkRow(R.drawable.ic_tb_document, mActivity.getString(R.string.action_ai_history, saved), mActivity.getString(R.string.msg_ai_history_desc), () -> {
                    popup.navigate(reopen, () -> ClaudeAiPanels.showHistory(mActivity, session, this::update));
                });
            }
            if (!SessionMeta.isRenamed(session)) {
                popup.addLinkRow(R.drawable.ic_tb_ai, mActivity.getString(R.string.action_ai_name), mActivity.getString(R.string.msg_ai_name_desc), () -> {
                    popup.navigate(reopen, () -> ClaudeAiPanels.name(mActivity, session, this::update));
                });
            }
        }
        popup.addLinkRow(R.drawable.ic_tb_edit, mActivity.getString(R.string.action_rename_session), null, () -> {
            popup.navigate(reopen, () -> showRename(session));
        });
        SessionMeta meta = SessionMeta.get(session);
        if (meta != null) {
            popup.addLinkRow(R.drawable.ic_tb_refresh, mActivity.getString(R.string.action_reconnect), mActivity.getString(R.string.msg_reconnect_desc), () -> {
                popup.dismiss();
                TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
                if (client == null) return;
                client.addNewSshSession(meta.host, meta.tmux);
                closeSession(session);
            });
        }
        popup.addLinkRow(R.drawable.ic_tb_close, mActivity.getString(R.string.action_close_session), null, () -> {
            if (!session.isRunning()) {
                popup.dismiss();
                closeSession(session);
                return;
            }
            popup.navigate(reopen, () -> confirmClose(session));
        });
        popup.show(anchor);
    }

    /** Ask before closing a tab that is still running something. */
    private void confirmClose(TerminalSession session) {
        String name = tabName(session);
        TabBarPopup.question(mActivity, name == null ? mActivity.getString(R.string.title_close_this_tab) : mActivity.getString(R.string.title_close_tab, name),
            mActivity.getString(R.string.msg_close_session_confirm), mActivity.getString(R.string.action_close_session), true,
            () -> closeSession(session)).show(mToolsButton);
    }

    /** What the user knows a tab by, like its host with its emoji, or null if it has no name. */
    private String tabName(TerminalSession session) {
        SessionMeta meta = SessionMeta.get(session);
        String name = SessionMeta.isRenamed(session) || meta == null ? session.mSessionName : meta.host;
        if (TextUtils.isEmpty(name)) return null;
        String emoji = getTabEmoji(session);
        return emoji != null ? emoji + " " + name : name;
    }

    private int indexOf(TerminalSession session) {
        for (int i = 0; i < mSessions.size(); i++) {
            TermuxSession termuxSession = mSessions.get(i);
            if (termuxSession != null && termuxSession.getTerminalSession() == session) return i;
        }
        return 0;
    }

    private void showRename(TerminalSession session) {
        TabBarPopup panel = new TabBarPopup(mActivity, mActivity.getString(R.string.title_rename_session));
        EditText[] holder = new EditText[1];
        Runnable apply = () -> {
            session.mSessionName = holder[0].getText().toString().trim();
            SessionMeta.markRenamed(session, !session.mSessionName.isEmpty());
            panel.dismiss();
            TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
            if (client != null) client.termuxSessionListNotifyUpdated();
        };
        holder[0] = panel.addInput(mActivity.getString(R.string.msg_rename_session_hint), session.mSessionName, false, apply);
        panel.addButtons(
            new TabBarPopup.Button(mActivity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(mActivity.getString(R.string.action_rename_session_confirm), TabBarPopup.Button.PRIMARY, apply));
        panel.showModal(true, holder[0]);
    }

    private void closeSession(TerminalSession session) {
        session.finishIfRunning();
        removeWhenFinished(session, 0);
    }

    /** The session is only marked finished once its process exit is processed, so poll briefly. */
    private void removeWhenFinished(TerminalSession session, int tries) {
        TermuxTerminalSessionClient client = mActivity.getTermuxTerminalSessionClient();
        if (client == null) return;
        if (!session.isRunning()) {
            client.removeFinishedSession(session);
        } else if (tries < CLOSE_POLL_MAX_TRIES) {
            mHandler.postDelayed(() -> removeWhenFinished(session, tries + 1), CLOSE_POLL_INTERVAL_MS);
        }
    }

}
