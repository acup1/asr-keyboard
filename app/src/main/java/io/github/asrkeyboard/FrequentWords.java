package io.github.asrkeyboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Counts for one layout. Single-use words never enter the persistent dictionary. */
final class FrequentWords {
    static final int MAX_LENGTH = 32;
    private static final int THRESHOLD = 3;
    private static final int MAX_PENDING = 512;
    private static final int MAX_WORDS = 2000;
    private final InputLanguage language;
    private final Map<String, Integer> pending = new LinkedHashMap<>();
    private final Map<String, Integer> learned = new LinkedHashMap<>();
    private final Comparator<String> ranking = Comparator
            .<String>comparingInt(learned::get).reversed().thenComparingInt(String::length);

    record Change(String word, int count, String evicted) {}

    FrequentWords(InputLanguage language) { this.language = language; }

    private boolean valid(String word) {
        if (word.length() < 3 || word.length() > MAX_LENGTH) return false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c == '-' && i > 0 && i < word.length() - 1 && word.charAt(i - 1) != '-') continue;
            boolean present = false;
            for (String row : language.rows) if (row.indexOf(c) >= 0) present = true;
            if (language == InputLanguage.RU && (c == 'ё' || c == 'ъ')) present = true;
            if (language == InputLanguage.UK && (c == 'ї' || c == 'ґ')) present = true;
            if (language == InputLanguage.EN && c == '\'' && i > 0 && i < word.length() - 1) present = true;
            if (!present) return false;
        }
        return true;
    }

    synchronized void restore(String word, int count) {
        if (count >= THRESHOLD && learned.size() < MAX_WORDS && valid(word)) learned.put(word, count);
    }

    synchronized Change accept(String typed) {
        String word = typed.toLowerCase(language.locale);
        if (!valid(word)) return null;
        Integer prior = pending.remove(word);
        int count = 1 + (prior != null ? prior : learned.getOrDefault(word, 0));
        if (count < THRESHOLD) {
            if (pending.size() >= MAX_PENDING) pending.remove(pending.keySet().iterator().next());
            pending.put(word, count);
            return null;
        }
        String evicted = null;
        if (count == THRESHOLD && learned.size() >= MAX_WORDS) {
            for (String key : learned.keySet()) {
                if (evicted == null || learned.get(key) < learned.get(evicted)) evicted = key;
            }
            learned.remove(evicted);
        }
        learned.put(word, count);
        return new Change(word, count, evicted);
    }

    synchronized void clear() {
        learned.clear();
        pending.clear();
    }

    synchronized boolean contains(String lower) { return learned.containsKey(lower); }

    synchronized List<String> suggestions(String lower, String typed) {
        List<String> best = new ArrayList<>(4);
        if (lower.isEmpty()) return best;
        for (String word : learned.keySet()) {
            if (word.length() == lower.length() || !word.startsWith(lower)) continue;
            int position = 0;
            while (position < best.size() && ranking.compare(best.get(position), word) <= 0) position++;
            if (position < 3) {
                best.add(position, word);
                if (best.size() > 3) best.remove(3);
            }
        }
        best.replaceAll(word -> WordList.cased(word, typed, language));
        return best;
    }
}
