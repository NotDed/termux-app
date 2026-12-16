package com.termux.app.terminal;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;
import com.termux.shared.termux.TermuxConstants;

import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** The color themes: which one is chosen, its colors, and the panels to choose it. */
public final class Themes {

    static final class Theme {
        final String id;
        final int name;
        /** 0 for the themes that aren't worked out from an accent. */
        final int accent;
        final int background;

        Theme(String id, int name, int accent, int background) {
            this.id = id;
            this.name = name;
            this.accent = accent;
            this.background = background;
        }
    }

    private static final String WALLPAPER = "wallpaper";
    private static final String CLASSIC = "classic";
    private static final String CUSTOM = "custom";

    static final List<Theme> PRESETS = Arrays.asList(
        new Theme(WALLPAPER, R.string.theme_wallpaper, 0, 0),
        new Theme("ocean", R.string.theme_ocean, 0xFF64B5F6, ThemePalette.BACKGROUND_TINTED),
        new Theme("forest", R.string.theme_forest, 0xFF81C784, ThemePalette.BACKGROUND_TINTED),
        new Theme("rose", R.string.theme_rose, 0xFFF48FB1, ThemePalette.BACKGROUND_DARK),
        new Theme("amber", R.string.theme_amber, 0xFFFFCA28, ThemePalette.BACKGROUND_BLACK),
        new Theme("violet", R.string.theme_violet, 0xFFB39DDB, ThemePalette.BACKGROUND_TINTED),
        new Theme("ember", R.string.theme_ember, 0xFFFF8A65, ThemePalette.BACKGROUND_DARK),
        new Theme("mono", R.string.theme_mono, 0xFFD0D0D0, ThemePalette.BACKGROUND_BLACK),
        new Theme(CLASSIC, R.string.theme_classic, 0, 0));

    // With the other switches, so that Share settings takes them along
    private static final String KEY_THEME = "theme";
    private static final String KEY_ACCENT = "theme_accent";
    private static final String KEY_BACKGROUND = "theme_background";
    private static final String KEY_TERMINAL = "theme_terminal";
    private static final String KEY_ICON = "theme_icon";
    private static final int DEFAULT_CUSTOM_ACCENT = 0xFF4DD0C4;
    /** How light a custom accent is, between its hue and strength. */
    private static final float ACCENT_LIGHTNESS = 0.7f;

    private Themes() {}

    private static SharedPreferences prefs(Context context) {
        return TabBarFeatures.prefs(context);
    }

    // ---- The chosen theme ----

    private static Theme current(Context context) {
        String id = prefs(context).getString(KEY_THEME, WALLPAPER);
        if (CUSTOM.equals(id)) return custom(context);
        for (Theme theme : PRESETS) if (theme.id.equals(id)) return theme;
        return PRESETS.get(0);
    }

    private static Theme custom(Context context) {
        return new Theme(CUSTOM, R.string.theme_custom, prefs(context).getInt(KEY_ACCENT, DEFAULT_CUSTOM_ACCENT),
            prefs(context).getInt(KEY_BACKGROUND, ThemePalette.BACKGROUND_TINTED));
    }

    private static int[] uiColors(Context context, Theme theme) {
        if (theme.id.equals(WALLPAPER)) return ThemePalette.complete(ExtraKeysStyle.wallpaperOrDefaultColors(context));
        if (theme.id.equals(CLASSIC)) return ExtraKeysStyle.defaultColors();
        return ThemePalette.ui(theme.accent, theme.background);
    }

    /** The terminal's colors, see {@link ThemePalette#terminal}, or null for the ones Termux comes with. */
    @Nullable
    private static int[] terminalColors(Theme theme, int[] ui) {
        return theme.id.equals(CLASSIC) ? null : ThemePalette.terminal(ui[0], ui[9], ui[5]);
    }

    /** Use the chosen theme for the keys and panels. Returns whether any color changed. */
    public static boolean load(Context context) {
        boolean borders = ExtraKeysStyle.setKeyBorders(TabBarFeatures.isEnabled(context, TabBarFeatures.KEY_BORDERS));
        return ExtraKeysStyle.setColors(uiColors(context, current(context))) | borders;
    }

    /**
     * The chosen theme's terminal colors as in a colors.properties file. Empty to leave them as
     * they are, like until a theme is chosen for the first time.
     */
    static Properties terminalProperties(Context context) {
        Properties properties = new Properties();
        if (!prefs(context).contains(KEY_THEME) || !prefs(context).getBoolean(KEY_TERMINAL, true)) return properties;
        Theme theme = current(context);
        int[] colors = terminalColors(theme, uiColors(context, theme));
        if (colors != null)
            for (int i = 0; i < colors.length; i++) properties.setProperty(ThemePalette.terminalName(i), ThemePalette.toHex(colors[i]));
        return properties;
    }

