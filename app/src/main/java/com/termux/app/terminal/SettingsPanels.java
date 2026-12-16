package com.termux.app.terminal;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;

import androidx.annotation.Nullable;

import com.termux.BuildConfig;
import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.app.models.UserAction;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.file.FileUtils;
import com.termux.shared.interact.ShareUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.models.ReportInfo;
import com.termux.shared.settings.preferences.TermuxAPIAppSharedPreferences;
import com.termux.shared.settings.preferences.TermuxAppSharedPreferences;
import com.termux.shared.settings.preferences.TermuxFloatAppSharedPreferences;
import com.termux.shared.settings.preferences.TermuxTaskerAppSharedPreferences;
import com.termux.shared.settings.preferences.TermuxWidgetAppSharedPreferences;
import com.termux.shared.settings.properties.TermuxPropertyConstants;
import com.termux.shared.termux.AndroidUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/** The Settings: a home page with a panel for each group, for the app's and termux.properties' options. */
public final class SettingsPanels {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final TermuxActivity mActivity;
    private final TermuxAppSharedPreferences mPreferences;

    private SettingsPanels(TermuxActivity activity) {
        mActivity = activity;
        mPreferences = activity.getPreferences();
    }

    public static void show(TermuxActivity activity) {
        new SettingsPanels(activity).home();
    }

    /** Each page, to build it ahead of time. None of them changes anything by being built. */
    static java.util.List<Runnable> pages(TermuxActivity activity) {
        SettingsPanels panels = new SettingsPanels(activity);
        return Arrays.asList(panels::home, panels::look, () -> Themes.showPanel(activity), panels::bar, panels::terminal,
            panels::keyboard, panels::sessions, panels::ai, panels::advanced, panels::about);
    }

    // ---- Home ----

