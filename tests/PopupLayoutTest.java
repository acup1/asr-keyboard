package io.github.asrkeyboard;

public final class PopupLayoutTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void checkGrid(int width, int anchor, int top, float density) {
        var keys = PopupLayout.Keys.punctuation();
        var grid = PopupLayout.fit(keys, width, anchor, top, density);
        check(grid.columns() == 8 && grid.rows() == 2, "Two rows");
        check(grid.left() >= 0 && grid.left() + grid.width() <= width, "Fits width");
        check(grid.top() >= 0 && grid.top() + grid.height() < top, "Above key");
        check(Math.abs(grid.centerX(grid.initial()) - anchor) <= 1, "Comma aligned with period");
        String[] labels = grid.arrange(keys);
        check(String.join("", labels).equals("&%+\"-:'@;/()#!,?"), "Symbol order");
        check(labels[grid.initial()].equals(","), "Stationary release");
        int bottom = top + Math.round(44 * density);
        int slop = Math.round(12 * density);
        for (int i = 0; i < labels.length; i++) {
            check(grid.hit(grid.centerX(i), grid.centerY(i), bottom, slop, grid.initial()) == i,
                    "Slide to " + labels[i]);
        }
        check(grid.hit(grid.centerX(15), bottom - 1, bottom, slop, 14) == 15, "Slide right to ?");
        check(grid.hit(anchor, grid.centerY(14) - .52f * grid.cell(), bottom, slop, 14) == 14,
                "Finger jitter near row boundary");
        check(grid.hit(anchor, grid.top() - slop - 1, bottom, slop, 14) == -1, "Cancel above popup");
        check(grid.hit(grid.left() - slop - 1, top, bottom, slop, 14) == -1, "Cancel to the left");
    }

    public static void main(String[] args) {
        checkGrid(320, 254, 145, 1);
        checkGrid(432, 343, 230, 1);
        checkGrid(1080, 859, 565, 2.75f);
        checkGrid(2340, 1872, 470, 2.75f);
        var phone = PopupLayout.fit(PopupLayout.Keys.punctuation(), 1080, 859, 445, 2.75f);
        check(phone.left() == 220 && phone.top() == 183
                && phone.width() == 808 && phone.height() == 244, "Reference bounds");
        var letters = PopupLayout.Keys.strip(new String[]{"ё", "5", "е\u0301", "ѣ"});
        for (int x : new int[]{18, 175, 415}) {
            var strip = PopupLayout.fit(letters, 432, x, 54, 1);
            check(strip.arrange(letters)[strip.initial()].equals("ё"), "Default follows key");
            check(strip.left() >= 0 && strip.left() + strip.width() <= 432, "Strip stays on screen");
        }
        System.out.println("Punctuation grid, hit testing and long-press strip checks passed");
    }
}
