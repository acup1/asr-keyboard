package io.github.asrkeyboard;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One snapshot for the editor, keyboard and glide recognizer. Overrides are keyed by letter. */
final class LetterLayout {
    static final String ORDER = "order";
    static final int LIMIT = 10;
    record Hold(String[] labels, String hint, boolean custom) {
        String first() { return labels.length == 0 ? "" : labels[0]; }
        String text() { return String.join("", labels); }
    }

    final InputLanguage language;
    final String order;
    private final String[] rows;
    private final Hold[] holds;
    private final float[] x = new float[1200];
    private final float[] y = new float[x.length];

    LetterLayout(InputLanguage language, boolean digits, boolean signs, Map<String, ?> saved) {
        this.language = language;
        String standard = String.join("", language.rows);
        Object value = saved.get(ORDER);
        order = value instanceof String s && s.length() == standard.length()
                && standard.chars().allMatch(c -> s.indexOf(c) >= 0) ? s : standard;
        rows = new String[language.rows.length];
        holds = new Hold[order.length()];
        Arrays.fill(x, -1);
        int start = 0;
        for (int r = 0; r < rows.length; r++) {
            rows[r] = order.substring(start, start + language.rows[r].length());
            for (int c = 0; c < rows[r].length(); c++) {
                char key = rows[r].charAt(c);
                x[key] = language.center(r, c);
                y[key] = r + .5f;
                Object raw = saved.get(String.valueOf(key));
                String[] labels = raw instanceof String s ? split(s) : null;
                boolean custom = labels != null;
                if (!custom) labels = split(language.defaultHold(key, r, c, digits));
                String hint = "";
                if (labels.length > 0) {
                    if (signs) hint = labels[0];
                    else if (r == 0 && !digits && c < 10) {
                        if (!custom) hint = "1234567890".substring(c, c + 1);
                        else if (Character.isDigit(labels[0].codePointAt(0))) hint = labels[0];
                    }
                }
                holds[start + c] = new Hold(labels, hint, custom);
            }
            start += rows[r].length();
        }
    }

    String row(int index) { return rows[index]; }
    Hold hold(char letter) { return holds[order.indexOf(letter)]; }
    float x(char letter) { return letter < x.length ? x[letter] : -1; }
    float y(char letter) { return letter < y.length ? y[letter] : -1; }

    String swap(char first, char second) {
        char[] result = order.toCharArray();
        result[order.indexOf(first)] = second;
        result[order.indexOf(second)] = first;
        return new String(result);
    }

    // Keep an accented letter or emoji together. Empty disables the popup, null means invalid.
    static String[] split(String text) {
        if (text.length() > 128) return null;
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        chars.setText(text);
        List<String> result = new ArrayList<>();
        int from = chars.first();
        for (int to = chars.next(); to != BreakIterator.DONE; from = to, to = chars.next()) {
            String glyph = text.substring(from, to);
            int cp = glyph.codePointAt(0);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)
                    || Character.getType(cp) == Character.FORMAT || Character.getType(cp) == Character.SURROGATE
                    || result.size() == LIMIT || result.contains(glyph)) return null;
            result.add(glyph);
        }
        return result.toArray(new String[0]);
    }
}
