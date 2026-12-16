package com.termux.app.terminal;

import android.content.Context;
import android.content.SharedPreferences;

import com.termux.R;

/** On/off switches for the tab bar features, toggled from the tab bar's settings key. */
public final class TabBarFeatures {

    public static final String CLAUDE_USAGE = "claude_usage";
    public static final String VPN = "vpn";
    public static final String FORWARDS = "forwards";
    public static final String SNIPPETS = "snippets";
    public static final String SSH = "ssh";
    /** The 📎 key: paste a clipboard, gallery or camera image as a path Claude attaches. */
    public static final String PASTE_IMAGE = "paste_image";
    public static final String SSH_REACHABILITY = "ssh_reachability";
    public static final String SESSION_RESTORE = "session_restore";
    /** The Claude API helpers: what happened, ask for a command, ask about failures, name with AI. */
    public static final String AI = "ai";
    /** Notify when a tab rings the bell while Termux isn't on screen. */
    public static final String ATTENTION_NOTIFY = "attention_notify";
    /** Let Claude summarize a tab for its attention notification. Sends the screen without a tap, so off by default. */
    public static final String SMART_SUMMARY = "smart_summary";
    /** Tapping the terminal opens the keyboard, like stock Termux. Off: only the KEYBOARD key or Tools open it. */
    public static final String TAP_OPENS_KEYBOARD = "tap_opens_keyboard";

    /** The session tabs in their own bar below the extra keys. Off: in one bar with the keys, above them. */
    public static final String TABS_AT_BOTTOM = "tabs_at_bottom";
    /** Shortcut keys shown next to the pinned ones while the tabs are at the bottom. */
    public static final String KEY_VPN = "key_vpn";
    public static final String KEY_FORWARDS = "key_forwards";
    public static final String KEY_SNIPPETS = "key_snippets";
    public static final String KEY_ASK_AI = "key_ask_ai";

    /** Keep a register of the extra keys and shortcuts used, see {@link KeyUsageLog}. */
    public static final String RECORD_KEY_USE = "record_key_use";

    private static final String PREFS_NAME = "tabbar_features";

