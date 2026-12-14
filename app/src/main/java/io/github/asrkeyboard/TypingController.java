package io.github.asrkeyboard;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.PopupMenu;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static io.github.asrkeyboard.TypingOptions.Option;

/** One instance per IME service. Suggestions and replacement state are scoped to an editor. */
final class TypingController implements TypingBoard.Actions {
    private final VoiceKeyboard ime;
    private final TypingOptions options;
    private final DictionaryStore dictionaryStore;
    private EnumMap<InputLanguage, PersonalWords> personal = new EnumMap<>(InputLanguage.class);
    private int session;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final EnumMap<InputLanguage, WordList> lists = new EnumMap<>(InputLanguage.class);
    private final Runnable update = this::suggest;
    private KeyboardPanel panel;
    private FieldMode field = FieldMode.from(null);
    private InputLanguage language;
    private String temporaryVoice;
    private int revision;
    private long spaceTime;
    private boolean autoSpace;
    private boolean started;
    private String undoText;
    private String undoOriginal;
    private boolean correctionRejected;
    private boolean personalized;
    // Only track characters actually entered here. Never mine existing text, paste or dictation.
    private String typedHere = "";
    private boolean undoTyped;

    TypingController(VoiceKeyboard ime) {
        this.ime = ime;
        options = new TypingOptions(ime);
        dictionaryStore = DictionaryStore.get(ime);
        for (InputLanguage lang : InputLanguage.values()) {
            worker.execute(() -> {
                try {
                    WordList list = new WordList(lang, ime.getAssets().open("words/" + lang.code + ".txt"));
                    main.post(() -> lists.put(lang, list));
                } catch (IOException ignored) {
                    // A missing word list must not block taps or dictation.
                }
            });
        }
    }

    void bind(KeyboardPanel panel) {
        this.panel = panel;
        panel.board.bind(this);
    }

    void start(EditorInfo info) {
        field = FieldMode.from(info);
        started = true;
        temporaryVoice = null;
        language = options.current();
        if (field.email() || field.url() || field.sensitive()
                || (info.imeOptions & EditorInfo.IME_FLAG_FORCE_ASCII) != 0) language = InputLanguage.EN;
        reset();
        panel.board.start(field, language);
        updateCase(false);
        int current = ++session;
        personal.clear();
        personalized = field.prose() && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
        if (personalized && (options.enabled(Option.SUGGEST) || options.enabled(Option.CORRECT))) {
            // Protect learned spellings even while the Android dictionary provider is loading.
            for (InputLanguage lang : InputLanguage.values()) personal.put(lang, dictionaryStore.localWords(lang));
            worker.execute(() -> {
                var snapshot = dictionaryStore.load();
                main.post(() -> {
                    if (current == session) personal = snapshot;
                });
            });
        }
    }

    void stop() {
        started = false;
        session++;
        personal.clear();
        temporaryVoice = null;
        reset();
        if (panel != null) panel.board.stop();
    }

    void close() {
        stop();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    void reset() {
        typedHere = "";
        reset(false);
    }

    private void reset(boolean refreshingWords) {
        revision++;
        main.removeCallbacks(update);
        if (!refreshingWords && panel != null) panel.setChoices(Collections.emptyList(), null);
        spaceTime = 0;
        autoSpace = false;
        undoText = undoOriginal = null;
        undoTyped = false;
        correctionRejected = false;
    }

    private InputConnection target() {
        if (!started) return null;
        ime.prepareTyping();
        return ime.getCurrentInputConnection();
    }

    private static String before(InputConnection ic, int max) {
        CharSequence value = ic.getTextBeforeCursor(max, 0);
        return value == null ? "" : value.toString();
    }

    private static String word(InputConnection ic) {
        String text = before(ic, 64);
        int start = text.length();
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (!Character.isLetterOrDigit(c) && c != '\'' && c != '’' && c != '-') break;
            start--;
        }
        // Avoid rewriting part of a URL, mention, hashtag or identifier in a chat.
        if (start > 0 && "@#/._\\".indexOf(text.charAt(start - 1)) >= 0) return "";
        return text.substring(start);
    }

