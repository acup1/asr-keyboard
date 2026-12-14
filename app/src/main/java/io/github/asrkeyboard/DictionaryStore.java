package io.github.asrkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.UserDictionary.Words;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Read the platform provider only for enabled keyboards. Imports stay private to TinyASR. */
final class DictionaryStore {
    private static final String SYSTEM = "system";
    private static final String IMPORTS = "imported";
    private static final String LEARNING = "learning";
    private static DictionaryStore instance;
    private final Context context;
    private final SharedPreferences prefs;
    private final SharedPreferences counts;
    private final EnumMap<InputLanguage, FrequentWords> frequent = new EnumMap<>(InputLanguage.class);

    static synchronized DictionaryStore get(Context context) {
        if (instance == null) instance = new DictionaryStore(context);
        return instance;
    }

    private DictionaryStore(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE);
        counts = this.context.getSharedPreferences("frequent_words", Context.MODE_PRIVATE);
        for (InputLanguage lang : InputLanguage.values()) frequent.put(lang, new FrequentWords(lang));
        counts.getAll().forEach((key, value) -> {
            if (key.length() <= 3 || !(value instanceof Integer count)) return;
            InputLanguage lang = InputLanguage.from(key.substring(0, 2));
            if (lang != null) frequent.get(lang).restore(key.substring(3), count);
        });
    }

    boolean learning() { return prefs.getBoolean(LEARNING, true); }

    PersonalWords localWords(InputLanguage language) {
        return learning() ? new PersonalWords(language, Collections.emptyList(), frequent.get(language))
                : PersonalWords.EMPTY;
    }

    void setLearning(boolean enabled) { prefs.edit().putBoolean(LEARNING, enabled).apply(); }

    int learnedCount() { return counts.getAll().size(); }

    void clearLearned() {
        frequent.values().forEach(FrequentWords::clear);
        counts.edit().clear().apply();
    }

    void accept(InputLanguage language, String word) {
        if (!learning()) return;
        FrequentWords.Change change = frequent.get(language).accept(word);
        if (change == null) return;
        String prefix = language.code + ":";
        var editor = counts.edit().putInt(prefix + change.word(), change.count());
        if (change.evicted() != null) editor.remove(prefix + change.evicted());
        editor.apply();
    }

    boolean useSystem() { return prefs.getBoolean(SYSTEM, true); }

    void setSystem(boolean enabled) { prefs.edit().putBoolean(SYSTEM, enabled).apply(); }

    private Set<String> imported() {
        return prefs.getStringSet(IMPORTS, Collections.emptySet());
    }

    int importedCount() { return imported().size(); }

    void clearImported() { prefs.edit().remove(IMPORTS).apply(); }

    int importFile(Uri source) throws IOException {
        if (!"content".equals(source.getScheme())) throw new IOException("Expected a document URI");
        Set<String> all = new LinkedHashSet<>(imported());
        int previous = all.size();
        try (InputStream stream = context.getContentResolver().openInputStream(source)) {
            if (stream == null) throw new IOException("Missing input");
            all.addAll(DictionaryImport.read(stream));
        }
        if (all.size() > DictionaryImport.MAX_ENTRIES) throw new IOException("Dictionary full");
        if (!prefs.edit().putStringSet(IMPORTS, all).commit()) throw new IOException("Save failed");
        return all.size() - previous;
    }

    // Some OEMs omit this provider or deny access until the IME is selected.
    private List<PersonalWords.Entry> systemEntries() {
        String[] columns = {Words.WORD, Words.SHORTCUT, Words.LOCALE};
        try (Cursor rows = context.getContentResolver().query(Words.CONTENT_URI, columns,
                null, null, Words.DEFAULT_SORT_ORDER)) {
            if (rows == null) return null;
            List<PersonalWords.Entry> entries = new ArrayList<>();
            while (entries.size() < DictionaryImport.MAX_ENTRIES && rows.moveToNext()) {
                var entry = PersonalWords.Entry.from(rows.getString(1), rows.getString(0), rows.getString(2));
                if (entry != null) entries.add(entry);
            }
            return entries;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    int systemCount() {
        var entries = systemEntries();
        return entries == null ? -1 : entries.size();
    }

    EnumMap<InputLanguage, PersonalWords> load() {
        List<PersonalWords.Entry> entries = useSystem() ? systemEntries() : null;
        if (entries == null) entries = new ArrayList<>();
        for (String line : imported()) {
            var entry = PersonalWords.Entry.parse(line);
            if (entry != null) entries.add(entry);
        }
        var result = new EnumMap<InputLanguage, PersonalWords>(InputLanguage.class);
        for (var lang : InputLanguage.values()) {
            result.put(lang, new PersonalWords(lang, entries, learning() ? frequent.get(lang) : null));
        }
        return result;
    }
}
