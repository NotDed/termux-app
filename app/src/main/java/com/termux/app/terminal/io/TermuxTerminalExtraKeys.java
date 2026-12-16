package com.termux.app.terminal.io;

import android.annotation.SuppressLint;
import android.view.Gravity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.drawerlayout.widget.DrawerLayout;

import com.termux.app.terminal.KeyUsageLog;
import com.termux.app.terminal.TermuxTerminalSessionClient;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.terminal.io.TerminalExtraKeys;
import com.termux.shared.terminal.io.extrakeys.ExtraKeyButton;
import com.termux.view.TerminalView;

public class TermuxTerminalExtraKeys extends TerminalExtraKeys {


    TermuxTerminalViewClient mTermuxTerminalViewClient;
    TermuxTerminalSessionClient mTermuxTerminalSessionClient;

    public TermuxTerminalExtraKeys(@NonNull TerminalView terminalView,
                                   TermuxTerminalViewClient termuxTerminalViewClient,
                                   TermuxTerminalSessionClient termuxTerminalSessionClient) {
        super(terminalView);
        mTermuxTerminalViewClient = termuxTerminalViewClient;
        mTermuxTerminalSessionClient = termuxTerminalSessionClient;
    }

    @Override
    public void onExtraKeyUsed(ExtraKeyButton buttonInfo, int row, int col, String how, int count, @Nullable String modifiers) {
        if (mTermuxTerminalViewClient == null) return;
        // A custom key is recorded by its label, since the text it types may be private
        KeyUsageLog.record(mTermuxTerminalViewClient.getActivity(), KeyUsageLog.SOURCE_EXTRA,
            buttonInfo.isMacro() ? buttonInfo.getDisplay() : buttonInfo.getKey(), row, col, how, count, modifiers);
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onTerminalExtraKeyButtonClick(View view, String key, boolean ctrlDown, boolean altDown, boolean shiftDown, boolean fnDown) {
        if ("KEYBOARD".equals(key)) {
            if(mTermuxTerminalViewClient != null)
                mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
        } else if ("DRAWER".equals(key)) {
            // The side drawer is retired: this key now opens and closes the tab bar's tools sheet
            com.termux.app.terminal.TermuxSessionsTabBarController tabBar =
                mTermuxTerminalViewClient.getActivity().getTabBarController();
            if (tabBar != null) tabBar.toggleToolsSheet();
        } else if ("PASTE".equals(key)) {
            if(mTermuxTerminalSessionClient != null)
                mTermuxTerminalSessionClient.onPasteTextFromClipboard(null);
        } else {
            super.onTerminalExtraKeyButtonClick(view, key, ctrlDown, altDown, shiftDown, fnDown);
        }
    }

}
