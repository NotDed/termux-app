package com.termux.app.activities;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.termux.app.TermuxActivity;

/** Opens Termux with its Settings panel, for the app icon's shortcut and other apps that link to the settings. */
public class SettingsActivity extends Activity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startActivity(new Intent(this, TermuxActivity.class).putExtra(TermuxActivity.EXTRA_OPEN_SETTINGS, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

}
