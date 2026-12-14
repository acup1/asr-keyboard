package io.github.asrkeyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Immutable frequency-ranked dictionary. No user text is learned or saved. */
final class WordList {
    private static final int SAMPLES = 24;
    private static final int MAX_LENGTH = 24;
    private final InputLanguage language;
    private final String[] words;
    private final Map<String, String> joined = new HashMap<>();

    WordList(InputLanguage language, InputStream file) throws IOException {
        this.language = language;
        try (var reader = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8))) {
            words = reader.lines().toArray(String[]::new);
        }
        // Only reviewed Russian compounds are present in the generated list.
        if (language == InputLanguage.RU) {
            for (String word : words) {
                if (word.indexOf('-') >= 0 || word.indexOf(' ') >= 0) {
                    joined.put(word.replace("-", "").replace(" ", ""), word);
                }
            }
        }
    }

    record Matches(List<String> choices, String correction) {}

    Matches suggest(String input) {
        return suggest(input, PersonalWords.EMPTY);
    }

    Matches suggest(String input, PersonalWords personal) {
        String prefix = input.toLowerCase(language.locale);
        if (prefix.isEmpty()) return new Matches(java.util.Collections.emptyList(), null);
        List<String> choices = personal.suggestions(prefix, input);
        if (prefix.length() > MAX_LENGTH) return new Matches(choices, null);
        boolean exact = personal.contains(prefix);
        String fix = exact ? null : joined.get(prefix);
        // A missing separator is more specific than an arbitrary one-letter edit.
        // Never try to repair just the second half of a manually hyphenated word.
        boolean canEdit = prefix.length() >= 4 && prefix.indexOf('-') < 0
                && prefix.chars().noneMatch(Character::isDigit);
        for (String word : words) {
            if (word.equals(prefix)) {
                exact = true;
            } else if (word.startsWith(prefix)) {
                if (choices.size() < 3) {
                    String option = cased(word, input, language);
                    if (!choices.contains(option)) choices.add(option);
                }
            } else if (!exact && fix == null && canEdit
                    && Math.abs(prefix.length() - word.length()) <= 1 && oneEdit(prefix, word)) {
                fix = word;
            }
            if (choices.size() == 3 && (exact || !canEdit)) break;
        }
        if (exact) fix = null;
        if (fix != null) {
            fix = cased(fix, input, language);
            choices.remove(fix);
            choices.add(0, fix);
        }
        if (choices.size() > 3) choices.remove(3);
        return new Matches(choices, fix);
    }

    static String cased(String word, String input, InputLanguage language) {
        if (!Character.isUpperCase(input.charAt(0))) return word;
        if (input.length() > 1 && input.equals(input.toUpperCase(language.locale))) {
            return word.toUpperCase(language.locale);
        }
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    private static boolean oneEdit(String a, String b) {
        if (a.length() > b.length()) return oneEdit(b, a);
        int i = 0;
        while (i < a.length() && a.charAt(i) == b.charAt(i)) i++;
        if (a.length() < b.length()) return a.regionMatches(i, b, i + 1, a.length() - i);
        if (i == a.length()) return false;
        return a.regionMatches(i + 1, b, i + 1, a.length() - i - 1)
                || (i + 1 < a.length() && a.charAt(i) == b.charAt(i + 1)
                && a.charAt(i + 1) == b.charAt(i)
                && a.regionMatches(i + 2, b, i + 2, a.length() - i - 2));
    }

    private record Candidate(String word, float score) {}

    /** Compare equal arc-length samples of the stroke and paths through word key centers. */
    List<String> glide(float[] stroke, LetterLayout layout) {
        List<Candidate> best = new ArrayList<>(4);
        float[] actual = new float[SAMPLES * 2];
        float[] ideal = new float[actual.length];
        float[] path = new float[MAX_LENGTH * 2];
        float length = resample(stroke, stroke.length, actual);
        for (int rank = 0; rank < words.length; rank++) {
            String word = words[rank];
            if (word.length() > MAX_LENGTH) continue;
            char start = language.base(word.charAt(0));
            char end = language.base(word.charAt(word.length() - 1));
            float first = distance2(layout, stroke, 0, start);
            float last = distance2(layout, stroke, stroke.length - 2, end);
            if (first > 1.4f || last > 1.4f) continue;
            int n = 0;
            for (int i = 0; i < word.length(); i++) {
                char key = language.base(word.charAt(i));
                float x = layout.x(key), y = layout.y(key);
                if (x < 0 || (n > 0 && x == path[n - 2] && y == path[n - 1])) continue;
                path[n++] = x;
                path[n++] = y;
            }
            if (n < 4) continue;
            float diff = resample(path, n, ideal) - length;
            float error = 0;
            for (int i = 0; i < actual.length; i++) {
                float d = actual[i] - ideal[i];
                error += d * d;
            }
            float score = error / SAMPLES + .55f * (first + last) + .008f * diff * diff
                    + .028f * (float) Math.log(rank + 1);
            if (best.size() < 3 || score < best.get(2).score()) {
                best.add(new Candidate(word, score));
                best.sort(Comparator.comparingDouble(Candidate::score));
                if (best.size() > 3) best.remove(3);
            }
        }
        List<String> choices = new ArrayList<>(3);
        for (Candidate result : best) choices.add(result.word());
        return choices;
    }

    private static float distance2(LetterLayout layout, float[] points, int index, char key) {
        float dx = points[index] - layout.x(key), dy = points[index + 1] - layout.y(key);
        return dx * dx + dy * dy;
    }

    private static float resample(float[] path, int size, float[] out) {
        float length = 0;
        for (int i = 2; i < size; i += 2) length += segment(path, i);
        int i = 2;
        float start = 0;
        float span = segment(path, i);
        for (int j = 0; j < SAMPLES; j++) {
            float target = length * j / (SAMPLES - 1);
            while (target > start + span && i + 2 < size) {
                i += 2;
                start += span;
                span = segment(path, i);
            }
            float t = span > 0 ? (target - start) / span : 0;
            out[2 * j] = path[i - 2] + t * (path[i] - path[i - 2]);
            out[2 * j + 1] = path[i - 1] + t * (path[i + 1] - path[i - 1]);
        }
        return length;
    }

    private static float segment(float[] path, int i) {
        float dx = path[i] - path[i - 2], dy = path[i + 1] - path[i - 1];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
