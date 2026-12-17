package com.termux.shared.terminal.io.extrakeys;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;

import androidx.annotation.Nullable;

/**
 * A single key of the {@link ExtraKeysView} drawn as a rounded keycap. It can show a small hint
 * for its swipe-up popup key and an active/locked state for modifier keys.
 */
@SuppressLint("ViewConstructor")
public class ExtraKeyCapView extends Button {

    /** Only after a key is let go of: a press shows at once. */
    private static final int FADE_MS = 200;

    /** The keycap, kept so its color can fade without a new drawable for every frame. */
    private final GradientDrawable mCap = new GradientDrawable();
    private int mCapColor;
    @Nullable private ValueAnimator mFade;

    private final Paint mHintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable private String mHintText;
    private boolean mPressedVisual;
    private boolean mModifierActive;
    private boolean mModifierLocked;
    /** Whether holding the key shows variants, marked with three small dots. */
    private boolean mHasVariants;

    public ExtraKeyCapView(Context context) {
        super(context, null, 0);

        setPadding(0, 0, 0, 0);
        setMinHeight(0);
        setMinWidth(0);
        setMinimumHeight(0);
        setMinimumWidth(0);
        setGravity(Gravity.CENTER);
        setSingleLine(true);
        setEllipsize(null);
        setStateListAnimator(null);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, ExtraKeysStyle.KEY_TEXT_SIZE_SP);
        setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 26) {
            setAutoSizeTextTypeUniformWithConfiguration(ExtraKeysStyle.KEY_MIN_TEXT_SIZE_SP,
                ExtraKeysStyle.KEY_TEXT_SIZE_SP, 1, TypedValue.COMPLEX_UNIT_SP);
        }

        mHintPaint.setColor(ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
        mHintPaint.setTextAlign(Paint.Align.RIGHT);
        mHintPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
            ExtraKeysStyle.KEY_HINT_TEXT_SIZE_SP, context.getResources().getDisplayMetrics()));

        mLockPaint.setColor(ExtraKeysStyle.ON_ACCENT_TEXT_COLOR);

        mCap.setCornerRadius(ExtraKeysStyle.dp(context, ExtraKeysStyle.CORNER_RADIUS_DP));
        int h = ExtraKeysStyle.insetHorizontalPx(context);
        int v = ExtraKeysStyle.insetVerticalPx(context);
        setBackground(new InsetDrawable(mCap, h, v, h, v));

        updateVisual();
    }

    /** Set the label of the swipe-up popup key to show in the top right corner. */
    public void setHintText(@Nullable String hintText) {
        mHintText = TextUtils.isEmpty(hintText) ? null : hintText;
        invalidate();
    }

    /** Mark the key as having variants to show when it's held. */
    public void setHasVariants(boolean hasVariants) {
        if (mHasVariants == hasVariants) return;
        mHasVariants = hasVariants;
        invalidate();
    }

    /** Show the key as pressed or not. */
    public void setPressedVisual(boolean pressed) {
        if (mPressedVisual == pressed) return;
        mPressedVisual = pressed;
        updateVisual();
    }

    /** Show the active/locked state of a modifier key like CTRL. */
    public void setModifierState(boolean active, boolean locked) {
        mModifierActive = active;
        mModifierLocked = active && locked;
        updateVisual();
    }

    private void updateVisual() {
        boolean accent = mModifierActive && !mPressedVisual;
        setCapColor(accent ? ExtraKeysStyle.ACCENT_COLOR
            : mPressedVisual ? ExtraKeysStyle.KEY_PRESSED_COLOR : ExtraKeysStyle.REST_COLOR);
        mCap.setStroke(mModifierLocked ? Math.max(1, Math.round(ExtraKeysStyle.dp(getContext(), ExtraKeysStyle.STROKE_WIDTH_DP))) : 0,
            ExtraKeysStyle.KEY_TEXT_COLOR);
        setTextColor(accent ? ExtraKeysStyle.ON_ACCENT_TEXT_COLOR : ExtraKeysStyle.KEY_TEXT_COLOR);
        invalidate();
    }

    /** Fade the keycap to {@code color}, or set it right away while the key isn't on screen. */
    private void setCapColor(int color) {
        if (mFade != null) mFade.cancel();
        mFade = null;
        if (!isAttachedToWindow() || mPressedVisual || color == mCapColor) {
            mCapColor = color;
            mCap.setColor(color);
            return;
        }
        mFade = ValueAnimator.ofArgb(mCapColor, color);
        mFade.setDuration(FADE_MS);
        mFade.addUpdateListener(animation -> {
            mCapColor = (int) animation.getAnimatedValue();
            mCap.setColor(mCapColor);
        });
        mFade.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mFade != null) mFade.end();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        Context context = getContext();
        int insetH = ExtraKeysStyle.insetHorizontalPx(context);
        int insetV = ExtraKeysStyle.insetVerticalPx(context);

        if (mHintText != null && !mModifierActive) {
            float x = getWidth() - insetH - ExtraKeysStyle.dp(context, 3);
            float y = insetV + ExtraKeysStyle.dp(context, 1) - mHintPaint.ascent();
            canvas.drawText(mHintText, x, y, mHintPaint);
        }

        if (mHasVariants && !mModifierActive) {
            float radius = ExtraKeysStyle.dp(context, 1.1f);
            float gap = ExtraKeysStyle.dp(context, 3.2f);
            float cx = getWidth() - insetH - ExtraKeysStyle.dp(context, 4) - radius;
            float cy = getHeight() - insetV - ExtraKeysStyle.dp(context, 3.5f) - radius;
            mHintPaint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) canvas.drawCircle(cx - i * gap, cy, radius, mHintPaint);
        }

        if (mModifierLocked) {
            float radius = ExtraKeysStyle.dp(context, 2.5f);
            float cx = insetH + ExtraKeysStyle.dp(context, 5);
            float cy = insetV + ExtraKeysStyle.dp(context, 5);
            canvas.drawCircle(cx, cy, radius, mLockPaint);
        }
    }

}
