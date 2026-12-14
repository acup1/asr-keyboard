package io.github.asrkeyboard;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Arrays;

/** Own the pointer timeout while keeping performClick/performLongClick available to accessibility. */
@SuppressLint("ClickableViewAccessibility")
final class KeyGestures {
    private final TypingBoard board;
    private final float step;
    private final int slop;
    private final ArrayList<Press> pending = new ArrayList<>();
    private final float[] points = new float[1024];
    private int size;
    private View tracking;
    private View tap;
    private KeyPopup popup;
    private boolean dragging;
    private float cursorX;

    KeyGestures(TypingBoard board) {
        this.board = board;
        step = Ui.dp(board.getContext(), 12);
        slop = ViewConfiguration.get(board.getContext()).getScaledTouchSlop();
    }

    void key(View key) { key.setOnTouchListener(new Press(key, false, false)); }
    void letter(View key) { key.setOnTouchListener(new Press(key, true, false)); }
    void space(View key) { key.setOnTouchListener(new Press(key, true, true)); }

    private final class Press implements View.OnTouchListener, Runnable {
        final View key;
        final boolean track, space;

        Press(View key, boolean track, boolean space) {
            this.key = key;
            this.track = track;
            this.space = space;
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            if (handlePopup(key, event)) return true;
            boolean moved = track && handle(key, event, space);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    if (track && !space) key.requestUnbufferedDispatch(event);
                    key.drawableHotspotChanged(event.getX(), event.getY());
                    key.setPressed(true);
                    pending.add(this);
                    if (key.isLongClickable()) key.postDelayed(this, board.holdDelay());
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (moved || event.getX() < -slop || event.getX() >= key.getWidth() + slop
                            || event.getY() < -slop || event.getY() >= key.getHeight() + slop) stop();
                }
                case MotionEvent.ACTION_UP -> {
                    if (!moved && key.isPressed()) tap = key;
                    stop();
                }
                case MotionEvent.ACTION_CANCEL -> stop();
            }
            return true;
        }

        @Override public void run() {
            if (key.isPressed() && key.isShown()) {
                if (tracking == key) resetTracking();
                key.performLongClick();
            }
            stop();
        }

        void stop() {
            key.removeCallbacks(this);
            key.setPressed(false);
            pending.remove(this);
        }
    }

    void showPopup(View key, PopupLayout.Keys choices, KeyboardTheme.Palette colors) {
        cancel();
        popup = new KeyPopup(board, key, choices, colors);
    }

    private boolean handlePopup(View key, MotionEvent event) {
        if (popup == null) return false;
        if (popup.anchor != key) return true;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            cancel();
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            popup.move(event.getX(), event.getY());
            if (action == MotionEvent.ACTION_UP) {
                String value = popup.value();
                cancel();
                if (value != null) board.write(value);
            }
        }
        return true;
    }

    void dispatchTap() {
        View key = tap;
        tap = null;
        if (key != null) key.performClick();
    }

    void cancel() {
        while (!pending.isEmpty()) pending.get(pending.size() - 1).stop();
        if (popup != null) {
            popup.dismiss();
            popup = null;
        }
        resetTracking();
    }

    private void resetTracking() {
        tracking = null;
        size = 0;
        dragging = false;
        board.drawTrace(points, 0);
    }

    private boolean handle(View key, MotionEvent event, boolean space) {
        int action = event.getActionMasked();
        float x = key.getLeft() + event.getX();
        float y = ((View) key.getParent()).getTop() + event.getY();
        if (action == MotionEvent.ACTION_DOWN) {
            if (tracking != null) return false;
            tracking = key;
            cursorX = x;
            add(x, y);
            return false;
        }
        if (tracking != key) return false;
        if (action == MotionEvent.ACTION_CANCEL) {
            resetTracking();
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            // Android can deliver several turns of a fast swipe in a single frame.
            if (!space) {
                for (int h = 0; h < event.getHistorySize(); h++) {
                    float hx = key.getLeft() + event.getHistoricalX(h);
                    float hy = ((View) key.getParent()).getTop() + event.getHistoricalY(h);
                    if (Math.hypot(hx - points[size - 2], hy - points[size - 1]) >= step * .35f) add(hx, hy);
                }
            }
            if (!dragging && (space ? Math.abs(x - cursorX) >= step
                    : Math.hypot(x - points[0], y - points[1]) > key.getWidth() * .85f)) {
                dragging = true;
            }
            if (space) {
                while (Math.abs(x - cursorX) >= step) {
                    int direction = x > cursorX ? 1 : -1;
                    board.dragSpace(direction);
                    cursorX += step * direction;
                }
            } else {
                if (action == MotionEvent.ACTION_UP || Math.hypot(x - points[size - 2],
                        y - points[size - 1]) >= step * .35f) add(x, y);
                if (dragging) board.drawTrace(points, size);
            }
            boolean consumed = dragging;
            if (action == MotionEvent.ACTION_UP) {
                if (consumed && !space && !board.finishTrace(Arrays.copyOf(points, size))) key.performClick();
                resetTracking();
            }
            return consumed;
        }
        return false;
    }

    private void add(float x, float y) {
        if (size == points.length) size -= 2;
        points[size++] = x;
        points[size++] = y;
    }
}
