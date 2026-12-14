package io.github.asrkeyboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Saved dictionary snapshot plus an optional live index of accepted words. */
final class PersonalWords {
    record Entry(String shortcut, String text, String language) {
        static Entry from(String shortcut, String text, String tag) {
            if (text == null) return null;
            text = text.trim();
            shortcut = shortcut == null ? "" : shortcut.trim();
            if (text.isEmpty() || text.length() > 256 || shortcut.length() > 48
                    || text.chars().anyMatch(Character::isISOControl)
                    || shortcut.chars().anyMatch(Character::isISOControl)) return null;
            String code = tag == null ? "" : tag.trim().toLowerCase(Locale.ROOT).replace('_', '-');
            int dash = code.indexOf('-');
            if (dash >= 0) code = code.substring(0, dash);
            if (code.equals("und") || code.equals("all") || code.equals("null") || code.equals("*")) code = "";
            if (!code.isEmpty() && InputLanguage.from(code) == null) return null;
            return new Entry(shortcut, text, code);
        }

        static Entry parse(String line) {
            String[] fields = line.split("\t", 4);
            return fields.length < 2 ? null : from(fields[0], fields[1], fields.length > 2 ? fields[2] : "");
        }

        String encode() { return shortcut + "\t" + text + "\t" + language; }
    }

    static final PersonalWords EMPTY = new PersonalWords();
    private final NavigableMap<String, String> words = new TreeMap<>();
    private final Map<String, List<String>> shortcuts = new HashMap<>();

    private final FrequentWords frequent;

    PersonalWords() { frequent = null; }

    PersonalWords(InputLanguage language, Iterable<Entry> entries) {
        this(language, entries, null);
    }

    PersonalWords(InputLanguage language, Iterable<Entry> entries, FrequentWords frequent) {
        this.frequent = frequent;
        for (Entry entry : entries) {
            if (!entry.language().isEmpty() && !entry.language().equals(language.code)) continue;
            words.putIfAbsent(entry.text().toLowerCase(language.locale), entry.text());
            if (entry.shortcut().isEmpty()) continue;
            String key = entry.shortcut().toLowerCase(language.locale);
            List<String> choices = shortcuts.computeIfAbsent(key, k -> new ArrayList<>(3));
            if (choices.size() < 3 && !choices.contains(entry.text())) choices.add(entry.text());
        }
    }

    boolean contains(String lower) {
        return words.containsKey(lower) || shortcuts.containsKey(lower)
                || frequent != null && frequent.contains(lower);
    }

    // Keep saved capitalization. A shortcut can represent a private phrase, so only
    // offer its expansion on an exact match and never commit it automatically.
    List<String> suggestions(String lower, String typed) {
        List<String> result = new ArrayList<>(3);
        List<String> exact = shortcuts.get(lower);
        if (exact != null) result.addAll(exact);
        if (frequent != null) {
            for (String candidate : frequent.suggestions(lower, typed)) {
                if (result.size() == 3) break;
                if (!result.contains(candidate)) result.add(candidate);
            }
        }
        for (var entry : words.tailMap(lower, true).entrySet()) {
            if (result.size() == 3 || !entry.getKey().startsWith(lower)) break;
            String value = entry.getValue();
            if (!value.equals(typed) && !result.contains(value)) result.add(value);
        }
        return result;
    }
}
