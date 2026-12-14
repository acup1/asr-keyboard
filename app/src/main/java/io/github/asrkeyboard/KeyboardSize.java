package io.github.asrkeyboard;

/** Phone layout dimensions in dp. Named presets keep the user's explicit height choice. */
enum KeyboardSize {
    AUTO(0, 0),
    SHORTEST(38, 30),
    SHORT(41, 32),
    COMPACT(44, 33),
    REGULAR(48, 35),
    TALL(53, 37);

    private final int portrait;
    private final int landscape;

    KeyboardSize(int portrait, int landscape) {
        this.portrait = portrait;
        this.landscape = landscape;
    }

    // Measure the three letter rows together to avoid rounding each row at fractional densities.
    // The space row absorbs the leftover pixels, including the last pixel of an integral pitch.
    record Grid(int height, float pitch, int digits, int gap, int bottomGap, int font) {
        int letterPixels(float density) {
            return (int) Math.ceil(pitch * 3 * density) - 1;
        }
    }

    Grid grid(int width, int height, boolean digits) {
        boolean shortScreen = height < 500;
        if (this != AUTO) {
            int row = shortScreen ? landscape : portrait;
            int gap = shortScreen ? 4 : 6;
            int font = shortScreen ? 18 : Math.min(21, portrait / 4 + 9);
            return new Grid(row * 4, row, digits ? Math.max(28, row * 3 / 4) : 0, gap, gap, font);
        }
        if (shortScreen) return new Grid(170, 43.25f, digits ? 36 : 0, 4, 4, 23);
        if (width >= 400) return digits
                ? new Grid(239, 56.5f, 52, 9, 20, 27)
                : new Grid(236, 59, 0, 12, 12, 27);
        if (width < 350) return new Grid(189, 48.25f, digits ? 42 : 0, 10, 6, 20);
        int bottomGap = height >= 830 ? 10 : 6;
        return digits ? new Grid(199, 48.5f, 45, 8, 10, 23)
                : new Grid(193 + bottomGap, 50.5f, 0, 10, bottomGap, 23);
    }

    // Distribute even fractional-density remainders without changing the window height.
    static int share(int pixels, int row, int rows) {
        return pixels * (row + 1) / rows - pixels * row / rows;
    }

    // Half-key units. Round the four-key space to nearest instead of transferring its
    // fractional pixel to the period. Enter receives the remainder so no gaps can form.
    private static final int[] BOTTOM = {3, 2, 2, 8, 2, 3};

    static void bottomWidths(int width, int[] result) {
        int units = 20;
        for (int i = 0; i < BOTTOM.length; i++) {
            int weight = BOTTOM[i];
            result[i] = (width * weight + (weight == 8 ? units / 2 : 0)) / units;
            width -= result[i];
            units -= weight;
        }
    }
}