    private void home() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.title_tabbar_features));
        page(panel, R.drawable.ic_tb_theme, R.string.settings_look,
            mActivity.getString(R.string.settings_look_desc, Themes.currentName(mActivity), mPreferences.getFontSize()), this::look);
        page(panel, R.drawable.ic_tb_tools, R.string.settings_bar, text(isOn(TabBarFeatures.TABS_AT_BOTTOM)
            ? R.string.settings_bar_desc_own : R.string.settings_bar_desc_shared), this::bar);
        page(panel, R.drawable.ic_tb_terminal, R.string.settings_terminal, text(R.string.settings_terminal_desc), this::terminal);
        page(panel, R.drawable.ic_tb_keyboard, R.string.settings_keyboard, text(R.string.settings_keyboard_desc), this::keyboard);
        page(panel, R.drawable.ic_tb_bell, R.string.settings_sessions, text(R.string.settings_sessions_desc), this::sessions);
        page(panel, R.drawable.ic_tb_ai, R.string.settings_ai, text(!isOn(TabBarFeatures.AI) ? R.string.tile_off
            : ClaudeApiKeyStore.hasKey(mActivity) ? R.string.tile_on : R.string.msg_ai_key_not_set), this::ai);
        page(panel, R.drawable.ic_tb_settings, R.string.settings_advanced, text(R.string.settings_advanced_desc), this::advanced);
        page(panel, R.drawable.ic_tb_document, R.string.settings_about, BuildConfig.VERSION_NAME, this::about);
        panel.showModal(true, null);
    }

    private void page(TabBarPopup panel, int icon, int title, String subtitle, Runnable open) {
        panel.addLinkRow(icon, text(title), subtitle, () -> panel.navigate(this::home, open));
    }

    // ---- Pages ----

    private void look() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_look));
        panel.addLinkRow(R.drawable.ic_tb_theme, text(R.string.title_theme), Themes.currentName(mActivity),
            () -> panel.navigate(this::look, () -> Themes.showPanel(mActivity)));
        panel.addLinkRow(R.drawable.ic_tb_tools, text(R.string.title_rows), text(R.string.msg_rows_desc),
            () -> panel.navigate(this::look, () -> RowOrder.showPanel(mActivity)));
        panel.addSwitchRow(text(R.string.settings_key_borders), text(R.string.settings_key_borders_desc), false, isOn(TabBarFeatures.KEY_BORDERS), checked -> {
            TabBarFeatures.prefs(mActivity).edit().putBoolean(TabBarFeatures.KEY_BORDERS, checked).apply();
            mActivity.applyTheme();
            panel.replace(this::look);
        });
        int[] sizes = TermuxAppSharedPreferences.getDefaultFontSizes(mActivity);
        panel.addStepper(text(R.string.settings_text_size), text(R.string.settings_text_size_desc), mPreferences.getFontSize(),
            sizes[1], 120, 2, sizes[0], String::valueOf, size -> {
                mPreferences.setFontSize(size);
                mActivity.getTerminalView().setTextSize(size);
            });
        panel.addStepper(text(R.string.settings_margins), null, mActivity.getProperties().getTerminalMarginHorizontal(), 0, 40, 1,
            TermuxPropertyConstants.DEFAULT_IVALUE_TERMINAL_HORIZONTAL_MARGIN, String::valueOf,
            saveNumber(TermuxPropertyConstants.KEY_TERMINAL_MARGIN_HORIZONTAL, TermuxPropertyConstants.DEFAULT_IVALUE_TERMINAL_HORIZONTAL_MARGIN));
        propertySwitch(panel, R.string.settings_fullscreen, R.string.settings_fullscreen_desc, TermuxPropertyConstants.KEY_USE_FULLSCREEN,
            mActivity.getProperties().isUsingFullScreen(), false);
        panel.showModal(true, null);
    }

    private void bar() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_bar));
        TabBarPopup.Row[] shortcuts = new TabBarPopup.Row[4];
        feature(panel, TabBarFeatures.TABS_AT_BOTTOM, R.string.feature_tabs_at_bottom, R.string.feature_tabs_at_bottom_desc, checked -> {
            for (TabBarPopup.Row row : shortcuts) row.setEnabled(checked);
        });
        panel.addHeader(text(R.string.feature_group_on_bar));
        feature(panel, TabBarFeatures.CLAUDE_USAGE, R.string.feature_claude_usage, R.string.feature_claude_usage_desc, null);
        TabBarPopup.Row[] reachability = new TabBarPopup.Row[1];
        feature(panel, TabBarFeatures.SSH, R.string.feature_ssh, R.string.feature_ssh_desc, checked -> reachability[0].setEnabled(checked));
        reachability[0] = feature(panel, TabBarFeatures.SSH_REACHABILITY, R.string.feature_ssh_reachability, R.string.feature_ssh_reachability_desc, null);
        reachability[0].setEnabled(isOn(TabBarFeatures.SSH));
        feature(panel, TabBarFeatures.PASTE_IMAGE, R.string.feature_paste_image, R.string.feature_paste_image_desc, null);

        panel.addHeader(text(R.string.feature_group_shortcuts));
        shortcuts[0] = feature(panel, TabBarFeatures.KEY_VPN, R.string.feature_vpn, 0, null);
        shortcuts[1] = feature(panel, TabBarFeatures.KEY_FORWARDS, R.string.feature_forwards, 0, null);
        shortcuts[2] = feature(panel, TabBarFeatures.KEY_SNIPPETS, R.string.feature_snippets, 0, null);
        shortcuts[3] = feature(panel, TabBarFeatures.KEY_ASK_AI, R.string.tile_ask_ai, 0, null);
        for (TabBarPopup.Row row : shortcuts) row.setEnabled(isOn(TabBarFeatures.TABS_AT_BOTTOM));

        panel.addHeader(text(R.string.feature_group_in_tools));
        feature(panel, TabBarFeatures.VPN, R.string.feature_vpn, R.string.feature_vpn_desc, null);
        feature(panel, TabBarFeatures.FORWARDS, R.string.feature_forwards, R.string.feature_forwards_desc, null);
        feature(panel, TabBarFeatures.SNIPPETS, R.string.feature_snippets, R.string.feature_snippets_desc, null);
        panel.showModal(true, null);
    }

    private void terminal() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_terminal));
        propertyChoice(panel, R.string.settings_cursor, TermuxPropertyConstants.KEY_TERMINAL_CURSOR_STYLE,
            new String[]{"block", "bar", "underline"}, R.string.settings_cursor_block, R.string.settings_cursor_bar, R.string.settings_cursor_underline);
        propertyChoice(panel, R.string.settings_blink, TermuxPropertyConstants.KEY_TERMINAL_CURSOR_BLINK_RATE,
            new String[]{"0", "900", "600", "300"}, R.string.settings_blink_off, R.string.settings_blink_slow, R.string.settings_blink_normal, R.string.settings_blink_fast);
        propertyChoice(panel, R.string.settings_bell, TermuxPropertyConstants.KEY_BELL_BEHAVIOUR,
            new String[]{"vibrate", "beep", "ignore"}, R.string.settings_bell_vibrate, R.string.settings_bell_beep, R.string.settings_bell_ignore);
        propertyChoice(panel, R.string.settings_scrollback, TermuxPropertyConstants.KEY_TERMINAL_TRANSCRIPT_ROWS,
            new String[]{"2000", "5000", "10000", "50000"}, R.string.settings_scrollback_2000, R.string.settings_scrollback_5000,
            R.string.settings_scrollback_10000, R.string.settings_scrollback_50000);
        panel.addFooter(text(R.string.settings_scrollback_desc));
        propertySwitch(panel, R.string.settings_links, R.string.settings_links_desc, TermuxPropertyConstants.KEY_TERMINAL_ONCLICK_URL_OPEN,
            mActivity.getProperties().shouldOpenTerminalTranscriptURLOnClick(), false);
        panel.addLinkRow(R.drawable.ic_tb_terminal, text(R.string.settings_folder),
            mActivity.getProperties().getDefaultWorkingDirectory().replaceFirst("^" + TermuxConstants.TERMUX_HOME_DIR_PATH, "~"),
            () -> panel.navigate(this::terminal, this::startFolder));
        panel.showModal(true, null);
    }

    private void startFolder() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_folder));
        EditText[] input = new EditText[1];
        Runnable save = () -> {
            String path = input[0].getText().toString().trim().replaceFirst("^~(?=/|$)", TermuxConstants.TERMUX_HOME_DIR_PATH);
            if (path.isEmpty()) path = TermuxConstants.TERMUX_HOME_DIR_PATH;
            if (!new File(path).isDirectory()) {
                input[0].setError(text(R.string.settings_folder_missing));
                return;
            }
            if (save(TermuxPropertyConstants.KEY_DEFAULT_WORKING_DIRECTORY, path, TermuxConstants.TERMUX_HOME_DIR_PATH)) panel.cancel();
        };
        input[0] = panel.addInput("~", mActivity.getProperties().getDefaultWorkingDirectory(), false, save);
        panel.addFooter(text(R.string.settings_folder_desc));
        panel.addButtons(new TabBarPopup.Button(text(R.string.action_save), TabBarPopup.Button.PRIMARY, save));
        panel.showModal(true, input[0]);
    }

    private void keyboard() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_keyboard));
        panel.addHeader(text(R.string.settings_keyboard_screen));
        panel.addSwitchRow(text(R.string.settings_soft_keyboard), text(R.string.settings_soft_keyboard_desc), false,
            mPreferences.isSoftKeyboardEnabled(), checked -> {
                mPreferences.setSoftKeyboardEnabled(checked);
                mActivity.reloadStyling();
            });
        panel.addSwitchRow(text(R.string.settings_soft_keyboard_hardware), text(R.string.settings_soft_keyboard_hardware_desc), false,
            mPreferences.isSoftKeyboardEnabledOnlyIfNoHardware(), checked -> {
                mPreferences.setSoftKeyboardEnabledOnlyIfNoHardware(checked);
                mActivity.reloadStyling();
            });
        featureOffByDefault(panel, TabBarFeatures.TAP_OPENS_KEYBOARD, R.string.feature_tap_opens_keyboard, R.string.feature_tap_opens_keyboard_desc);
        propertySwitch(panel, R.string.settings_keyboard_start, 0, TermuxPropertyConstants.KEY_HIDE_SOFT_KEYBOARD_ON_STARTUP,
            mActivity.getProperties().shouldSoftKeyboardBeHiddenOnStartup(), false);

        propertyChoice(panel, R.string.settings_volume, TermuxPropertyConstants.KEY_VOLUME_KEYS_BEHAVIOUR,
            new String[]{"virtual", "volume"}, R.string.settings_volume_keys, R.string.settings_volume_volume);
        propertyChoice(panel, R.string.settings_back, TermuxPropertyConstants.KEY_BACK_KEY_BEHAVIOUR,
            new String[]{"back", "escape"}, R.string.settings_back_back, R.string.settings_back_escape);

        panel.addHeader(text(R.string.action_tools_extra_keys));
        panel.addLinkRow(R.drawable.ic_tb_edit, text(R.string.action_edit_extra_keys), null,
            () -> panel.navigate(this::keyboard, () -> ExtraKeysEditor.show(mActivity)));
        panel.addStepper(text(R.string.settings_keys_height), null, Math.round(mActivity.getProperties().getTerminalToolbarHeightScaleFactor() * 100),
            40, 300, 10, 100, value -> value + "%", value -> saveSoon(TermuxPropertyConstants.KEY_TERMINAL_TOOLBAR_HEIGHT_SCALE_FACTOR,
                String.valueOf(value / 100f), "1"));
        propertySwitch(panel, R.string.settings_all_caps, 0, TermuxPropertyConstants.KEY_EXTRA_KEYS_TEXT_ALL_CAPS,
            mActivity.getProperties().shouldExtraKeysTextBeAllCaps(), true);
        feature(panel, TabBarFeatures.RECORD_KEY_USE, R.string.feature_record_key_use, R.string.feature_record_key_use_desc, null);
        panel.showModal(true, null);
    }

    private void sessions() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_sessions));
        feature(panel, TabBarFeatures.SESSION_RESTORE, R.string.feature_session_restore, R.string.feature_session_restore_desc, null);
        feature(panel, TabBarFeatures.ATTENTION_NOTIFY, R.string.feature_attention_notify, R.string.feature_attention_notify_desc, null);
        panel.addSwitchRow(text(R.string.settings_screen_on), text(R.string.settings_screen_on_desc), false, mPreferences.shouldKeepScreenOn(), checked -> {
            mPreferences.setKeepScreenOn(checked);
            mActivity.getTerminalView().setKeepScreenOn(checked);
        });
        panel.showModal(true, null);
    }

    private void ai() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_ai));
        feature(panel, TabBarFeatures.AI, R.string.feature_ai, R.string.feature_ai_desc, null);
        featureOffByDefault(panel, TabBarFeatures.SMART_SUMMARY, R.string.feature_smart_summary, R.string.feature_smart_summary_desc);
        String key = ClaudeApiKeyStore.describe(mActivity);
        panel.addLinkRow(text(R.string.title_ai_key), key != null ? key : text(R.string.msg_ai_key_not_set),
            () -> panel.navigate(this::ai, () -> ClaudeAiPanels.showKeyEditor(mActivity, null)));
        model(panel, ClaudeAssistant.PREF_MAIN_MODEL, R.string.feature_ai_main_model);
        model(panel, ClaudeAssistant.PREF_LIGHT_MODEL, R.string.feature_ai_light_model);
        panel.showModal(true, null);
    }

    /** The model used for one kind of request. */
    private void model(TabBarPopup panel, String which, int label) {
        List<String> models = ClaudeAssistant.MODELS;
        String[] labels = new String[models.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = ClaudeAssistant.modelLabel(models.get(i));
        panel.addOptions(text(label), labels, models.indexOf(ClaudeAssistant.getModel(mActivity, which)),
            i -> ClaudeAssistant.setModel(mActivity, which, models.get(i)));
    }

    private void advanced() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_advanced));
        panel.addLinkRow(R.drawable.ic_tb_share, text(R.string.action_settings_export_row), text(R.string.settings_share_desc),
            () -> panel.navigate(this::advanced, () -> SettingsTransfer.showExport(mActivity)));
        panel.addLinkRow(R.drawable.ic_tb_import, text(R.string.action_settings_import_row), null,
            () -> panel.navigate(this::advanced, () -> SettingsTransfer.startImport(mActivity)));
        TabBarPopup.Row[] reload = new TabBarPopup.Row[1];
        reload[0] = panel.addLinkRow(R.drawable.ic_tb_refresh, text(R.string.settings_reload), text(R.string.settings_reload_desc), () -> {
            mActivity.reloadStyling();
            reload[0].setSubtitle(text(R.string.settings_reload_done));
        });

        panel.addHeader(text(R.string.settings_problems));
        panel.addSwitchRow(text(R.string.settings_margin_fix), text(R.string.settings_margin_fix_desc), false,
            mPreferences.isTerminalMarginAdjustmentEnabled(), checked -> {
                mPreferences.setTerminalMarginAdjustment(checked);
                if (checked) mActivity.addTermuxActivityRootViewGlobalLayoutListener();
                else mActivity.removeTermuxActivityRootViewGlobalLayoutListener();
            });
        panel.addSwitchRow(text(R.string.settings_crash_notify), null, false, mPreferences.areCrashReportNotificationsEnabled(),
            mPreferences::setCrashReportNotificationsEnabled);
        panel.addSwitchRow(text(R.string.settings_plugin_notify), null, false, mPreferences.arePluginErrorNotificationsEnabled(),
            mPreferences::setPluginErrorNotificationsEnabled);
        panel.addSwitchRow(text(R.string.settings_key_logging), text(R.string.settings_key_logging_desc), false,
            mPreferences.isTerminalViewKeyLoggingEnabled(), checked -> {
                mPreferences.setTerminalViewKeyLoggingEnabled(checked);
                mActivity.getTerminalView().setIsTerminalViewKeyLoggingEnabled(checked);
            });

        panel.addSwitchRow(text(R.string.settings_smoothness), text(R.string.settings_smoothness_desc), false, SmoothnessLog.isEnabled(),
            checked -> SmoothnessLog.setEnabled(mActivity, checked));
        panel.addLinkRow(text(R.string.settings_smoothness_results), null, () -> panel.navigate(this::advanced, this::smoothness));

        logLevel(panel, text(R.string.settings_log_level), mPreferences.getLogLevel(), level -> mPreferences.setLogLevel(mActivity, level));
        // The other Termux apps, if they are installed
        TermuxAPIAppSharedPreferences api = TermuxAPIAppSharedPreferences.build(mActivity, false);
        if (api != null) pluginLogLevel(panel, "Termux:API", api.getLogLevel(true), level -> api.setLogLevel(mActivity, level, true));
        TermuxFloatAppSharedPreferences window = TermuxFloatAppSharedPreferences.build(mActivity, false);
        if (window != null) pluginLogLevel(panel, "Termux:Float", window.getLogLevel(true), level -> window.setLogLevel(mActivity, level, true));
        TermuxTaskerAppSharedPreferences tasker = TermuxTaskerAppSharedPreferences.build(mActivity, false);
        if (tasker != null) pluginLogLevel(panel, "Termux:Tasker", tasker.getLogLevel(true), level -> tasker.setLogLevel(mActivity, level, true));
        TermuxWidgetAppSharedPreferences widget = TermuxWidgetAppSharedPreferences.build(mActivity, false);
        if (widget != null) pluginLogLevel(panel, "Termux:Widget", widget.getLogLevel(true), level -> widget.setLogLevel(mActivity, level, true));
        panel.showModal(true, null);
    }

    private void smoothness() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_smoothness_results));
        String report = SmoothnessLog.report(mActivity);
        panel.addOutput(report);
        panel.addButtons(new TabBarPopup.Button(text(R.string.action_settings_share), TabBarPopup.Button.PRIMARY,
            () -> ShareUtils.shareText(mActivity, text(R.string.settings_smoothness_results), report)));
        panel.showModal(true, null);
    }

    private void pluginLogLevel(TabBarPopup panel, String app, int level, IntConsumer onPick) {
        logLevel(panel, mActivity.getString(R.string.settings_log_level_of, app), level, onPick);
    }

    private void logLevel(TabBarPopup panel, String title, int level, IntConsumer onPick) {
        panel.addOptions(title, new String[]{text(R.string.tile_off), text(R.string.settings_log_normal), text(R.string.settings_log_debug),
            text(R.string.settings_log_verbose)}, level, onPick);
    }

    private void about() {
        TabBarPopup panel = new TabBarPopup(mActivity, text(R.string.settings_about));
        panel.addRow(text(R.string.settings_version), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", false, null, null, null, null);
        panel.addRow(text(R.string.settings_device), Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE, false, null, null, null, null);
        panel.addLinkRow(R.drawable.ic_tb_document, text(R.string.settings_report), text(R.string.settings_report_desc), () -> {
            panel.dismiss();
            showReport(mActivity);
        });
        panel.addLinkRow(R.drawable.ic_tb_info, text(R.string.action_open_help), text(R.string.settings_help_desc), () -> {
            panel.dismiss();
            mActivity.startActivity(new android.content.Intent(mActivity, com.termux.app.activities.HelpActivity.class));
        });
        panel.addLinkRow(R.drawable.ic_tb_warning, text(R.string.action_report_issue), text(R.string.settings_report_issue_desc), () -> {
            panel.dismiss();
            mActivity.getTermuxTerminalViewClient().reportIssueFromTranscript();
        });
        panel.addLinkRow(R.drawable.ic_tb_link, text(R.string.settings_wiki), TermuxConstants.TERMUX_WIKI_URL,
            () -> ShareUtils.openURL(mActivity, TermuxConstants.TERMUX_WIKI_URL));
        panel.addLinkRow(R.drawable.ic_tb_link, text(R.string.settings_source), TermuxConstants.TERMUX_GITHUB_REPO_URL,
            () -> ShareUtils.openURL(mActivity, TermuxConstants.TERMUX_GITHUB_REPO_URL));
        panel.addLinkRow(R.drawable.ic_tb_link, text(R.string.settings_donate), TermuxConstants.TERMUX_DONATE_URL,
            () -> ShareUtils.openURL(mActivity, TermuxConstants.TERMUX_DONATE_URL));
        panel.showModal(true, null);
    }

    /** The full app and device report, as text to share. */
    private static void showReport(Context context) {
        new Thread(() -> {
            StringBuilder text = new StringBuilder(TermuxUtils.getAppInfoMarkdownString(context, false));
            String plugins = TermuxUtils.getTermuxPluginAppsInfoMarkdownString(context);
            if (plugins != null) text.append("\n\n").append(plugins);
            text.append("\n\n").append(AndroidUtils.getDeviceInfoMarkdownString(context));
            text.append("\n\n").append(TermuxUtils.getImportantLinksMarkdownString(context));
            String action = UserAction.ABOUT.getName();
            ReportActivity.startReportActivity(context, new ReportInfo(action, TermuxConstants.TERMUX_APP.TERMUX_SETTINGS_ACTIVITY_NAME,
                "About", null, text.toString(), null, false, action, Environment.getExternalStorageDirectory() + "/"
                + FileUtils.sanitizeFileName(TermuxConstants.TERMUX_APP_NAME + "-" + action + ".log", true, true)));
        }).start();
    }

    // ---- Rows ----

    private String text(int id) {
        return mActivity.getString(id);
    }

    private boolean isOn(String feature) {
        return TabBarFeatures.isEnabled(mActivity, feature);
    }

    private TabBarPopup.Row feature(TabBarPopup panel, String feature, int label, int description, @Nullable TabBarPopup.OnToggle also) {
        return panel.addSwitchRow(text(label), description == 0 ? null : text(description), false, isOn(feature), checked -> {
            setFeature(feature, checked);
            if (also != null) also.onToggle(checked);
        });
    }

    private void featureOffByDefault(TabBarPopup panel, String feature, int label, int description) {
        panel.addSwitchRow(text(label), text(description), false, TabBarFeatures.isEnabled(mActivity, feature, false),
            checked -> setFeature(feature, checked));
    }

    private void setFeature(String feature, boolean on) {
        TabBarFeatures.prefs(mActivity).edit().putBoolean(feature, on).apply();
        if (mActivity.getTabBarController() != null) mActivity.getTabBarController().applyFeatures();
    }

    private void propertySwitch(TabBarPopup panel, int label, int description, String key, boolean on, boolean onByDefault) {
        panel.addSwitchRow(text(label), description == 0 ? null : text(description), false, on,
            checked -> save(key, String.valueOf(checked), String.valueOf(onByDefault)));
    }

    /** Choose one of an option's values, of which the first is the default. A value of the user's own is shown too. */
    private void propertyChoice(TabBarPopup panel, int title, String key, String[] values, int... labels) {
        List<String> shownValues = new ArrayList<>(Arrays.asList(values));
        List<String> shownLabels = new ArrayList<>();
        for (int label : labels) shownLabels.add(text(label));
        String current = PropertiesFile.read(PropertiesFile.current(), key);
        current = current == null ? values[0] : current.trim().toLowerCase(java.util.Locale.ROOT);
        if (!shownValues.contains(current)) {
            shownValues.add(current);
            shownLabels.add(current);
        }
        panel.addOptions(text(title), shownLabels.toArray(new String[0]), shownValues.indexOf(current),
            i -> save(key, shownValues.get(i), values[0]));
    }

    private IntConsumer saveNumber(String key, int defaultValue) {
        return value -> saveSoon(key, String.valueOf(value), String.valueOf(defaultValue));
    }

    /** Save once the value has stopped changing, while it is being stepped up or down. */
    private void saveSoon(String key, String value, String defaultValue) {
        MAIN.removeCallbacksAndMessages(key);
        MAIN.postAtTime(() -> save(key, value, defaultValue), key, android.os.SystemClock.uptimeMillis() + 300);
    }

    /** Change an option of termux.properties and use it. Returns whether it could be saved. */
    private boolean save(String key, String value, String defaultValue) {
        File file = PropertiesFile.current();
        try {
            PropertiesFile.set(file, new File(file.getPath() + ".before-settings"), key, value.equals(defaultValue) ? null : value, defaultValue);
        } catch (Exception e) {
            Logger.logStackTraceWithMessage("SettingsPanels", "Could not save " + key, e);
            TabBarPopup failed = new TabBarPopup(mActivity, text(R.string.title_tabbar_features));
            failed.addMessage(TabBarPopup.Kind.ERROR, mActivity.getString(R.string.settings_save_failed, e.getClass().getSimpleName()), null, null);
            failed.showModal(true, null);
            return false;
        }
        mActivity.reloadStyling();
        return true;
    }

}
