package com.termux.app.terminal;

import android.content.Context;
import android.content.SharedPreferences;


/** On/off switches for the tab bar features, toggled in {@link SettingsPanels}. */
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

    /** Keys and everything else that can be tapped have a shape of their own, see ExtraKeysStyle.setKeyBorders(). */
    public static final String KEY_BORDERS = "key_borders";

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

}
