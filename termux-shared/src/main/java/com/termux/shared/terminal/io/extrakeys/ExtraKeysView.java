package com.termux.shared.terminal.io.extrakeys;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.AttributeSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledExecutorService;

import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;

import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.util.TypedValue;
import android.view.Gravity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * A {@link View} showing extra keys (such as Escape, Ctrl, Alt) not normally available on an Android soft
 * keyboards.
 *
 * To use it, add following to a layout file and import it in your activity layout file or inflate
 * it with a {@link androidx.viewpager.widget.ViewPager}.:
 * {@code
 * <?xml version="1.0" encoding="utf-8"?>
 * <com.termux.shared.terminal.io.extrakeys.ExtraKeysView xmlns:android="http://schemas.android.com/apk/res/android"
 *     android:id="@+id/extra_keys"
 *     style="?android:attr/buttonBarStyle"
 *     android:layout_width="match_parent"
 *     android:layout_height="match_parent"
 *     android:layout_alignParentBottom="true"
 *     android:orientation="horizontal" />
 * }
 *
 * Then in your activity, get its reference by a call to {@link android.app.Activity#findViewById(int)}
 * or {@link LayoutInflater#inflate(int, ViewGroup)} if using {@link androidx.viewpager.widget.ViewPager}.
 * Then call {@link #setExtraKeysViewClient(IExtraKeysView)} and pass it the implementation of
 * {@link IExtraKeysView} so that you can receive callbacks. You can also override other values set
 * in {@link ExtraKeysView#ExtraKeysView(Context, AttributeSet)} by calling the respective functions.
 * If you extend {@link ExtraKeysView}, you can also set them in the constructor, but do call super().
 *
 * After this you will have to make a call to {@link ExtraKeysView#reload(ExtraKeysInfo) and pass
 * it the {@link ExtraKeysInfo} to load and display the extra keys. Read its class javadocs for more
 * info on how to create it.
 *
 * Termux app defines the view in res/layout/view_terminal_toolbar_extra_keys and
 * inflates it in TerminalToolbarViewPager.instantiateItem() and sets the {@link ExtraKeysView} client
 * and calls {@link ExtraKeysView#reload(ExtraKeysInfo).
 * The {@link ExtraKeysInfo} is created by TermuxAppSharedProperties.setExtraKeys().
 * Then its got and the view height is adjusted in TermuxActivity.setTerminalToolbarHeight().
 * The client used is TermuxTerminalExtraKeys, which extends
 * {@link com.termux.shared.terminal.io.TerminalExtraKeys} to handle Termux app specific logic and
 * leave the rest to the super class.
 */
public final class ExtraKeysView extends GridLayout {

    /** The client for the {@link ExtraKeysView}. */
    public interface IExtraKeysView {

        /**
         * This is called by {@link ExtraKeysView} when a button is clicked. This is also called
         * for {@link #mRepetitiveKeys} and {@link ExtraKeyButton} that have a popup set.
         * However, this is not called for {@link #mSpecialButtons}, whose state can instead be read
         * via a call to {@link #readSpecialButton(SpecialButton, boolean)}.
         *
         * @param view The view that was clicked.
         * @param buttonInfo The {@link ExtraKeyButton} for the button that was clicked.
         *                   The button may be a {@link ExtraKeyButton#KEY_MACRO} set which can be
         *                   checked with a call to {@link ExtraKeyButton#isMacro()}.
         * @param button The {@link Button} that was clicked.
         */
        void onExtraKeyButtonClick(View view, ExtraKeyButton buttonInfo, Button button);

        /**
         * This is called by {@link ExtraKeysView} when a button is clicked so that the client
         * can perform any hepatic feedback. This is only called in the {@link Button.OnClickListener}
         * and not for every repeat. Its also called for {@link #mSpecialButtons}.
         *
         * @param view The view that was clicked.
         * @param buttonInfo The {@link ExtraKeyButton} for the button that was clicked.
         * @param button The {@link Button} that was clicked.
         * @return Return {@code true} if the client handled the feedback, otherwise {@code false}
         * so that {@link ExtraKeysView#performExtraKeyButtonHapticFeedback(View, ExtraKeyButton, Button)}
         * can handle it depending on system settings.
         */
        boolean performExtraKeyButtonHapticFeedback(View view, ExtraKeyButton buttonInfo, Button button);

        /**
         * This is called once for every use of a key, when the finger is lifted, unlike
         * {@link #onExtraKeyButtonClick(View, ExtraKeyButton, Button)} which is called for every
         * repeat and not for {@link #mSpecialButtons}.
         *
         * @param buttonInfo The key that was used, which is the popup one after a swipe up.
         * @param row The row of the key, from 0.
         * @param col The column of the key, from 0.
         * @param how "tap", "hold" or "swipe".
         * @param count How many times the key was sent, more than 1 if it repeated while held.
         * @param modifiers The other modifier keys that were active, like "CTRL+ALT", or {@code null}.
         */
        default void onExtraKeyUsed(ExtraKeyButton buttonInfo, int row, int col, String how, int count, @Nullable String modifiers) {}

    }


    /** Defines the default value for {@link #mButtonTextColor}. */
    public static final int DEFAULT_BUTTON_TEXT_COLOR = ExtraKeysStyle.KEY_TEXT_COLOR;
    /** Defines the default value for {@link #mButtonActiveTextColor}. */
    public static final int DEFAULT_BUTTON_ACTIVE_TEXT_COLOR = ExtraKeysStyle.ACCENT_COLOR;
    /** Defines the default value for {@link #mButtonBackgroundColor}. */
    public static final int DEFAULT_BUTTON_BACKGROUND_COLOR = 0x00000000;
    /** Defines the default value for {@link #mButtonActiveBackgroundColor}. */
    public static final int DEFAULT_BUTTON_ACTIVE_BACKGROUND_COLOR = ExtraKeysStyle.KEY_PRESSED_COLOR;


    /** Defines the minimum allowed duration in milliseconds for {@link #mLongPressTimeout}. */
    public static final int MIN_LONG_PRESS_DURATION = 200;
    /** Defines the maximum allowed duration in milliseconds for {@link #mLongPressTimeout}. */
    public static final int MAX_LONG_PRESS_DURATION = 3000;
    /** Defines the fallback duration in milliseconds for {@link #mLongPressTimeout}. */
    public static final int FALLBACK_LONG_PRESS_DURATION = 400;

    /** Defines the minimum allowed duration in milliseconds for {@link #mLongPressRepeatDelay}. */
    public static final int MIN_LONG_PRESS__REPEAT_DELAY = 5;
    /** Defines the maximum allowed duration in milliseconds for {@link #mLongPressRepeatDelay}. */
    public static final int MAX_LONG_PRESS__REPEAT_DELAY = 2000;
    /** Defines the default duration in milliseconds for {@link #mLongPressRepeatDelay}. */
    public static final int DEFAULT_LONG_PRESS_REPEAT_DELAY = 80;



    /** The implementation of the {@link IExtraKeysView} that acts as a client for the {@link ExtraKeysView}. */
    private IExtraKeysView mExtraKeysViewClient;

    /** The map for the {@link SpecialButton} and their {@link SpecialButtonState}. Defaults to
     * the one returned by {@link #getDefaultSpecialButtons(ExtraKeysView)}. */
    private Map<SpecialButton, SpecialButtonState> mSpecialButtons;

    /** The keys for the {@link SpecialButton} added to {@link #mSpecialButtons}. This is automatically
     * set when the call to {@link #setSpecialButtons(Map)} is made. */
    private Set<String> mSpecialButtonsKeys;


    /**
     * The list of keys for which auto repeat of key should be triggered if its extra keys button
     * is long pressed. This is done by calling {@link IExtraKeysView#onExtraKeyButtonClick(View, ExtraKeyButton, Button)}
     * every {@link #mLongPressRepeatDelay} seconds after {@link #mLongPressTimeout} has passed.
     * The default keys are defined by {@link ExtraKeysConstants#PRIMARY_REPETITIVE_KEYS}.
     */
    private List<String> mRepetitiveKeys;


    /** The text color for the extra keys button. Defaults to {@link #DEFAULT_BUTTON_TEXT_COLOR}. */
    private int mButtonTextColor;
    /** The text color for the extra keys button when its active.
     * Defaults to {@link #DEFAULT_BUTTON_ACTIVE_TEXT_COLOR}. */
    private int mButtonActiveTextColor;
    /** The background color for the extra keys button. Defaults to {@link #DEFAULT_BUTTON_BACKGROUND_COLOR}. */
    private int mButtonBackgroundColor;
    /** The background color for the extra keys button when its active. Defaults to
     * {@link #DEFAULT_BUTTON_ACTIVE_BACKGROUND_COLOR}. */
    private int mButtonActiveBackgroundColor;

    /** Defines whether text for the extra keys button should be all capitalized automatically. */
    private boolean mButtonTextAllCaps = true;


    /**
     * Defines the duration in milliseconds before a press turns into a long press. The default
     * duration used is the one returned by a call to {@link ViewConfiguration#getLongPressTimeout()}
     * which will return the system defined duration which can be changed in accessibility settings.
     * The duration must be in between {@link #MIN_LONG_PRESS_DURATION} and {@link #MAX_LONG_PRESS_DURATION},
     * otherwise {@link #FALLBACK_LONG_PRESS_DURATION} is used.
     */
    private int mLongPressTimeout;

    /**
     * Defines the duration in milliseconds for the delay between trigger of each repeat of
     * {@link #mRepetitiveKeys}. The default value is defined by {@link #DEFAULT_LONG_PRESS_REPEAT_DELAY}.
     * The duration must be in between {@link #MIN_LONG_PRESS__REPEAT_DELAY} and
     * {@link #MAX_LONG_PRESS__REPEAT_DELAY}, otherwise {@link #DEFAULT_LONG_PRESS_REPEAT_DELAY} is used.
     */
    private int mLongPressRepeatDelay;


    /** The popup window shown if {@link ExtraKeyButton#getPopup()} returns a {@code non-null} value
     * and a swipe up action is done on an extra key. */
    private PopupWindow mPopupWindow;

    /** The key press preview bubble shown above the pressed key. */
    private PopupWindow mPreviewWindow;

    private ScheduledExecutorService mScheduledExecutor;
    private Handler mHandler;
    private SpecialButtonsLongHoldRunnable mSpecialButtonsLongHoldRunnable;
    private int mLongPressCount;

    /** The row of variants shown while a key that has them is held, or {@code null}. */
    @Nullable private PopupWindow mVariantsWindow;
    @Nullable private android.widget.LinearLayout mVariantsRow;
    private final List<ExtraKeyCapView> mVariantViews = new ArrayList<>();
    /** The variant the finger is on, or -1 before it slides. */
    private int mVariantSelected = -1;
    /** Whether the finger has lifted, leaving the row open to tap. */
    private boolean mVariantsSticky;
    @Nullable private Runnable mVariantsRunnable;
    /** Where the finger was when the row appeared, to tell a slide from a still hold. */
    private float mVariantsStartX, mVariantsStartY;
    private float mLastRawX, mLastRawY;


    public ExtraKeysView(Context context, AttributeSet attrs) {
        super(context, attrs);

        setRepetitiveKeys(ExtraKeysConstants.PRIMARY_REPETITIVE_KEYS);
        setSpecialButtons(getDefaultSpecialButtons(this));
        setButtonColors(DEFAULT_BUTTON_TEXT_COLOR, DEFAULT_BUTTON_ACTIVE_TEXT_COLOR,
                    DEFAULT_BUTTON_BACKGROUND_COLOR, DEFAULT_BUTTON_ACTIVE_BACKGROUND_COLOR);
        setLongPressTimeout(ViewConfiguration.getLongPressTimeout());
        setLongPressRepeatDelay(DEFAULT_LONG_PRESS_REPEAT_DELAY);
    }


    /** Get {@link #mExtraKeysViewClient}. */
    public IExtraKeysView getExtraKeysViewClient() {
        return mExtraKeysViewClient;
    }

    /** Set {@link #mExtraKeysViewClient}. */
    public void setExtraKeysViewClient(IExtraKeysView extraKeysViewClient) {
        mExtraKeysViewClient = extraKeysViewClient;
    }


    /** Get {@link #mRepetitiveKeys}. */
    public List<String> getRepetitiveKeys() {
        if (mRepetitiveKeys == null) return null;
        return mRepetitiveKeys.stream().map(String::new).collect(Collectors.toList());
    }

    /** Set {@link #mRepetitiveKeys}. Must not be {@code null}. */
    public void setRepetitiveKeys(@NonNull List<String> repetitiveKeys) {
        mRepetitiveKeys = repetitiveKeys;
    }


    /** Get {@link #mSpecialButtons}. */
    public Map<SpecialButton, SpecialButtonState> getSpecialButtons() {
        if (mSpecialButtons == null) return null;
        return mSpecialButtons.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Get {@link #mSpecialButtonsKeys}. */
    public Set<String> getSpecialButtonsKeys() {
        if (mSpecialButtonsKeys == null) return null;
        return mSpecialButtonsKeys.stream().map(String::new).collect(Collectors.toSet());
    }

    /** Set {@link #mSpecialButtonsKeys}. Must not be {@code null}. */
    public void setSpecialButtons(@NonNull Map<SpecialButton, SpecialButtonState> specialButtons) {
        mSpecialButtons = specialButtons;
        mSpecialButtonsKeys = this.mSpecialButtons.keySet().stream().map(SpecialButton::getKey).collect(Collectors.toSet());
    }


    /**
     * Set the {@link ExtraKeysView} button colors.
     *
     * @param buttonTextColor The value for {@link #mButtonTextColor}.
     * @param buttonActiveTextColor The value for {@link #mButtonActiveTextColor}.
     * @param buttonBackgroundColor The value for {@link #mButtonBackgroundColor}.
     * @param buttonActiveBackgroundColor The value for {@link #mButtonActiveBackgroundColor}.
     */
    public void setButtonColors(int buttonTextColor, int buttonActiveTextColor, int buttonBackgroundColor, int buttonActiveBackgroundColor) {
        mButtonTextColor = buttonTextColor;
        mButtonActiveTextColor = buttonActiveTextColor;
        mButtonBackgroundColor = buttonBackgroundColor;
        mButtonActiveBackgroundColor = buttonActiveBackgroundColor;
    }


    /** Get {@link #mButtonTextColor}. */
    public int getButtonTextColor() {
        return mButtonTextColor;
    }

    /** Set {@link #mButtonTextColor}. */
    public void setButtonTextColor(int buttonTextColor) {
        mButtonTextColor = buttonTextColor;
    }


    /** Get {@link #mButtonActiveTextColor}. */
    public int getButtonActiveTextColor() {
        return mButtonActiveTextColor;
    }

    /** Set {@link #mButtonActiveTextColor}. */
    public void setButtonActiveTextColor(int buttonActiveTextColor) {
        mButtonActiveTextColor = buttonActiveTextColor;
    }


    /** Get {@link #mButtonBackgroundColor}. */
    public int getButtonBackgroundColor() {
        return mButtonBackgroundColor;
    }

    /** Set {@link #mButtonBackgroundColor}. */
    public void setButtonBackgroundColor(int buttonBackgroundColor) {
        mButtonBackgroundColor = buttonBackgroundColor;
    }


    /** Get {@link #mButtonActiveBackgroundColor}. */
    public int getButtonActiveBackgroundColor() {
        return mButtonActiveBackgroundColor;
    }

    /** Set {@link #mButtonActiveBackgroundColor}. */
    public void setButtonActiveBackgroundColor(int buttonActiveBackgroundColor) {
        mButtonActiveBackgroundColor = buttonActiveBackgroundColor;
    }

    /** Set {@link #mButtonTextAllCaps}. */
    public void setButtonTextAllCaps(boolean buttonTextAllCaps) {
        mButtonTextAllCaps = buttonTextAllCaps;
    }


    /** Get {@link #mLongPressTimeout}. */
    public int getLongPressTimeout() {
        return mLongPressTimeout;
    }

    /** Set {@link #mLongPressTimeout}. */
    public void setLongPressTimeout(int longPressDuration) {
        if (longPressDuration >= MIN_LONG_PRESS_DURATION && longPressDuration <= MAX_LONG_PRESS_DURATION) {
            mLongPressTimeout = longPressDuration;
        } else {
                mLongPressTimeout = FALLBACK_LONG_PRESS_DURATION;
        }
    }

    /** Get {@link #mLongPressRepeatDelay}. */
    public int getLongPressRepeatDelay() {
        return mLongPressRepeatDelay;
    }

    /** Set {@link #mLongPressRepeatDelay}. */
    public void setLongPressRepeatDelay(int longPressRepeatDelay) {
        if (mLongPressRepeatDelay >= MIN_LONG_PRESS__REPEAT_DELAY && mLongPressRepeatDelay <= MAX_LONG_PRESS__REPEAT_DELAY) {
            mLongPressRepeatDelay = longPressRepeatDelay;
        } else {
            mLongPressRepeatDelay = DEFAULT_LONG_PRESS_REPEAT_DELAY;
        }
    }


    /** Get the default map that can be used for {@link #mSpecialButtons}. */
    @NonNull
    public Map<SpecialButton, SpecialButtonState> getDefaultSpecialButtons(ExtraKeysView extraKeysView) {
        return new HashMap<SpecialButton, SpecialButtonState>() {{
            put(SpecialButton.CTRL, new SpecialButtonState(extraKeysView));
            put(SpecialButton.ALT, new SpecialButtonState(extraKeysView));
            put(SpecialButton.SHIFT, new SpecialButtonState(extraKeysView));
            put(SpecialButton.FN, new SpecialButtonState(extraKeysView));
        }};
    }



    /**
     * Reload this instance of {@link ExtraKeysView} with the info passed in {@code extraKeysInfo}.
     *
     * @param extraKeysInfo The {@link ExtraKeysInfo} that defines the necessary info for the extra keys.
     */
    @SuppressLint("ClickableViewAccessibility")
    public void reload(ExtraKeysInfo extraKeysInfo) {
        if (extraKeysInfo == null)
            return;

        for(SpecialButtonState state : mSpecialButtons.values())
            state.buttons = new ArrayList<>();

        dismissVariants();
        removeAllViews();
        setBackgroundColor(ExtraKeysStyle.PANEL_COLOR);

        ExtraKeyButton[][] buttons = extraKeysInfo.getMatrix();

        setRowCount(buttons.length);
        setColumnCount(maximumLength(buttons));

        for (int row = 0; row < buttons.length; row++) {
            for (int col = 0; col < buttons[row].length; col++) {
                final ExtraKeyButton buttonInfo = buttons[row][col];
                final int keyRow = row;
                final int keyCol = col;

                final boolean isSpecial = isSpecialButton(buttonInfo);
                ExtraKeyCapView button;
                if (isSpecial) {
                    button = createSpecialButton(buttonInfo.getKey(), true);
                    if (button == null) return;
                } else {
                    button = new ExtraKeyCapView(getContext());
                }

                button.setText(buttonInfo.getDisplay());
                button.setAllCaps(mButtonTextAllCaps);
                if (buttonInfo.getPopup() != null)
                    button.setHintText(buttonInfo.getPopup().getDisplay());
                button.setHasVariants(buttonInfo.hasVariants());

                button.setOnClickListener(view -> {
                    performExtraKeyButtonHapticFeedback(view, buttonInfo, button);
                    onAnyExtraKeyButtonClick(view, buttonInfo, button);
                });

                button.setOnTouchListener((view, event) -> {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            dismissVariants();
                            mLastRawX = event.getRawX();
                            mLastRawY = event.getRawY();
                            button.setPressedVisual(true);
                            // Sending a key turns the modifiers off, so remember them from before
                            mModifiersOnDown = getActiveModifiers(buttonInfo);
                            if (!isSpecial)
                                showPreview(button, buttonInfo.getDisplay());
                            // Start long press scheduled executors which will be stopped in next MotionEvent
                            startScheduledExecutors(view, buttonInfo, button, keyRow, keyCol);
                            return true;

                        case MotionEvent.ACTION_MOVE:
                            mLastRawX = event.getRawX();
                            mLastRawY = event.getRawY();
                            if (mVariantsWindow != null) {
                                trackVariant(event.getRawX(), event.getRawY());
                                return true;
                            }
                            if (buttonInfo.getPopup() != null) {
                                // Show popup on swipe up
                                if (mPopupWindow == null && event.getY() < 0) {
                                    stopScheduledExecutors();
                                    button.setPressedVisual(false);
                                    dismissPreview();
                                    showPopup(view, buttonInfo.getPopup());
                                }
                                if (mPopupWindow != null && event.getY() > 0) {
                                    button.setPressedVisual(true);
                                    dismissPopup();
                                }
                            }
                            return true;

                        case MotionEvent.ACTION_CANCEL:
                            button.setPressedVisual(false);
                            dismissPreview();
                            stopScheduledExecutors();
                            if (mVariantsWindow != null) {
                                dismissVariants();
                                return true;
                            }
                            if (mLongPressCount > 0)
                                onExtraKeyUsed(buttonInfo, keyRow, keyCol, "hold", mLongPressCount);
                            return true;

                        case MotionEvent.ACTION_UP:
                            button.setPressedVisual(false);
                            dismissPreview();
                            stopScheduledExecutors();
                            if (mVariantsWindow != null) {
                                // Slid onto one: send it. Held still: leave the row open to tap
                                if (mVariantSelected >= 0) sendVariant(view, buttonInfo, button, mVariantSelected, keyRow, keyCol);
                                else mVariantsSticky = true;
                                return true;
                            }
                            if (mPopupWindow != null) {
                                if (buttonInfo.getPopup() != null)
                                    onExtraKeyUsed(buttonInfo.getPopup(), keyRow, keyCol, "swipe", 1);
                            } else {
                                onExtraKeyUsed(buttonInfo, keyRow, keyCol, mLongPressCount > 0 ? "hold" : "tap", Math.max(1, mLongPressCount));
                            }
                            // If ACTION_UP up was not from a repetitive key or was with a key with a popup button
                            if (mLongPressCount == 0 || mPopupWindow != null) {
                                // Trigger popup button click if swipe up complete
                                if (mPopupWindow != null) {
                                    dismissPopup();
                                    if (buttonInfo.getPopup() != null) {
                                        onAnyExtraKeyButtonClick(view, buttonInfo.getPopup(), button);
                                    }
                                } else {
                                    view.performClick();
                                }
                            }
                            return true;

                        default:
                            return true;
                    }
                });

                LayoutParams param = new GridLayout.LayoutParams();
                param.width = 0;
                param.height = 0;
                param.setMargins(0, 0, 0, 0);
                param.columnSpec = GridLayout.spec(col, GridLayout.FILL, 1.f);
                param.rowSpec = GridLayout.spec(row, GridLayout.FILL, 1.f);
                button.setLayoutParams(param);

                addView(button);
            }
        }
    }



    /** The modifiers that were active when the current touch began. */
    @Nullable private String mModifiersOnDown;

    /** The active modifier keys other than {@code pressed}, like "CTRL+ALT", or {@code null}. */
    @Nullable
    private String getActiveModifiers(ExtraKeyButton pressed) {
        StringBuilder modifiers = new StringBuilder();
        for (Map.Entry<SpecialButton, SpecialButtonState> entry : mSpecialButtons.entrySet()) {
            String key = entry.getKey().getKey();
            if (!entry.getValue().isActive || key.equals(pressed.getKey())) continue;
            if (modifiers.length() > 0) modifiers.append('+');
            modifiers.append(key);
        }
        return modifiers.length() == 0 ? null : modifiers.toString();
    }

    private void onExtraKeyUsed(ExtraKeyButton buttonInfo, int row, int col, String how, int count) {
        if (mExtraKeysViewClient != null)
            mExtraKeysViewClient.onExtraKeyUsed(buttonInfo, row, col, how, count, mModifiersOnDown);
    }

    private void onExtraKeyButtonClick(View view, ExtraKeyButton buttonInfo, Button button) {
        if (mExtraKeysViewClient != null)
            mExtraKeysViewClient.onExtraKeyButtonClick(view, buttonInfo, button);
    }

    private void performExtraKeyButtonHapticFeedback(View view, ExtraKeyButton buttonInfo, Button button) {
        if (mExtraKeysViewClient != null) {
            // If client handled the feedback, then just return
            if (mExtraKeysViewClient.performExtraKeyButtonHapticFeedback(view, buttonInfo, button))
                return;
        }

        if (Settings.System.getInt(getContext().getContentResolver(),
            Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) != 0) {

            if (Build.VERSION.SDK_INT >= 28) {
                button.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            } else {
                // Perform haptic feedback only if no total silence mode enabled.
                if (Settings.Global.getInt(getContext().getContentResolver(), "zen_mode", 0) != 2) {
                    button.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
            }
        }
    }



    private void onAnyExtraKeyButtonClick(View view, @NonNull ExtraKeyButton buttonInfo, Button button) {
        if (isSpecialButton(buttonInfo)) {
            if (mLongPressCount > 0) return;
            SpecialButtonState state = mSpecialButtons.get(SpecialButton.valueOf(buttonInfo.getKey()));
            if (state == null) return;

            // Toggle active state and disable lock state if new state is not active
            state.setIsActive(!state.isActive);
            if (!state.isActive)
                state.setIsLocked(false);
        } else {
            onExtraKeyButtonClick(view, buttonInfo, button);
        }
    }


    private void startScheduledExecutors(View view, ExtraKeyButton buttonInfo, ExtraKeyCapView button, int row, int col) {
        stopScheduledExecutors();
        mLongPressCount = 0;
        if (buttonInfo.hasVariants()) {
            // Holding shows the variants, in place of repeating or locking
            if (mHandler == null)
                mHandler = new Handler(Looper.getMainLooper());
            mVariantsRunnable = () -> {
                mVariantsRunnable = null;
                mLongPressCount++;
                dismissPreview();
                showVariants(view, buttonInfo, button, row, col);
            };
            mHandler.postDelayed(mVariantsRunnable, mLongPressTimeout);
        } else if (mRepetitiveKeys.contains(buttonInfo.getKey())) {
            // Auto repeat key if long pressed until ACTION_UP stops it by calling stopScheduledExecutors.
            // Currently, only one (last) repeat key can run at a time. Old ones are stopped.
            mScheduledExecutor = Executors.newSingleThreadScheduledExecutor();
            mScheduledExecutor.scheduleWithFixedDelay(() -> {
                mLongPressCount++;
                onExtraKeyButtonClick(view, buttonInfo, button);
            }, mLongPressTimeout, mLongPressRepeatDelay, TimeUnit.MILLISECONDS);
        } else if (isSpecialButton(buttonInfo)) {
            // Lock the key if long pressed by running mSpecialButtonsLongHoldRunnable after
            // waiting for mLongPressTimeout milliseconds. If user does not long press, then the
            // ACTION_UP triggered will cancel the runnable by calling stopScheduledExecutors before
            // it has a chance to run.
            SpecialButtonState state = mSpecialButtons.get(SpecialButton.valueOf(buttonInfo.getKey()));
            if (state == null) return;
            if (mHandler == null)
                mHandler = new Handler(Looper.getMainLooper());
            mSpecialButtonsLongHoldRunnable = new SpecialButtonsLongHoldRunnable(state);
            mHandler.postDelayed(mSpecialButtonsLongHoldRunnable, mLongPressTimeout);
        }
    }

    private void stopScheduledExecutors() {
        if (mScheduledExecutor != null) {
            mScheduledExecutor.shutdownNow();
            mScheduledExecutor = null;
        }

        if (mSpecialButtonsLongHoldRunnable != null && mHandler != null) {
            mHandler.removeCallbacks(mSpecialButtonsLongHoldRunnable);
            mSpecialButtonsLongHoldRunnable = null;
        }

        if (mVariantsRunnable != null && mHandler != null) {
            mHandler.removeCallbacks(mVariantsRunnable);
            mVariantsRunnable = null;
        }
    }

    /** Show the variants of the held key in a row above it, or below it if the keys are at the top. */
    private void showVariants(View view, ExtraKeyButton buttonInfo, ExtraKeyCapView button, int row, int col) {
        List<ExtraKeyButton> variants = buttonInfo.getVariants();
        int count = variants.size();
        int pad = Math.round(ExtraKeysStyle.dp(getContext(), 4));
        int keyHeight = view.getHeight();
        int keyWidth = Math.min(view.getWidth(), (getWidth() - 2 * pad) / count);
        if (keyWidth <= 0 || keyHeight <= 0) return;

        android.widget.LinearLayout rowView = new android.widget.LinearLayout(getContext());
        rowView.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        rowView.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(ExtraKeysStyle.SHEET_COLOR);
        background.setCornerRadius(ExtraKeysStyle.dp(getContext(), ExtraKeysStyle.CORNER_RADIUS_DP + 2));
        background.setStroke(Math.max(1, Math.round(ExtraKeysStyle.dp(getContext(), ExtraKeysStyle.STROKE_WIDTH_DP))),
            ExtraKeysStyle.BORDER_COLOR);
        rowView.setBackground(background);

        mVariantViews.clear();
        for (int i = 0; i < count; i++) {
            ExtraKeyButton variant = variants.get(i);
            ExtraKeyCapView cap = new ExtraKeyCapView(getContext());
            cap.setText(variant.getDisplay());
            cap.setAllCaps(mButtonTextAllCaps);
            final int index = i;
            cap.setOnClickListener(v -> {
                if (mVariantsSticky) sendVariant(view, buttonInfo, button, index, row, col);
            });
            rowView.addView(cap, new android.widget.LinearLayout.LayoutParams(keyWidth, keyHeight));
            mVariantViews.add(cap);
        }

        int total = keyWidth * count + 2 * pad;
        int[] key = new int[2];
        view.getLocationOnScreen(key);
        int[] keys = new int[2];
        getLocationOnScreen(keys);
        // Centred over the key, kept inside the extra keys
        int left = key[0] + view.getWidth() / 2 - total / 2;
        left = Math.max(keys[0], Math.min(left, keys[0] + getWidth() - total));
        int height = keyHeight + 2 * pad;

        mVariantsRow = rowView;
        mVariantSelected = -1;
        mVariantsSticky = false;
        mVariantsStartX = mLastRawX;
        mVariantsStartY = mLastRawY;
        mVariantsWindow = new PopupWindow(rowView, total, height, false);
        mVariantsWindow.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        mVariantsWindow.setOutsideTouchable(true);
        mVariantsWindow.setTouchable(true);
        mVariantsWindow.setOnDismissListener(() -> {
            mVariantsWindow = null;
            mVariantsRow = null;
            mVariantViews.clear();
            mVariantSelected = -1;
            mVariantsSticky = false;
        });
        try {
            mVariantsWindow.showAsDropDown(view, left - key[0], hasRoomAbove(view, height + pad) ? -(keyHeight + height + pad) : 0);
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Exception e) {
            mVariantsWindow = null;
            mVariantsRow = null;
        }
    }

    /** Light up the variant under the finger once it slides. */
    private void trackVariant(float rawX, float rawY) {
        if (mVariantsRow == null || mVariantViews.isEmpty()) return;
        if (mVariantSelected < 0) {
            int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (Math.abs(rawX - mVariantsStartX) < slop && Math.abs(rawY - mVariantsStartY) < slop) return;
        }
        int[] location = new int[2];
        mVariantViews.get(0).getLocationOnScreen(location);
        int width = mVariantViews.get(0).getWidth();
        if (width <= 0) return;
        int index = (int) Math.floor((rawX - location[0]) / width);
        index = Math.max(0, Math.min(index, mVariantViews.size() - 1));
        if (index == mVariantSelected) return;
        if (mVariantSelected >= 0) mVariantViews.get(mVariantSelected).setModifierState(false, false);
        mVariantSelected = index;
        mVariantViews.get(index).setModifierState(true, false);
        mVariantsRow.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void sendVariant(View view, ExtraKeyButton buttonInfo, Button button, int index, int row, int col) {
        List<ExtraKeyButton> variants = buttonInfo.getVariants();
        dismissVariants();
        if (index < 0 || index >= variants.size()) return;
        ExtraKeyButton variant = variants.get(index);
        performExtraKeyButtonHapticFeedback(view, variant, button);
        onExtraKeyUsed(variant, row, col, "variant", 1);
        // Not counted as a hold, so special keys toggle as on a tap
        mLongPressCount = 0;
        onAnyExtraKeyButtonClick(view, variant, button);
    }

    /** Close the variants row if it's open. Returns whether it was. */
    public boolean dismissVariants() {
        if (mVariantsWindow == null) return false;
        try {
            mVariantsWindow.dismiss();
        } catch (Exception ignored) {}
        mVariantsWindow = null;
        mVariantsRow = null;
        mVariantViews.clear();
        mVariantSelected = -1;
        mVariantsSticky = false;
        return true;
    }

    private class SpecialButtonsLongHoldRunnable implements Runnable {
        private final SpecialButtonState mState;

        public SpecialButtonsLongHoldRunnable(SpecialButtonState state) {
            mState = state;
        }

        public void run() {
            // Toggle active and lock state
            mState.setIsLocked(!mState.isActive);
            mState.setIsActive(!mState.isActive);
            mLongPressCount++;
        }
    }



    /** Whether something this high fits above a key: not when the keys are at the top of the screen. */
    private static boolean hasRoomAbove(View view, int height) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        android.graphics.Rect frame = new android.graphics.Rect();
        view.getWindowVisibleDisplayFrame(frame);
        return location[1] - height >= frame.top;
    }

    void showPopup(View view, ExtraKeyButton extraButton) {
        int width = view.getMeasuredWidth();
        int height = view.getMeasuredHeight();
        ExtraKeyCapView button;
        if (isSpecialButton(extraButton)) {
            button = createSpecialButton(extraButton.getKey(), false);
            if (button == null) return;
        } else {
            button = new ExtraKeyCapView(getContext());
        }
        button.setText(extraButton.getDisplay());
        button.setAllCaps(mButtonTextAllCaps);
        button.setPadding(0, 0, 0, 0);
        button.setMinHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        button.setWidth(width);
        button.setHeight(height);
        button.setPressedVisual(true);
        mPopupWindow = new PopupWindow(this);
        mPopupWindow.setBackgroundDrawable(null);
        mPopupWindow.setWidth(LayoutParams.WRAP_CONTENT);
        mPopupWindow.setHeight(LayoutParams.WRAP_CONTENT);
        mPopupWindow.setContentView(button);
        mPopupWindow.setOutsideTouchable(true);
        mPopupWindow.setFocusable(false);
        mPopupWindow.showAsDropDown(view, 0, hasRoomAbove(view, height) ? -2 * height : 0);
    }

    private void dismissPopup() {
        mPopupWindow.setContentView(null);
        mPopupWindow.dismiss();
        mPopupWindow = null;
    }

    /** Show an enlarged bubble with the key label above the pressed key, like phone keyboards. */
    private void showPreview(View view, String label) {
        dismissPreview();
        int width = view.getWidth();
        int height = view.getHeight();
        if (width <= 0 || height <= 0 || label == null || label.isEmpty()) return;

        int previewWidth = Math.round(width * 1.4f);
        int previewHeight = Math.round(height * 1.25f);

        TextView preview = new TextView(getContext());
        preview.setText(label);
        preview.setAllCaps(mButtonTextAllCaps);
        preview.setSingleLine(true);
        preview.setGravity(Gravity.CENTER);
        preview.setTextColor(ExtraKeysStyle.KEY_TEXT_COLOR);
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        preview.setBackground(ExtraKeysStyle.keyBackground(getContext(), ExtraKeysStyle.KEY_PRESSED_COLOR, 0));

        mPreviewWindow = new PopupWindow(preview, previewWidth, previewHeight, false);
        mPreviewWindow.setBackgroundDrawable(null);
        mPreviewWindow.setTouchable(false);
        mPreviewWindow.setAnimationStyle(0);
        try {
            mPreviewWindow.showAsDropDown(view, -(previewWidth - width) / 2, hasRoomAbove(view, previewHeight) ? -(height + previewHeight) : 0);
        } catch (Exception e) {
            mPreviewWindow = null;
        }
    }

    private void dismissPreview() {
        if (mPreviewWindow == null) return;
        try {
            mPreviewWindow.dismiss();
        } catch (Exception ignored) {}
        mPreviewWindow = null;
    }



    /** Check whether a {@link ExtraKeyButton} is a {@link SpecialButton}. */
    public boolean isSpecialButton(ExtraKeyButton button) {
        return mSpecialButtonsKeys.contains(button.getKey());
    }

    /**
     * Read whether {@link SpecialButton} registered in {@link #mSpecialButtons} is active or not.
     *
     * @param specialButton The {@link SpecialButton} to read.
     * @param autoSetInActive Set to {@code true} if {@link SpecialButtonState#isActive} should be
     *                        set {@code false} if button is not locked.
     * @return Returns {@code null} if button does not exist in {@link #mSpecialButtons}. If button
     *         exists, then returns {@code true} if the button is created in {@link ExtraKeysView}
     *         and is active, otherwise {@code false}.
     */
    @Nullable
    public Boolean readSpecialButton(SpecialButton specialButton, boolean autoSetInActive) {
        SpecialButtonState state = mSpecialButtons.get(specialButton);
        if (state == null) return null;

        if (!state.isCreated || !state.isActive)
            return false;

        // Disable active state only if not locked
        if (autoSetInActive && !state.isLocked)
            state.setIsActive(false);

        return true;
    }

    private ExtraKeyCapView createSpecialButton(String buttonKey, boolean needUpdate) {
        SpecialButtonState state = mSpecialButtons.get(SpecialButton.valueOf(buttonKey));
        if (state == null) return null;
        state.setIsCreated(true);
        ExtraKeyCapView button = new ExtraKeyCapView(getContext());
        button.setModifierState(state.isActive, state.isLocked);
        if (needUpdate) {
            state.buttons.add(button);
        }
        return button;
    }



    /**
     * General util function to compute the longest column length in a matrix.
     */
    static int maximumLength(Object[][] matrix) {
        int m = 0;
        for (Object[] row : matrix)
            m = Math.max(m, row.length);
        return m;
    }

}
