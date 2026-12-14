package io.github.asrkeyboard;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroupOverlay;

/** Draw on the keyboard overlay while the original key retains its pointer. */
final class KeyPopup {
    final View anchor;
    private final View layer;
    private final ViewGroupOverlay overlay;
    private final Rect key = new Rect();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PopupLayout grid;
    private final String[] labels;
    private final int slop;
    private final int shade, surface, ink, accent, onAccent;
    private int selected;

    KeyPopup(TypingBoard board, View anchor, PopupLayout.Keys choices, KeyboardTheme.Palette colors) {
        this.anchor = anchor;
        ViewGroup panel = (ViewGroup) board.getParent();
        overlay = panel.getOverlay();
        anchor.getDrawingRect(key);
        panel.offsetDescendantRectToMyCoords(anchor, key);
        slop = Ui.dp(anchor.getContext(), 12);
        grid = PopupLayout.fit(choices, panel.getWidth(), key.centerX(), key.top,
                anchor.getResources().getDisplayMetrics().density);
        selected = grid.initial();
        labels = grid.arrange(choices);
        shade = (colors.background() & 0x00ffffff) | 0x90000000;
        surface = Color.luminance(colors.key()) < .06f
                ? KeyboardTheme.blend(colors.key(), Color.WHITE, 4) : colors.key();
        ink = KeyboardTheme.contrast(surface);
        int highlight = colors.accent();
        if (Math.abs(Color.luminance(surface) - Color.luminance(highlight)) < .1f) {
            highlight = KeyboardTheme.blend(highlight, ink, 36);
        }
        accent = highlight;
        onAccent = Color.luminance(accent) < .31f ? Color.WHITE : Color.BLACK;
        paint.setTextAlign(Paint.Align.CENTER);
        layer = new View(anchor.getContext()) {
            @Override protected void onDraw(Canvas canvas) { drawPopup(canvas); }
        };
        layer.layout(0, 0, panel.getWidth(), panel.getHeight());
        overlay.add(layer);
    }

    private void drawPopup(Canvas canvas) {
        canvas.drawColor(shade);
        float radius = Math.min(grid.height() * .5f, grid.cell() * .8f);
        paint.setColor(surface);
        canvas.drawRoundRect(grid.left(), grid.top(), grid.left() + grid.width(),
                grid.top() + grid.height(), radius, radius, paint);
        if (selected >= 0) {
            paint.setColor(accent);
            canvas.drawCircle(grid.centerX(selected), grid.centerY(selected), grid.cell() * .5f, paint);
        }
        for (int i = 0; i < labels.length; i++) {
            boolean active = i == selected;
            paint.setColor(active ? onAccent : ink);
            float scale = labels[i].length() > 1 && labels[i].startsWith(".") ? .28f : active ? .74f : .56f;
            paint.setTextSize(grid.cell() * scale);
            float baseline = grid.centerY(i) - (paint.ascent() + paint.descent()) * .5f;
            canvas.drawText(labels[i], grid.centerX(i), baseline, paint);
        }
    }

    void move(float localX, float localY) {
        float x = key.left + localX;
        float y = key.top + localY;
        int next = key.contains((int) x, (int) y) ? grid.initial()
                : grid.hit(x, y, key.bottom, slop, selected);
        if (next != selected) {
            selected = next;
            if (next >= 0) anchor.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            layer.invalidate();
        }
    }

    String value() { return selected < 0 ? null : labels[selected]; }

    void dismiss() {
        anchor.setPressed(false);
        overlay.remove(layer);
    }
}