    /** Never apply a stale candidate after selection, cursor or surrounding text changed. */
    private static boolean replace(InputConnection ic, String original, String replacement) {
        if (original.isEmpty()) return false;
        ic.beginBatchEdit();
        try {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() != 0) return false;
            if (Character.isLetterOrDigit(original.codePointBefore(original.length()))
                    && !word(ic).equals(original)) return false;
            if (!before(ic, original.length()).equals(original)) return false;
            CharSequence after = ic.getTextAfterCursor(1, 0);
            if (after != null && after.length() > 0 && (Character.isLetterOrDigit(after.charAt(0))
                    || "-_'’".indexOf(after.charAt(0)) >= 0)) return false;
            return ic.deleteSurroundingText(original.length(), 0) && ic.commitText(replacement, 1);
        } finally {
            ic.endBatchEdit();
        }
    }

    private void updateCase(boolean typed) {
        if (!started) return;
        InputConnection ic = ime.getCurrentInputConnection();
        boolean upper = ic != null && field.caps() != 0 && options.enabled(Option.CAPITALS)
                && ic.getCursorCapsMode(field.caps()) != 0;
        panel.board.autoCase(upper, typed);
    }

    void selectionChanged() {
        if (!started) return;
        updateCase(false);
    }

    private boolean learning() {
        return started && personalized && dictionaryStore.learning();
    }

    private String completedWord(InputConnection ic) {
        if (!learning() || typedHere.length() < 3 || !typedHere.equals(word(ic))) return "";
        CharSequence after = ic.getTextAfterCursor(1, 0);
        if (after != null && after.length() != 0 && !Character.isWhitespace(after.charAt(0))
                && ".,!?:;…".indexOf(after.charAt(0)) < 0) return "";
        return typedHere;
    }

    @Override public void type(String text) {
        InputConnection ic = target();
        if (ic == null) return;
        long lastSpace = spaceTime;
        boolean allowCorrection = !correctionRejected;
        boolean punctuation = text.length() == 1 && ".,!?:;…".contains(text);
        boolean trim = autoSpace && punctuation;
        boolean refresh = Character.isLetterOrDigit(text.codePointAt(0)) && suggests();
        reset(refresh);
        boolean space = text.equals(" ");
        String completed = space || punctuation ? completedWord(ic) : "";
        boolean inserted = false;
        if ((space || punctuation) && field.prose()) {
            long now = SystemClock.uptimeMillis();
            if (space && lastSpace > 0 && now - lastSpace < 450 && options.enabled(Option.DOUBLE_SPACE)) {
                String prior = before(ic, 3);
                if (prior.length() > 1 && prior.endsWith(" ")
                        && Character.isLetterOrDigit(prior.codePointBefore(prior.length() - 1))) {
                    inserted = replace(ic, " ", ". ");
                }
            }
            if (!inserted && allowCorrection && options.enabled(Option.CORRECT) && lists.containsKey(language)) {
                String typed = word(ic);
                String fix = lists.get(language).suggest(typed, personalWords()).correction();
                if (fix != null && replace(ic, typed, fix + text)) {
                    undoText = fix + text;
                    undoOriginal = typed;
                    undoTyped = !completed.isEmpty();
                    inserted = true;
                }
            }
            if (space && (!inserted || undoText != null)) spaceTime = now;
        }
        boolean committed = false;
        if (!inserted && !(trim && replace(ic, " ", text))) {
            if (field.type() == 0 && text.length() == 1) ime.sendKeyChar(text.charAt(0));
            else committed = ic.commitText(text, 1);
        }
        if (committed && !completed.isEmpty()) dictionaryStore.accept(language, completed);
        if (committed && learning() && text.length() == 1 && typedHere.length() < FrequentWords.MAX_LENGTH
                && (Character.isLetter(text.charAt(0)) || text.equals("-") || text.equals("'"))) {
            typedHere += text;
        } else typedHere = "";
        updateCase(true);
        if (refresh) main.postDelayed(update, 35);
    }

    private boolean suggests() {
        return field.prose() && panel.board.typingLetters() && options.enabled(Option.SUGGEST);
    }

    private PersonalWords personalWords() {
        PersonalWords words = personal.get(language);
        return words == null ? PersonalWords.EMPTY : words;
    }

    private void suggest() {
        InputConnection ic = ime.getCurrentInputConnection();
        WordList dictionary = lists.get(language);
        if (ic == null || dictionary == null) return;
        String typed = word(ic);
        if (typed.isEmpty()) {
            panel.setChoices(Collections.emptyList(), null);
            return;
        }
        int expected = revision;
        PersonalWords saved = personalWords();
        worker.execute(() -> {
            List<String> words = dictionary.suggest(typed, saved).choices();
            main.post(() -> {
                if (expected == revision && ic == ime.getCurrentInputConnection()) show(typed, words);
            });
        });
    }

    private void show(String original, List<String> choices) {
        panel.setChoices(choices, choice -> {
            InputConnection ic = target();
            boolean manual = learning() && original.equals(typedHere);
            reset();
            if (ic != null && replace(ic, original, choice + " ")) {
                if (manual) dictionaryStore.accept(language, choice);
                autoSpace = true;
                updateCase(true);
            }
        });
    }

    @Override public boolean glide(float[] path, LetterLayout layout, boolean upper, boolean caps) {
        WordList dictionary = lists.get(language);
        if (!started || !field.prose() || dictionary == null) return false;
        List<String> matched = dictionary.glide(path, layout);
        if (matched.isEmpty()) return false;
        InputConnection ic = target();
        if (ic == null) return false;
        reset();
        List<String> words = new ArrayList<>();
        for (String value : matched) {
            words.add(caps ? value.toUpperCase(language.locale)
                    : upper ? Character.toUpperCase(value.charAt(0)) + value.substring(1) : value);
        }
        String prior = before(ic, 2);
        String space = prior.length() > 0 && Character.isLetterOrDigit(prior.codePointBefore(prior.length()))
                ? " " : "";
        String inserted = words.get(0) + " ";
        if (!ic.commitText(space + inserted, 1)) return false;
        autoSpace = true;
        updateCase(true);
        if (options.enabled(Option.SUGGEST)) show(inserted, words);
        return true;
    }

    @Override public void delete() {
        InputConnection ic = target();
        if (ic == null) return;
        boolean reverted = undoText != null && replace(ic, undoText, undoOriginal);
        String remaining = reverted ? (undoTyped ? undoOriginal : "")
                : typedHere.substring(0, Math.max(0, typedHere.length() - 1));
        reset();
        typedHere = remaining;
        // A space immediately after undo accepts the spelling the user just restored.
        correctionRejected = reverted;
        if (!reverted) ime.deletePrevious();
        updateCase(true);
        if (suggests()) main.postDelayed(update, 35);
    }

    @Override public void enter() {
        InputConnection ic = target();
        if (ic == null) return;
        String completed = completedWord(ic);
        if (!completed.isEmpty()) dictionaryStore.accept(language, completed);
        reset();
        if (!ime.sendDefaultEditorAction(true)) ime.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        updateCase(true);
    }

    @Override public void move(int code) {
        if (target() == null) return;
        reset();
        ime.sendDownUpKeyEvents(code);
    }

    @Override public void edit(int command) {
        InputConnection ic = target();
        reset();
        if (ic != null) ic.performContextMenuAction(command);
    }

    @Override public void pageChanged() {
        reset(false);
        updateCase(false);
    }

    @Override public void changeLanguage(View key, boolean picker) {
        if (target() == null) return;
        List<InputLanguage> languages = options.languages();
        if (!picker && (languages.size() > 1 || !languages.contains(language))) {
            select(languages.get((languages.indexOf(language) + 1) % languages.size()));
            return;
        }
        PopupMenu menu = new PopupMenu(panel.getContext(), key);
        for (InputLanguage choice : InputLanguage.values()) {
            menu.getMenu().add(choice.label).setCheckable(true).setChecked(choice == language)
                    .setOnMenuItemClickListener(item -> {
                        select(choice);
                        return true;
                    });
        }
        menu.getMenu().add(R.string.keyboard_picker).setOnMenuItemClickListener(item -> {
            ime.getSystemService(InputMethodManager.class).showInputMethodPicker();
            return true;
        });
        menu.show();
    }

    String voiceLanguage(ModelStore.Model model) {
        String selected = ModelStore.get(ime).language(model);
        if (temporaryVoice != null && !selected.isEmpty() && model.languages().contains(temporaryVoice)) {
            return temporaryVoice;
        }
        return selected;
    }

    void clearVoiceOverride() {
        temporaryVoice = null;
    }

    private void select(InputLanguage choice) {
        reset();
        language = choice;
        temporaryVoice = null;
        if (!field.sensitive() && !field.email() && !field.url()) {
            if (options.languages().contains(choice)) {
                options.select(choice);
                options.syncVoice(ime, choice);
            } else if (options.enabled(Option.SYNC)) {
                temporaryVoice = choice.code;
            }
        }
        panel.board.start(field, language);
        updateCase(false);
        ime.render();
    }
}
