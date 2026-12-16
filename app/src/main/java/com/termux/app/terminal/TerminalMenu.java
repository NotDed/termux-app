package com.termux.app.terminal;

import android.view.View;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.data.DataUtils;
import com.termux.shared.data.UrlUtils;
import com.termux.shared.interact.ShareUtils;
import com.termux.shared.shell.ShellUtils;
import com.termux.terminal.TerminalSession;
import com.termux.view.TerminalView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What can be done with the text and the program of the current tab, from "More" when selecting text. */
public final class TerminalMenu {

    /** More would only be older and older links. */
    private static final int MAX_LINKS = 50;

    private TerminalMenu() {}

    public static void show(TermuxActivity activity) {
        TerminalSession session = activity.getCurrentSession();
        TerminalView view = activity.getTerminalView();
        TermuxTerminalViewClient client = activity.getTermuxTerminalViewClient();
        if (session == null || client == null) return;

        TabBarPopup sheet = new TabBarPopup(activity, activity.getString(R.string.title_terminal_menu));
        // The selected text isn't kept for longer than needed
        sheet.setOnDismiss(view::unsetStoredSelectedText);
        if (!DataUtils.isNullOrEmpty(view.getStoredSelectedText()))
            row(activity, sheet, R.drawable.ic_tb_share, R.string.action_share_selected_text, client::shareSelectedText);
        row(activity, sheet, R.drawable.ic_tb_clipboard, R.string.action_paste, client::doPaste);
        sheet.addLinkRow(R.drawable.ic_tb_link, activity.getString(R.string.action_select_url), null,
            () -> sheet.navigate(() -> show(activity), () -> showLinks(activity)));
        row(activity, sheet, R.drawable.ic_tb_document, R.string.action_share_transcript, client::shareSessionTranscript);
        if (view.isAutoFillEnabled()) {
            row(activity, sheet, R.drawable.ic_tb_edit, R.string.action_autofill_username, view::requestAutoFillUsername);
            row(activity, sheet, R.drawable.ic_tb_vpn, R.string.action_autofill_password, view::requestAutoFillPassword);
        }

        sheet.addHeader(activity.getString(R.string.title_terminal_menu_program));
        row(activity, sheet, R.drawable.ic_tb_refresh, R.string.action_reset_terminal, () -> activity.resetTerminal(session));
        if (session.isRunning()) {
            sheet.addLinkRow(R.drawable.ic_tb_close, activity.getString(R.string.action_kill_process), null,
                () -> sheet.navigate(() -> show(activity), () -> TabBarPopup.question(activity, activity.getString(R.string.title_confirm_kill_process),
                    activity.getString(R.string.msg_confirm_kill_process), activity.getString(R.string.action_stop), true, session::finishIfRunning).show(view)));
        }

        sheet.addHeader(activity.getString(R.string.app_name_short));
        sheet.addSwitchRow(activity.getString(R.string.settings_screen_on), null, false, view.getKeepScreenOn(), checked -> {
            view.setKeepScreenOn(checked);
            activity.getPreferences().setKeepScreenOn(checked);
        });
        sheet.addLinkRow(R.drawable.ic_tb_settings, activity.getString(R.string.action_tabbar_settings), null,
            () -> sheet.navigate(() -> show(activity), () -> SettingsPanels.show(activity)));
        sheet.show(view);
    }

    private static void row(TermuxActivity activity, TabBarPopup sheet, int icon, int label, Runnable action) {
        sheet.addRow(icon, activity.getString(label), () -> {
            // First, since closing forgets the selected text
            action.run();
            sheet.dismiss();
        });
    }

    /** The links in the tab's text, latest first: tap to open, or copy. */
    static void showLinks(TermuxActivity activity) {
        TerminalSession session = activity.getCurrentSession();
        if (session == null) return;
        List<CharSequence> links = new ArrayList<>(UrlUtils.extractUrls(ShellUtils.getTerminalSessionTranscriptText(session, true, true)));
        Collections.reverse(links);

        TabBarPopup sheet = new TabBarPopup(activity, activity.getString(R.string.title_select_url_dialog));
        if (links.isEmpty())
            sheet.addEmpty(R.drawable.ic_tb_link, activity.getString(R.string.title_select_url_none_found), activity.getString(R.string.msg_select_url_none_found), null, null);
        for (CharSequence link : links.subList(0, Math.min(links.size(), MAX_LINKS))) {
            String url = link.toString();
            sheet.addRow(url, null, false, activity.getString(R.string.action_copy), () -> {
                sheet.dismiss();
                ShareUtils.openURL(activity, url);
            }, null, () -> {
                sheet.dismiss();
                ShareUtils.copyTextToClipboard(activity, url, activity.getString(R.string.msg_select_url_copied_to_clipboard));
            });
        }
        sheet.show(activity.getTerminalView());
    }

    /** Ask whether to add details of the app and the device to a report of the tab's text. */
    static void askReportDetails(TermuxActivity activity, java.util.function.Consumer<Boolean> onAnswer) {
        TabBarPopup sheet = new TabBarPopup(activity, activity.getString(R.string.title_report_details));
        sheet.addText(activity.getString(R.string.msg_add_termux_debug_info));
        sheet.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_report_without), TabBarPopup.Button.TEXT, () -> {
                sheet.dismiss();
                onAnswer.accept(false);
            }),
            new TabBarPopup.Button(activity.getString(R.string.action_report_with), TabBarPopup.Button.PRIMARY, () -> {
                sheet.dismiss();
                onAnswer.accept(true);
            }));
        sheet.show(activity.getTerminalView());
    }

}
