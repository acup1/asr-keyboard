package io.github.asrkeyboard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class WordListTest {
    private static WordList load(InputLanguage language) throws IOException {
        return new WordList(language, Files.newInputStream(
                Path.of("app/src/main/assets/words", language.code + ".txt")));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void checkAlternatives(InputLanguage language) {
        for (boolean digits : new boolean[]{true, false}) {
            for (boolean signs : new boolean[]{true, false}) {
                var layout = new LetterLayout(language, digits, signs, Map.of());
                for (int row = 0; row < language.rows.length; row++) {
                    for (int column = 0; column < language.rows[row].length(); column++) {
                        char key = language.rows[row].charAt(column);
                        var hold = layout.hold(key);
                        List<String> choices = List.of(hold.labels());
                        check(!choices.isEmpty(), "Missing long press for " + key);
                        check(hold.hint().isEmpty() || choices.contains(hold.hint()), "Missing hint " + key);
                        check(!signs || hold.first().equals(hold.hint()), "Wrong primary hint for " + key);
                        check(!choices.contains(String.valueOf(key)) && choices.stream().distinct().count() == choices.size(),
                                "Repeated choice for " + key);
                        if (row == 0 && column < 10) {
                            String digit = "1234567890".substring(column, column + 1);
                            check(choices.contains(digit) == !digits, "Digit row for " + key);
                        }
                    }
                }
                switch (language) {
                    case RU -> {
                        check(layout.hold('е').first().equals("ё"), "Hold е for ё");
                        check(layout.hold('ь').first().equals("ъ"), "Hold ь for ъ");
                        if (digits && signs) check(layout.hold('е').text().equals("ё["), "Bracket after ё");
                        if (!digits) check(List.of(layout.hold('е').labels()).contains("е\u0301"), "Stressed е");
                    }
                    case UK -> {
                        check(layout.hold('г').first().equals("ґ"), "Hold г for ґ");
                        check(layout.hold('і').first().equals("ї"), "Hold і for ї");
                    }
                    case EN -> check(layout.hold('a').text().contains("á"), "English accents");
                }
            }
        }
    }

    private static void swipe(InputLanguage language, WordList list, String word) {
        swipe(new LetterLayout(language, false, false, Map.of()), list, word);
    }

    private static void swipe(LetterLayout layout, WordList list, String word) {
        InputLanguage language = layout.language;
        String keys = word.replace("-", "").replace(" ", "");
        float[] path = new float[keys.length() * 2];
        for (int i = 0; i < keys.length(); i++) {
            char key = language.base(keys.charAt(i));
            for (int r = 0; r < 3; r++) {
                String row = layout.row(r);
                int column = row.indexOf(key);
                if (column < 0) continue;
                path[2 * i] = language.center(r, column) + .12f * (i % 3 - 1);
                path[2 * i + 1] = r + .5f + .15f * (i % 2);
            }
        }
        List<String> choices = list.glide(path, layout);
        check(!choices.isEmpty() && choices.get(0).equals(word), word + " → " + choices);
    }

    private static void checkCompounds(WordList ru) throws IOException {
        int checked = 0;
        for (String word : Files.readAllLines(Path.of("app/src/main/assets/words/ru.txt"))) {
            String joined = word.replace("-", "").replace(" ", "");
            if (word.equals(joined)) continue;
            WordList.Matches result = ru.suggest(joined);
            check(word.equals(result.correction()) && word.equals(result.choices().get(0)),
                    joined + " → " + result);
            checked++;
        }
        check(checked > 250, "Compound list missing");
        for (String pair : List.of("както:как-то", "Както:Как-то", "КАКТО:КАК-ТО", "ктонибудь:кто-нибудь",
                "поэтомуто:поэтому-то", "чтото:что-то", "попрежнему:по-прежнему", "изза:из-за",
                "потомучто:потому что", "какбудто:как будто", "вобщем:в общем", "коекак:кое-как")) {
            String[] parts = pair.split(":");
            check(parts[1].equals(ru.suggest(parts[0]).correction()), pair);
        }
        for (String original : List.of("как-то", "из-за", "что", "зато", "чтобы", "потому",
                "почему", "поэтому", "когда", "както3", "тест-както")) {
            check(ru.suggest(original).correction() == null, "Incorrect replacement " + original);
        }
        swipe(InputLanguage.RU, ru, "как-то");
        System.out.println("Checked " + checked + " joined spellings");
    }

    private static void checkPersonal(WordList ru, WordList en) throws IOException {
        byte[] plain = ("\ufeff# Gboard Dictionary version:2\r\n"
                + "# Gboard Dictionary format:shortcut\tword\tlanguage_tag\tpos_tag\n"
                + "дп\tДобро пожаловать!\tru-RU\t\n\tПрвиет\tru_RU\t\n"
                + "t9\tTinyASR\tund\t\n\tTinyTest\ten-US\t\n"
                + "t9\tTinyASR\tund\t\n\tIgnored\tfr-FR\t\n").getBytes(StandardCharsets.UTF_8);
        var buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            zip.putNextEntry(new ZipEntry("dictionary.txt"));
            zip.write(plain);
        }
        var entries = DictionaryImport.read(new ByteArrayInputStream(buffer.toByteArray()));
        check(entries.size() == 4 && entries.equals(DictionaryImport.read(new ByteArrayInputStream(plain))),
                "Gboard import and deduplication");
        var words = entries.stream().map(PersonalWords.Entry::parse).toList();
        var russian = new PersonalWords(InputLanguage.RU, words);
        var english = new PersonalWords(InputLanguage.EN, words);
        check(ru.suggest("Првиет", russian).correction() == null, "Personal spelling protected");
        check(ru.suggest("дп", russian).choices().get(0).equals("Добро пожаловать!"), "Shortcut");
        check(ru.suggest("дп", russian).correction() == null, "No automatic expansion");
        check(en.suggest("t9", english).choices().get(0).equals("TinyASR"), "Global entry");
        check(en.suggest("tinyt", english).choices().contains("TinyTest"), "Saved capitalization");
        check(!ru.suggest("tinyt", russian).choices().contains("TinyTest"), "Locale isolation");
        for (byte[] bad : List.of(new byte[0], new byte[2100000], new byte[]{'P','K',3,4})) {
            try {
                DictionaryImport.read(new ByteArrayInputStream(bad));
                throw new AssertionError("Invalid import accepted");
            } catch (IOException expected) { }
        }
    }

    private static void checkLearning(WordList ru) {
        var index = new FrequentWords(InputLanguage.RU);
        var personal = new PersonalWords(InputLanguage.RU, List.of(), index);
        for (String invalid : List.of("в", "а1б", "пять слов", "ян@декс", "фыва.ру", "abc", "а".repeat(33))) {
            for (int i = 0; i < 4; i++) check(index.accept(invalid) == null, "Learned " + invalid);
        }
        check(index.accept("Квакодром") == null && index.accept("квакодром") == null,
                "Rare words must stay in memory");
        check(!personal.contains("квакодром"), "Learned too early");
        var change = index.accept("КВАКОДРОМ");
        check(change.count() == 3 && personal.contains("квакодром"), "Learned spelling");
        check(ru.suggest("Ква", personal).choices().get(0).equals("Квакодром"), "Prefix case");
        for (int i = 0; i < 4; i++) index.accept("квакофон");
        check(ru.suggest("ква", personal).choices().get(0).equals("квакофон"), "Use frequency");
        for (int i = 0; i < 3; i++) index.accept("првиет");
        check(ru.suggest("првиет", personal).correction() == null, "Learned word protected");
        index.clear();
        check(!personal.contains("квакодром") && "привет".equals(ru.suggest("првиет", personal).correction()),
                "Clearing learned entries");
        index.restore(change.word(), change.count());
        check(index.suggestions("ква", "КВА").equals(List.of("КВАКОДРОМ")), "Restore persistence");
    }

    private static void checkLayout() {
        var ru = InputLanguage.RU;
        check(List.of(ru.rows).equals(List.of("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")), "ЙЦУКЕН");
        check(ru.symbols(false)[1].equals("@#₽_&-+()/"), "Rubles");
        check(ru.symbols(true)[2].equals("%©®™✓[]"), "Extra symbols");
        var standard = new LetterLayout(ru, false, false, Map.of());
        check(standard.hold('е').hint().equals("5") && standard.hold('ф').hint().isEmpty(),
                "Default digit hints");
        var hints = new LetterLayout(ru, false, true, Map.of());
        check(hints.hold('в').hint().equals("₽"), "Optional hints");
        check(hints.hold('р').first().equals("-") && hints.hold('а').first().equals("_"), "Separate punctuation");
        var custom = new LetterLayout(ru, true, true, Map.of("а", "-—", "р", "_", "е", "[ё", "б", ""));
        check(custom.hold('р').hint().equals("_") && custom.hold('а').hint().equals("-"), "Swapped signs");
        check(custom.hold('е').custom() && custom.hold('е').first().equals("["), "Custom priority");
        check(custom.hold('б').labels().length == 0 && custom.hold('б').hint().isEmpty(), "No popup");
        check(List.of(LetterLayout.split("ёе\u0301⭐😃")).equals(List.of("ё","е\u0301","⭐","😃")), "Glyphs");
        check(LetterLayout.split("&&") == null && LetterLayout.split("! ?") == null
                && LetterLayout.split("1234567890-") == null, "Reject invalid choices");
        var invalid = new LetterLayout(ru, true, true, Map.of(LetterLayout.ORDER, "е".repeat(31), "а", "%%"));
        check(invalid.order.equals(standard.order) && invalid.hold('а').first().equals("_"), "Safe defaults");
        for (InputLanguage lang : InputLanguage.values()) {
            var base = new LetterLayout(lang, true, true, Map.of());
            for (int offset = 1; offset < base.order.length(); offset++) {
                String order = base.order.substring(offset) + base.order.substring(0, offset);
                var moved = new LetterLayout(lang, true, true, Map.of(LetterLayout.ORDER, order));
                for (char key : order.toCharArray()) check(!moved.hold(key).first().isEmpty(), "Moved " + key);
            }
        }
        check(Math.abs(ru.center(2, 0) * 426 / 11 - 65) < 2, "Я after wide Shift");
        check(InputLanguage.EN.center(1, 0) == 1, "QWERTY offset");
        var wide = KeyboardSize.AUTO.grid(432, 864, false);
        check(wide.height() == 236 && wide.digits() == 0 && wide.letterPixels(1) == 176, "Wide portrait");
        check(wide.letterPixels(2.625f) == 464, "420 dpi");
        var phone = KeyboardSize.AUTO.grid(360, 800, false);
        check(phone.height() == 199 && phone.letterPixels(1) == 151, "Portrait");
        var landscape = KeyboardSize.AUTO.grid(864, 432, false);
        check(landscape.height() == 170 && landscape.letterPixels(2.625f) == 340, "Landscape");
        int[] widths = new int[6];
        KeyboardSize.bottomWidths(407, widths);
        check(java.util.Arrays.equals(widths, new int[]{61, 40, 40, 164, 40, 62}), "Bottom row rounding");
        for (int width = 300; width <= 2400; width++) {
            KeyboardSize.bottomWidths(width, widths);
            check(java.util.Arrays.stream(widths).sum() == width, "Space row width");
        }
    }

    public static void main(String[] args) throws IOException {
        checkLayout();
        for (InputLanguage language : InputLanguage.values()) checkAlternatives(language);
        WordList ru = load(InputLanguage.RU);
        WordList en = load(InputLanguage.EN);
        WordList uk = load(InputLanguage.UK);
        var base = new LetterLayout(InputLanguage.RU, true, true, Map.of());
        var switched = new LetterLayout(InputLanguage.RU, true, true,
                Map.of(LetterLayout.ORDER, base.swap('п', 'х'), "п", "!"));
        check(switched.row(0).endsWith("п") && switched.row(1).charAt(4) == 'х', "Letter swap");
        check(switched.hold('п').first().equals("!"), "Custom hold follows letter");
        swipe(switched, ru, "привет");
        checkCompounds(ru);
        checkPersonal(ru, en);
        checkLearning(ru);
        check(ru.suggest("Прив").choices().contains("Привет"), "Case preservation");
        check(ru.suggest("ПРИВ").choices().contains("ПРИВЕТ"), "Caps lock");
        check(ru.suggest("Привет").correction() == null, "Known word");
        check(ru.suggest("приветприветприветприветпривет").choices().isEmpty(), "Word limit");
        check("Привет".equals(ru.suggest("Првиет").correction()), "Transposition");
        check("hello".equals(en.suggest("helllo").correction()), "Repeated letter");
        check("дякую".equals(uk.suggest("дякуу").correction()), "Substitution");
        check(en.suggest("keybo").choices().contains("keyboard"), "Mobile terms");
        check(uk.suggest("прив").choices().contains("привіт"), "Ukrainian prefix");
        for (String word : List.of("привет", "мир", "клавиатура", "спасибо", "сообщение")) {
            swipe(InputLanguage.RU, ru, word);
        }
        for (String word : List.of("hello", "world", "keyboard", "thanks")) {
            swipe(InputLanguage.EN, en, word);
        }
        swipe(InputLanguage.UK, uk, "привіт");
        swipe(InputLanguage.UK, uk, "дякую");
        System.out.println("Long-press alternatives, word list and glide checks passed");
    }
}
