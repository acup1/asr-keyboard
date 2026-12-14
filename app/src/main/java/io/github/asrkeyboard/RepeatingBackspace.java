package io.github.asrkeyboard;

import android.annotation.SuppressLint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ImageButton;

import java.util.function.IntSupplier;

/** A tap deletes once; a hold repeats until the pointer or editor is released. */
final class RepeatingBackspace implements View.OnTouchListener {
    private final ImageButton key;
    private final Runnable delete;
    private final IntSupplier delay;
    private int pointer = -1;
    private long started;

    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            if (pointer == -1 || !key.isShown()) {
                stop();
                return;
            }
            delete.run();
            if (pointer != -1) key.postDelayed(this,
                    SystemClock.uptimeMillis() - started < 1500 ? 70 : 36);
        }
    };

    @SuppressLint("ClickableViewAccessibility") // Tap and accessibility click both use performClick.
    RepeatingBackspace(ImageButton key, IntSupplier delay, Runnable delete) {
        this.key = key;
        this.delay = delay;
        this.delete = delete;
        key.setOnClickListener(v -> delete.run());
        key.setOnTouchListener(this);
    }

    void stop() {
        pointer = -1;
        key.removeCallbacks(repeat);
        key.setPressed(false);
    }

    @Override public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0);
                started = SystemClock.uptimeMillis();
                key.setPressed(true);
                key.performClick();
                if (pointer != -1) key.postDelayed(repeat, delay.getAsInt());
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = event.findPointerIndex(pointer);
                int slop = ViewConfiguration.get(key.getContext()).getScaledTouchSlop();
                if (index < 0 || event.getX(index) < -slop || event.getY(index) < -slop
                        || event.getX(index) >= key.getWidth() + slop
                        || event.getY(index) >= key.getHeight() + slop) stop();
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.getActionIndex()) == pointer) stop();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop();
        }
        return true;
    }
}