    private TabBarFeatures() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context, String key) {
        return prefs(context).getBoolean(key, true);
    }

    public static boolean isEnabled(Context context, String key, boolean defaultValue) {
        return prefs(context).getBoolean(key, defaultValue);
    }

    /** Show the features panel. {@code onChanged} runs after every change. */
    public static void showDialog(Context context, Runnable onChanged) {
        TabBarPopup panel = new TabBarPopup(context, context.getString(R.string.title_tabbar_features));

        if (context instanceof com.termux.app.TermuxActivity) {
            com.termux.app.TermuxActivity activity = (com.termux.app.TermuxActivity) context;
            Runnable reopen = () -> showDialog(context, onChanged);
            panel.addHeader(context.getString(R.string.feature_group_look));
            panel.addLinkRow(R.drawable.ic_tb_theme, context.getString(R.string.title_theme), Themes.currentName(context),
                () -> panel.navigate(reopen, () -> Themes.showPanel(activity)));
            panel.addLinkRow(R.drawable.ic_tb_tools, context.getString(R.string.title_rows), context.getString(R.string.msg_rows_desc),
                () -> panel.navigate(reopen, () -> RowOrder.showPanel(activity)));
        }

        panel.addHeader(context.getString(R.string.feature_group_on_bar));
        TabBarPopup.Row[] shortcuts = new TabBarPopup.Row[4];
        add(context, panel, TABS_AT_BOTTOM, R.string.feature_tabs_at_bottom, R.string.feature_tabs_at_bottom_desc, onChanged, checked -> {
            for (TabBarPopup.Row row : shortcuts) row.setEnabled(checked);
        });
        add(context, panel, CLAUDE_USAGE, R.string.feature_claude_usage, R.string.feature_claude_usage_desc, onChanged, null);
        TabBarPopup.Row[] sshOptions = new TabBarPopup.Row[1];
        add(context, panel, SSH, R.string.feature_ssh, R.string.feature_ssh_desc, onChanged, checked -> {
            for (TabBarPopup.Row row : sshOptions) row.setEnabled(checked);
        });

        add(context, panel, PASTE_IMAGE, R.string.feature_paste_image, R.string.feature_paste_image_desc, onChanged, null);

        panel.addHeader(context.getString(R.string.feature_group_shortcuts));
        shortcuts[0] = add(context, panel, KEY_VPN, R.string.feature_vpn, 0, onChanged, null);
        shortcuts[1] = add(context, panel, KEY_FORWARDS, R.string.feature_forwards, 0, onChanged, null);
        shortcuts[2] = add(context, panel, KEY_SNIPPETS, R.string.feature_snippets, 0, onChanged, null);
        shortcuts[3] = add(context, panel, KEY_ASK_AI, R.string.tile_ask_ai, 0, onChanged, null);
        for (TabBarPopup.Row row : shortcuts) row.setEnabled(isEnabled(context, TABS_AT_BOTTOM));

        panel.addHeader(context.getString(R.string.feature_group_in_tools));
        add(context, panel, VPN, R.string.feature_vpn, R.string.feature_vpn_desc, onChanged, null);
        add(context, panel, FORWARDS, R.string.feature_forwards, R.string.feature_forwards_desc, onChanged, null);
        add(context, panel, SNIPPETS, R.string.feature_snippets, R.string.feature_snippets_desc, onChanged, null);

        panel.addHeader(context.getString(R.string.feature_group_ssh));
        sshOptions[0] = add(context, panel, SSH_REACHABILITY, R.string.feature_ssh_reachability, R.string.feature_ssh_reachability_desc, onChanged, null);
        for (TabBarPopup.Row row : sshOptions) row.setEnabled(isEnabled(context, SSH));

        panel.addHeader(context.getString(R.string.feature_group_keyboard));
        panel.addSwitchRow(context.getString(R.string.feature_tap_opens_keyboard), context.getString(R.string.feature_tap_opens_keyboard_desc),
            false, isEnabled(context, TAP_OPENS_KEYBOARD, false), checked -> {
                prefs(context).edit().putBoolean(TAP_OPENS_KEYBOARD, checked).apply();
                if (onChanged != null) onChanged.run();
            });

        add(context, panel, RECORD_KEY_USE, R.string.feature_record_key_use, R.string.feature_record_key_use_desc, onChanged, null);

        panel.addHeader(context.getString(R.string.feature_group_sessions));
        add(context, panel, SESSION_RESTORE, R.string.feature_session_restore, R.string.feature_session_restore_desc, onChanged, null);
        add(context, panel, ATTENTION_NOTIFY, R.string.feature_attention_notify, R.string.feature_attention_notify_desc, onChanged, null);

        panel.addHeader(context.getString(R.string.feature_group_ai));
        add(context, panel, AI, R.string.feature_ai, R.string.feature_ai_desc, onChanged, null);
        panel.addSwitchRow(context.getString(R.string.feature_smart_summary), context.getString(R.string.feature_smart_summary_desc),
            false, isEnabled(context, SMART_SUMMARY, false), checked -> {
                prefs(context).edit().putBoolean(SMART_SUMMARY, checked).apply();
                if (onChanged != null) onChanged.run();
            });
        if (context instanceof com.termux.app.TermuxActivity) {
            com.termux.app.TermuxActivity activity = (com.termux.app.TermuxActivity) context;
            String key = ClaudeApiKeyStore.describe(context);
            panel.addLinkRow(context.getString(R.string.title_ai_key),
                key != null ? key : context.getString(R.string.msg_ai_key_not_set), () -> panel.navigate(() -> showDialog(context, onChanged), () -> ClaudeAiPanels.showKeyEditor(activity, null)));
            addModelRow(context, panel, ClaudeAssistant.PREF_MAIN_MODEL, R.string.feature_ai_main_model);
            addModelRow(context, panel, ClaudeAssistant.PREF_LIGHT_MODEL, R.string.feature_ai_light_model);
        }

        panel.addButtons(new TabBarPopup.Button(context.getString(R.string.action_done), TabBarPopup.Button.PRIMARY, panel::dismiss));
        panel.showModal(true, null);
    }

    /** A row that cycles the model used for one kind of request: Opus, Sonnet, Haiku. */
    private static void addModelRow(Context context, TabBarPopup panel, String which, int label) {
        TabBarPopup.Row[] row = new TabBarPopup.Row[1];
        row[0] = panel.addLinkRow(context.getString(label),
            ClaudeAssistant.modelLabel(ClaudeAssistant.getModel(context, which)), () -> {
                java.util.List<String> models = ClaudeAssistant.MODELS;
                String current = ClaudeAssistant.getModel(context, which);
                String next = models.get((models.indexOf(current) + 1) % models.size());
                ClaudeAssistant.setModel(context, which, next);
                row[0].setSubtitle(ClaudeAssistant.modelLabel(next));
            });
    }

    private static TabBarPopup.Row add(Context context, TabBarPopup panel, String key, int label, int description,
                                       Runnable onChanged, TabBarPopup.OnToggle also) {
        return panel.addSwitchRow(context.getString(label), description == 0 ? null : context.getString(description), false, isEnabled(context, key), checked -> {
            prefs(context).edit().putBoolean(key, checked).apply();
            if (also != null) also.onToggle(checked);
            if (onChanged != null) onChanged.run();
        });
    }

}
