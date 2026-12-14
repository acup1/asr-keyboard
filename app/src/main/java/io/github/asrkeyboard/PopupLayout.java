package io.github.asrkeyboard;

/** Pixel geometry shared by popup drawing and slide-to-select. Coordinates are panel-relative. */
record PopupLayout(int left, int top, int cell, int padding, int columns, int rows, int initial) {
    // A strip can move the first choice above its key. A grid keeps a fixed reading order.
    record Keys(String[] labels, int columns, int focus) {
        static Keys strip(String[] labels) {
            return new Keys(labels, labels.length, -1);
        }

        static Keys punctuation() {
            return new Keys(new String[]{
                    "&", "%", "+", "\"", "-", ":", "'", "@",
                    ";", "/", "(", ")", "#", "!", ",", "?"
            }, 8, 14);
        }
    }

    static PopupLayout fit(Keys keys, int width, int anchorX, int anchorTop, float density) {
        int cols = keys.columns();
        int rows = keys.labels().length / cols;
        int edge = Math.round(4 * density);
        float margin = rows == 1 ? .16f : .30f;
        float preferred = rows == 1 ? (keys.labels()[0].length() > 1 ? 56 : 42) * density
                : Math.min(40 * density, width / 11.5f);
        int gap = Math.max(1, Math.round(preferred * .19f));
        int cell = Math.max(1, Math.min(Math.round(preferred),
                (int) Math.min((width - 2 * edge) / (cols + 2 * margin),
                        (anchorTop - gap) / (rows + 2 * margin))));
        int pad = Math.round(cell * margin);
        int col = keys.focus() % cols;
        if (keys.focus() < 0) {
            int roomLeft = Math.max(0, (anchorX - edge - pad - cell / 2) / cell);
            int roomRight = Math.max(0, (width - anchorX - edge - pad - cell / 2) / cell);
            col = Math.min(roomLeft, Math.max((cols - 1) / 2, cols - 1 - roomRight));
        }
        int left = anchorX - pad - col * cell - cell / 2;
        int top = Math.max(0, anchorTop - gap - rows * cell - 2 * pad);
        left = Math.max(edge, Math.min(width - edge - cols * cell - 2 * pad, left));
        return new PopupLayout(left, top, cell, pad, cols, rows, keys.focus() < 0 ? col : keys.focus());
    }

    int width() { return columns * cell + 2 * padding; }
    int height() { return rows * cell + 2 * padding; }
    float centerX(int index) { return left + padding + (index % columns + .5f) * cell; }
    float centerY(int index) { return top + padding + (index / columns + .5f) * cell; }

    String[] arrange(Keys keys) {
        if (keys.focus() >= 0 || initial == 0) return keys.labels();
        String[] result = keys.labels().clone();
        System.arraycopy(keys.labels(), 1, result, 0, initial);
        result[initial] = keys.labels()[0];
        return result;
    }

    int hit(float x, float y, int keyBottom, int slop, int previous) {
        if (x < left - slop || x > left + width() + slop || y < top - slop || y > keyBottom + slop) {
            return -1;
        }
        // Keep the last selection through small finger movements at a cell boundary.
        float tolerance = .57f * cell;
        if (previous >= 0 && Math.abs(centerX(previous) - x) <= tolerance
                && Math.abs(centerY(previous) - y) <= tolerance) return previous;
        int col = Math.max(0, Math.min(columns - 1, (int) ((x - left - padding) / cell)));
        int row = Math.max(0, Math.min(rows - 1, (int) ((y - top - padding) / cell)));
        return row * columns + col;
    }
}
