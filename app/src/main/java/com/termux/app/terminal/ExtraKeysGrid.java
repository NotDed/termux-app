package com.termux.app.terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import com.termux.R;
import com.termux.shared.terminal.io.extrakeys.ExtraKeyCapView;
import com.termux.shared.terminal.io.extrakeys.ExtraKeysStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * Rows of keys drawn like the real extra keys, which can be dragged to another place. It only
 * reports what the user did: the owner changes its data and calls {@link #setRows} again.
 */
final class ExtraKeysGrid extends ViewGroup {

    interface Listener {
        void onTap(int row, int index);

        /** A key was dropped: {@code toIndex} doesn't count the key itself, see {@link ExtraKeysMacro#move}. */
        void onMove(int fromRow, int fromIndex, int toRow, int toIndex);

        default void onRowTap(int row) {}

        default void onRowMove(int fromRow, int toRow) {}
    }

    /** What a key shows. */
    static final class Cell {
        final String label;
        @Nullable final String hint;
        /** Whether the key has long-press variants, shown with three dots. */
        boolean variants;

        Cell(String label, @Nullable String hint) {
            this.label = label;
            this.hint = hint;
        }

        Cell withVariants(boolean variants) {
            this.variants = variants;
            return this;
        }
    }

    private static final int ROW_HEIGHT_DP = 44;
    private static final int HANDLE_WIDTH_DP = 28;

    private final boolean mEditRows;
    /** Each row is one block, dragged from anywhere on it. */
    private final boolean mWholeRows;
    private final Listener mListener;
    private final int mTouchSlop;
    private final List<List<View>> mRows = new ArrayList<>();
    private final List<View> mHandles = new ArrayList<>();
    private final Paint mDropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // The touch being followed. A row is dragged when mFromIndex is -1
    private float mDownX;
    private float mDownY;
    private int mFromRow = -1;
    private int mFromIndex;
    private int mToRow;
    private int mToIndex;
    private boolean mDragging;

    /** @param editRows Show a handle to move each row, and allow dropping keys on a new one. */
    ExtraKeysGrid(Context context, boolean editRows, Listener listener) {
        this(context, editRows, false, listener);
    }

    /** Rows that are only moved up and down as a whole. */
    ExtraKeysGrid(Context context, Listener listener) {
        this(context, true, true, listener);
    }

    private ExtraKeysGrid(Context context, boolean editRows, boolean wholeRows, Listener listener) {
        super(context);
        mEditRows = editRows;
        mWholeRows = wholeRows;
        mListener = listener;
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setWillNotDraw(false);
        setClipChildren(false);
        mDropPaint.setStyle(Paint.Style.STROKE);
        mDropPaint.setStrokeWidth(dp(1.5f));
        mDropPaint.setColor(ExtraKeysStyle.ACCENT_COLOR);
        mDropPaint.setPathEffect(new DashPathEffect(new float[]{dp(5), dp(4)}, 0));
    }

    private int dp(float value) {
        return Math.round(ExtraKeysStyle.dp(getContext(), value));
    }

    private int rowHeight() {
        return dp(ROW_HEIGHT_DP);
    }

    private int keysLeft() {
        return mEditRows ? dp(HANDLE_WIDTH_DP) : 0;
    }

    /** Show these keys, with one or a whole row ({@code selectedIndex} -1) selected, or none with row -1. */
    void setRows(List<List<Cell>> rows, boolean allCaps, int selectedRow, int selectedIndex) {
        mDragging = false;
        mFromRow = -1;
        removeAllViews();
        mRows.clear();
        mHandles.clear();
        for (int r = 0; r < rows.size(); r++) {
            final int row = r;
            if (mEditRows) {
                ImageView handle = new ImageView(getContext());
                handle.setImageResource(R.drawable.ic_tb_drag);
                handle.setScaleType(ImageView.ScaleType.CENTER);
                handle.setColorFilter(r == selectedRow && selectedIndex < 0 ? ExtraKeysStyle.ACCENT_COLOR : ExtraKeysStyle.KEY_HINT_TEXT_COLOR);
                handle.setContentDescription(getContext().getString(R.string.label_extra_keys_row, r + 1));
                handle.setOnClickListener(v -> mListener.onRowTap(row));
                mHandles.add(handle);
                addView(handle);
            }
            List<View> keys = new ArrayList<>();
            for (int k = 0; k < rows.get(r).size(); k++) {
                final int index = k;
                Cell cell = rows.get(r).get(k);
                ExtraKeyCapView key = new ExtraKeyCapView(getContext());
                key.setText(cell.label);
                key.setAllCaps(allCaps);
                key.setHintText(cell.hint);
                key.setHasVariants(cell.variants);
                key.setModifierState(r == selectedRow && k == selectedIndex, false);
                key.setOnClickListener(v -> mListener.onTap(row, index));
                key.setAccessibilityDelegate(new MoveActions(row, index));
                keys.add(key);
                addView(key);
            }
            mRows.add(keys);
        }
        requestLayout();
        invalidate();
    }

    // ---- Layout ----

    private boolean canDropOnNewRow() {
        return mEditRows && mDragging && mFromIndex >= 0;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), rowHeight() * (mRows.size() + (canDropOnNewRow() ? 1 : 0)));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        arrange(false);
    }

    /** Place everything as it would be if the dragged key or row was dropped now. */
    private void arrange(boolean animate) {
        List<List<View>> rows = new ArrayList<>();
        for (List<View> row : mRows) rows.add(new ArrayList<>(row));
        List<View> handles = new ArrayList<>(mHandles);
        List<View> dragged = new ArrayList<>();
        if (mDragging) {
            if (mFromIndex < 0) {
                dragged.add(mHandles.get(mFromRow));
                dragged.addAll(mRows.get(mFromRow));
                rows.add(mToRow, rows.remove(mFromRow));
                handles.add(mToRow, handles.remove(mFromRow));
            } else {
                View key = rows.get(mFromRow).remove(mFromIndex);
                dragged.add(key);
                if (mToRow == rows.size()) rows.add(new ArrayList<>());
                rows.get(mToRow).add(Math.min(mToIndex, rows.get(mToRow).size()), key);
            }
        }
        int height = rowHeight();
        int left = keysLeft();
        for (int r = 0; r < rows.size(); r++) {
            if (r < handles.size()) place(handles.get(r), 0, r * height, left, height, animate, dragged);
            List<View> keys = rows.get(r);
            float width = (getWidth() - left) / (float) Math.max(1, keys.size());
            for (int k = 0; k < keys.size(); k++) {
                int start = left + Math.round(k * width);
                place(keys.get(k), start, r * height, left + Math.round((k + 1) * width) - start, height, animate, dragged);
            }
        }
    }

    private void place(View view, int left, int top, int width, int height, boolean animate, List<View> dragged) {
        boolean held = dragged.contains(view);
        // What is held follows the finger from where it was, and keeps its size
        if (held && view.getWidth() > 0) return;
        float oldX = view.getX();
        float oldY = view.getY();
        boolean wasPlaced = view.getWidth() > 0;
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        view.layout(left, top, left + width, top + height);
        view.animate().cancel();
        if (!animate || !wasPlaced) {
            view.setTranslationX(0);
            view.setTranslationY(0);
            return;
        }
        view.setTranslationX(oldX - left);
        view.setTranslationY(oldY - top);
        view.animate().translationX(0).translationY(0).setDuration(Motion.MOVE_MS).setInterpolator(Motion.STANDARD);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!canDropOnNewRow()) return;
        int inset = dp(4);
        float top = mRows.size() * rowHeight();
        canvas.drawRoundRect(keysLeft() + inset, top + inset, getWidth() - inset, top + rowHeight() - inset, dp(12), dp(12), mDropPaint);
    }

    // ---- Dragging ----

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = event.getX();
                mDownY = event.getY();
                mDragging = false;
                findAt(mDownX, mDownY);
                // On a key the page doesn't scroll, so it can be dragged up and down
                if (mFromRow >= 0) getParent().requestDisallowInterceptTouchEvent(true);
                return mFromRow >= 0;
            case MotionEvent.ACTION_MOVE:
                if (mFromRow < 0) return false;
                if (!mDragging && Math.hypot(event.getX() - mDownX, event.getY() - mDownY) > mTouchSlop) startDrag();
                if (mDragging) drag(event.getX(), event.getY());
                return true;
            case MotionEvent.ACTION_UP:
                if (mDragging) drop();
                else if (mFromRow >= 0) tap();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (mDragging) endDrag();
                mFromRow = -1;
                return true;
        }
        return false;
    }

    private void findAt(float x, float y) {
        mFromRow = (int) (y / rowHeight());
        if (y < 0 || mFromRow >= mRows.size()) {
            mFromRow = -1;
            return;
        }
        if (mWholeRows || x < keysLeft()) {
            mFromIndex = -1;
            return;
        }
        int count = mRows.get(mFromRow).size();
        if (count == 0) mFromRow = -1;
        else mFromIndex = Math.min(count - 1, (int) ((x - keysLeft()) / ((getWidth() - keysLeft()) / (float) count)));
    }

    private void tap() {
        int row = mFromRow;
        mFromRow = -1;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (mFromIndex < 0) mListener.onRowTap(row);
        else mListener.onTap(row, mFromIndex);
    }

    private List<View> held() {
        List<View> views = new ArrayList<>();
        if (mFromIndex < 0) {
            views.add(mHandles.get(mFromRow));
            views.addAll(mRows.get(mFromRow));
        } else {
            views.add(mRows.get(mFromRow).get(mFromIndex));
        }
        return views;
    }

    private void startDrag() {
        mDragging = true;
        mToRow = mFromRow;
        mToIndex = mFromIndex;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        for (View view : held()) {
            view.animate().cancel();
            view.setElevation(dp(8));
            // Its shape, in case keys have none of their own
            if (view instanceof ExtraKeyCapView) ((ExtraKeyCapView) view).setPressedVisual(true);
            view.setAlpha(0.9f);
        }
        // Makes room for the new row
        requestLayout();
        invalidate();
    }

    private void drag(float x, float y) {
        for (View view : held()) {
            view.setTranslationX(mFromIndex < 0 ? 0 : x - mDownX);
            view.setTranslationY(y - mDownY);
        }
        int lastRow = mRows.size() - (canDropOnNewRow() ? 0 : 1);
        int row = Math.max(0, Math.min(lastRow, (int) Math.floor(y / rowHeight())));
        int index = mFromIndex;
        if (mFromIndex >= 0) {
            int others = row < mRows.size() ? mRows.get(row).size() - (row == mFromRow ? 1 : 0) : 0;
            float width = (getWidth() - keysLeft()) / (float) (others + 1);
            index = Math.max(0, Math.min(others, (int) Math.floor((x - keysLeft()) / width)));
        }
        if (row != mToRow || index != mToIndex) {
            mToRow = row;
            mToIndex = index;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            arrange(true);
        }
        // Scrolls the page when dragging near its edge
        int around = rowHeight();
        requestRectangleOnScreen(new Rect(0, Math.round(y) - around, getWidth(), Math.round(y) + around), true);
    }

    private void drop() {
        int fromRow = mFromRow, fromIndex = mFromIndex, toRow = mToRow, toIndex = mToIndex;
        endDrag();
        if (fromRow == toRow && fromIndex == toIndex) return;
        if (fromIndex < 0) mListener.onRowMove(fromRow, toRow);
        else mListener.onMove(fromRow, fromIndex, toRow, toIndex);
    }

    private void endDrag() {
        for (View view : held()) {
            view.setElevation(0);
            if (view instanceof ExtraKeyCapView) ((ExtraKeyCapView) view).setPressedVisual(false);
            view.setAlpha(1f);
        }
        mDragging = false;
        mFromRow = -1;
        arrange(true);
        requestLayout();
        invalidate();
    }

    /** Moving a key without dragging, for screen readers. */
    private final class MoveActions extends View.AccessibilityDelegate {
        private final int mRow;
        private final int mIndex;

        MoveActions(int row, int index) {
            mRow = row;
            mIndex = index;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            if (mIndex > 0) add(info, R.id.extra_keys_move_left, R.string.action_extra_keys_move_left);
            if (mIndex < mRows.get(mRow).size() - 1) add(info, R.id.extra_keys_move_right, R.string.action_extra_keys_move_right);
            if (!mEditRows) return;
            if (mRow > 0) add(info, R.id.extra_keys_move_up, R.string.action_extra_keys_move_up);
            if (!mWholeRows || mRow < mRows.size() - 1) add(info, R.id.extra_keys_move_down, R.string.action_extra_keys_move_down);
        }

        private void add(AccessibilityNodeInfo info, int id, int label) {
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id, getContext().getString(label)));
        }

        @Override
        public boolean performAccessibilityAction(View host, int action, Bundle args) {
            if (action == R.id.extra_keys_move_left) mListener.onMove(mRow, mIndex, mRow, mIndex - 1);
            else if (action == R.id.extra_keys_move_right) mListener.onMove(mRow, mIndex, mRow, mIndex + 1);
            else if (action == R.id.extra_keys_move_up) mListener.onMove(mRow, mIndex, mRow - 1, mIndex);
            else if (action == R.id.extra_keys_move_down) mListener.onMove(mRow, mIndex, mRow + 1, mIndex);
            else return super.performAccessibilityAction(host, action, args);
            return true;
        }
    }

}