    /** The app icon to use: today's black one until a theme is chosen, or if the icon shouldn't follow it. */
    static String appIcon(Context context) {
        if (!prefs(context).contains(KEY_THEME) || !prefs(context).getBoolean(KEY_ICON, true)) return AppIcon.BLACK;
        Theme theme = current(context);
        return theme.id.equals(CLASSIC) ? AppIcon.BLACK : AppIcon.closest(uiColors(context, theme)[5]);
    }

    static String currentName(Context context) {
        return context.getString(current(context).name);
    }

    // ---- Choosing one ----

    static void showPanel(TermuxActivity activity) {
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_theme));
        panel.setDim(0);
        String chosen = current(activity).id;
        int columns = 3;
        LinearLayout row = null;
        for (int i = 0; i <= PRESETS.size() || i % columns != 0; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                panel.addContent(row);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i % columns > 0) params.leftMargin = dp(activity, 8);
            if (i > PRESETS.size()) {
                // Keeps the last row's cards the same size as the others
                row.addView(new View(activity), params);
                continue;
            }
            Theme theme = i < PRESETS.size() ? PRESETS.get(i) : custom(activity);
            row.addView(card(activity, theme, theme.id.equals(chosen), () -> {
                if (theme.id.equals(CUSTOM)) {
                    panel.navigate(() -> showPanel(activity), () -> showCustom(activity, null));
                    return;
                }
                prefs(activity).edit().putString(KEY_THEME, theme.id).apply();
                activity.applyTheme();
                panel.replace(() -> showPanel(activity));
            }), params);
        }
        panel.addSwitchRow(activity.getString(R.string.theme_terminal), activity.getString(R.string.theme_terminal_desc), false,
            prefs(activity).getBoolean(KEY_TERMINAL, true), checked -> {
                prefs(activity).edit().putBoolean(KEY_TERMINAL, checked).apply();
                activity.applyTheme();
            });
        panel.addSwitchRow(activity.getString(R.string.theme_icon), activity.getString(R.string.theme_icon_desc), false,
            prefs(activity).getBoolean(KEY_ICON, true), checked -> prefs(activity).edit().putBoolean(KEY_ICON, checked).apply());
        if (TermuxConstants.TERMUX_COLOR_PROPERTIES_FILE.isFile())
            panel.addMessage(TabBarPopup.Kind.INFO, activity.getString(R.string.msg_theme_colors_file), null, null);
        panel.showModal(true, null);
    }

    private static View card(Context context, Theme theme, boolean chosen, Runnable onClick) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ExtraKeysStyle.REST_COLOR);
        shape.setCornerRadius(dp(context, 16));
        if (chosen) shape.setStroke(dp(context, 2), ExtraKeysStyle.ACCENT_COLOR);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(context, 16));
        card.setBackground(ExtraKeysStyle.ripple(shape, mask, ExtraKeysStyle.KEY_TEXT_COLOR));
        card.setSelected(chosen);

        Preview preview = new Preview(context);
        preview.setTheme(theme);
        card.addView(preview, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 60)));
        TextView name = new TextView(context);
        name.setText(theme.name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        name.setTextColor(chosen ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, dp(context, 6), 0, 0);
        card.addView(name);
        card.setOnClickListener(v -> onClick.run());
        return card;
    }

    private interface Apply {
        /** @param next The {hue, strength} to show then, or null for the accent's own. */
        void run(int accent, int background, @Nullable float[] next);
    }

    /** Make a theme from an accent. {@code start} is its {hue, strength}, or null for the saved one. */
    private static void showCustom(TermuxActivity activity, @Nullable float[] start) {
        Theme saved = custom(activity);
        float[] hsl = ThemePalette.toHsl(saved.accent);
        float[] value = start != null ? start : new float[]{hsl[0], hsl[1]};
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.theme_custom));
        panel.setDim(0);

        Preview preview = new Preview(activity);
        preview.setTheme(saved);
        panel.addContent(preview);
        preview.getLayoutParams().height = dp(activity, 84);

        Apply apply = (accent, background, next) -> {
            prefs(activity).edit().putString(KEY_THEME, CUSTOM).putInt(KEY_ACCENT, accent).putInt(KEY_BACKGROUND, background).apply();
            activity.applyTheme();
            panel.replace(() -> showCustom(activity, next));
        };

        int[] rainbow = new int[13];
        for (int i = 0; i < rainbow.length; i++) rainbow[i] = ThemePalette.fromHsl(i * 30 % 360, 0.8f, 0.6f);
        panel.addHeader(activity.getString(R.string.theme_color));
        panel.addContent(slider(activity, R.string.theme_color, rainbow, 359, Math.round(value[0]), hue -> {
            value[0] = hue;
            preview.setTheme(new Theme(CUSTOM, R.string.theme_custom, accent(value), saved.background));
        }, () -> apply.run(accent(value), saved.background, value)));
        panel.addHeader(activity.getString(R.string.theme_strength));
        int[] strengths = {ThemePalette.fromHsl(value[0], 0, ACCENT_LIGHTNESS), ThemePalette.fromHsl(value[0], 1, ACCENT_LIGHTNESS)};
        panel.addContent(slider(activity, R.string.theme_strength, strengths, 100, Math.round(value[1] * 100), strength -> {
            value[1] = strength / 100f;
            preview.setTheme(new Theme(CUSTOM, R.string.theme_custom, accent(value), saved.background));
        }, () -> apply.run(accent(value), saved.background, value)));

        panel.addHeader(activity.getString(R.string.theme_background));
        panel.addChoices(Arrays.asList(activity.getString(R.string.theme_background_black), activity.getString(R.string.theme_background_dark),
            activity.getString(R.string.theme_background_tinted)), 3, i -> i == saved.background, i -> apply.run(saved.accent, i, value));

        panel.addHeader(activity.getString(R.string.theme_hex));
        EditText[] hex = new EditText[1];
        Runnable use = () -> {
            Integer accent = ThemePalette.fromHex(hex[0].getText().toString());
            if (accent == null) hex[0].setError(activity.getString(R.string.msg_theme_hex_invalid));
            else apply.run(accent, saved.background, null);
        };
        hex[0] = panel.addInput("#80DEEA", ThemePalette.toHex(saved.accent), false, use);
        panel.addButtons(new TabBarPopup.Button(activity.getString(R.string.action_theme_use_hex), TabBarPopup.Button.PRIMARY, use));
        panel.closeKeyboardAnyway();
        panel.showModal(true, null);
    }

    private static int accent(float[] hueAndStrength) {
        return ThemePalette.fromHsl(hueAndStrength[0], hueAndStrength[1], ACCENT_LIGHTNESS);
    }

    private static SeekBar slider(Context context, int description, int[] track, int max, int value,
                                  java.util.function.IntConsumer onChange, Runnable onDone) {
        SeekBar slider = new SeekBar(context);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, track);
        shape.setCornerRadius(dp(context, 8));
        int inset = dp(context, 14);
        slider.setProgressDrawable(new InsetDrawable(shape, 0, inset, 0, inset));
        slider.setSplitTrack(false);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(0xFFFFFFFF);
        thumb.setStroke(dp(context, 3), ExtraKeysStyle.PANEL_COLOR);
        thumb.setSize(dp(context, 26), dp(context, 26));
        slider.setThumb(thumb);
        slider.setMinimumHeight(dp(context, 44));
        slider.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        slider.setContentDescription(context.getString(description));
        slider.setMax(max);
        slider.setProgress(value);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean mTouching;

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                onChange.accept(progress);
                // Moved with the keyboard or a screen reader
                if (!mTouching) onDone.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                mTouching = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                mTouching = false;
                onDone.run();
            }
        });
        return slider;
    }

    private static int dp(Context context, float value) {
        return Math.round(ExtraKeysStyle.dp(context, value));
    }

    /** A small drawing of a theme: some terminal colors over a key, a tab and an accent key. */
    private static final class Preview extends View {
        private static final int[] SHOWN = {1, 4, 5, 6, 7, 8, 9};

        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] mUi;
        private int[] mTerminal;

        Preview(Context context) {
            super(context);
        }

        void setTheme(Theme theme) {
            mUi = uiColors(getContext(), theme);
            mTerminal = terminalColors(theme, mUi);
            // Roughly what Termux comes with
            if (mTerminal == null) mTerminal = ThemePalette.terminal(0xFF000000, 0xFFFFFFFF, 0xFFFFFFFF);
            invalidate();
        }

        private void box(Canvas canvas, int color, float left, float top, float right, float bottom, float radius) {
            mPaint.setColor(color);
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, mPaint);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float unit = ExtraKeysStyle.dp(getContext(), 1);
            float width = getWidth(), height = getHeight(), pad = 7 * unit;
            box(canvas, mUi[0], 0, 0, width, height, 11 * unit);
            float dash = (width - 2 * pad) / SHOWN.length;
            for (int i = 0; i < SHOWN.length; i++)
                box(canvas, mTerminal[SHOWN[i]], pad + i * dash, pad + 3 * unit, pad + (i + 0.75f) * dash, pad + 7 * unit, 2 * unit);
            int rest = ExtraKeysStyle.hasKeyBorders() ? mUi[1] : mUi[0];
            int[] keys = {mUi[7], rest, rest, mUi[5]};
            float key = (width - 2 * pad) / keys.length;
            for (int i = 0; i < keys.length; i++)
                box(canvas, keys[i], pad + i * key + unit, height * 0.5f, pad + (i + 1) * key - unit, height - pad, 6 * unit);
        }
    }

}
