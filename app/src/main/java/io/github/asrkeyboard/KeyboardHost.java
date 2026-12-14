package io.github.asrkeyboard;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

/** Positions the compact controls inside a transparent IME window. */
final class KeyboardHost extends FrameLayout {
    final KeyboardPanel panel;
    private boolean floating;
    private int x = -1;
    private int y = -1;
    private int bottomInset;
    private float startX, startY;
    private int originX, originY;

    @SuppressLint("ClickableViewAccessibility") // The handle moves the panel by dragging.
    KeyboardHost(Context context) {
        super(context);
        panel = new KeyboardPanel(context);
        addView(panel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        panel.grip.setOnTouchListener(this::drag);
    }

    void setFloating(boolean value) {
        floating = value;
        panel.setFloating(value);
        panel.setBarInset(value ? 0 : bottomInset);
        requestLayout();
    }

    void setBarInset(int inset) {
        if (inset == bottomInset) return;
        bottomInset = inset;
        panel.setBarInset(floating ? 0 : inset);
        if (floating) requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (!floating) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        int margin = Ui.dp(getContext(), 12);
        int panelWidth = Math.min(Ui.dp(getContext(), KeyboardPanel.MINI_WIDTH_DP), Math.max(0, width - 2 * margin));
        panel.measure(MeasureSpec.makeMeasureSpec(panelWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, height - bottomInset - 2 * margin), MeasureSpec.AT_MOST));
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (!floating) {
            super.onLayout(changed, left, top, right, bottom);
            return;
        }
        int margin = Ui.dp(getContext(), 12);
        int maxX = Math.max(margin, getWidth() - panel.getMeasuredWidth() - margin);
        int maxY = Math.max(margin, getHeight() - panel.getMeasuredHeight() - bottomInset - margin);
        int panelX = clamp(x < 0 ? maxX : x, margin, maxX);
        int defaultY = getHeight() - bottomInset - Ui.dp(getContext(), 215);
        int panelY = clamp(y < 0 ? defaultY : y, margin, maxY);
        panel.layout(panelX, panelY, panelX + panel.getMeasuredWidth(), panelY + panel.getMeasuredHeight());
    }

    private boolean drag(View grip, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                originX = panel.getLeft();
                originY = panel.getTop();
                startX = event.getRawX();
                startY = event.getRawY();
            }
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                x = originX + Math.round(event.getRawX() - startX);
                y = originY + Math.round(event.getRawY() - startY);
                requestLayout();
            }
        }
        return true;
    }

    void getTouchableBounds(Rect result) {
        int[] location = new int[2];
        panel.getLocationInWindow(location);
        result.set(location[0], location[1], location[0] + panel.getWidth(),
                location[1] + panel.getHeight());
    }

    private static int clamp(int value, int lower, int upper) {
        return Math.max(lower, Math.min(upper, value));
    }
}
