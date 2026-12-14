package io.github.asrkeyboard;

import android.os.Build;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

/** Owns the text produced by one recognition session in its editor. */
final class EditorComposition {
    private static final int CONTEXT = 24;
    private record Surroundings(String before, String selected, String after, int cursor) {}

    private final Surroundings origin;
    private InputConnection field;
    private String shown = "";
    private boolean composingReported;

    EditorComposition(InputConnection field) {
        this.field = field;
        origin = read(field, CONTEXT);
    }

    InputConnection field() { return field; }

    void detach() {
        field = null;
        composingReported = false;
    }

    boolean reconnect(InputConnection next) {
        Surroundings current = read(next, CONTEXT + shown.length());
        boolean sameSelection = current.selected().equals(origin.selected());
        if (!shown.isEmpty() && current.selected().isEmpty()
                && current.before().endsWith(origin.before() + shown)
                && current.after().startsWith(origin.after()) && current.cursor() >= shown.length()) {
            if (!next.setComposingRegion(current.cursor() - shown.length(), current.cursor())) return false;
        } else if (sameSelection && current.before().endsWith(origin.before())
                && current.after().startsWith(origin.after())
                && (origin.cursor() < 0 || current.cursor() < 0 || current.cursor() == origin.cursor())) {
            // Some editors restore their original text rather than the composing span on recreation.
            shown = "";
        } else {
            return false;
        }
        field = next;
        composingReported = false;
        return true;
    }

    void update(String text) {
        if (field == null || text.isEmpty()) return;
        String next = format(text);
        if (!shown.equals(next) && field.setComposingText(next, 1)) shown = next;
    }

    boolean finish(String text) {
        if (field == null) return false;
        if (text.isEmpty()) {
            cancel(false);
            return true;
        }
        String finalText = format(text);
        return shown.equals(finalText) ? field.finishComposingText() : field.commitText(finalText, 1);
    }

    void cancel(boolean keepText) {
        if (field == null || shown.isEmpty()) return;
        if (!keepText) field.setComposingText(origin.selected(), 1);
        field.finishComposingText();
    }

    boolean selectionMoved(int oldStart, int oldEnd, int start, int end, int composingEnd) {
        if (composingEnd >= 0) composingReported = true;
        if (oldStart == start && oldEnd == end) return false;
        if (composingEnd >= 0) return start != composingEnd || end != composingEnd;
        return composingReported || shown.isEmpty();
    }

    private String format(String text) {
        if (origin.before().isEmpty()) return text;
        int previous = origin.before().codePointBefore(origin.before().length());
        int next = text.codePointAt(0);
        boolean space = (Character.isLetterOrDigit(previous) || ".,!?;:»)]".indexOf(previous) >= 0)
                && Character.isLetterOrDigit(next) && usesSpaces(previous) && usesSpaces(next);
        return space ? " " + text : text;
    }

    private static boolean usesSpaces(int character) {
        return switch (Character.UnicodeScript.of(character)) {
            case HAN, HIRAGANA, KATAKANA, THAI, LAO, KHMER, MYANMAR -> false;
            default -> true;
        };
    }

    private static Surroundings read(InputConnection field, int length) {
        if (Build.VERSION.SDK_INT >= 31) {
            var surrounding = field.getSurroundingText(length, CONTEXT, 0);
            if (surrounding != null) {
                String text = surrounding.getText().toString();
                int start = surrounding.getSelectionStart();
                int end = surrounding.getSelectionEnd();
                if (start >= 0 && end >= start && end <= text.length()) {
                    int cursor = surrounding.getOffset() < 0 ? -1 : surrounding.getOffset() + end;
                    return new Surroundings(text.substring(0, start), text.substring(start, end),
                            text.substring(end), cursor);
                }
            }
        }

        String before = string(field.getTextBeforeCursor(length, 0));
        String selected = string(field.getSelectedText(0));
        String after = string(field.getTextAfterCursor(CONTEXT, 0));
        var request = new ExtractedTextRequest();
        request.hintMaxChars = length + CONTEXT;
        var extracted = field.getExtractedText(request, 0);
        int cursor = extracted == null || extracted.selectionEnd < 0 ? -1
                : extracted.startOffset + extracted.selectionEnd;
        return new Surroundings(before, selected, after, cursor);
    }

    private static String string(CharSequence value) {
        return value == null ? "" : value.toString();
    }
}
