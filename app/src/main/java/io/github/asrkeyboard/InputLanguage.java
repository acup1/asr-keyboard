package io.github.asrkeyboard;

import java.util.Locale;

enum InputLanguage {
    RU("Русский", "йцукенгшщзх", "фывапролджэ", "ячсмитьбю"),
    EN("English", "qwertyuiop", "asdfghjkl", "zxcvbnm"),
    UK("Українська", "йцукенгшщзх", "фівапролджє", "ячсмитьбю");

    final String label;
    final String[] rows;
    final String code;
    final Locale locale;

    InputLanguage(String label, String... rows) {
        this.label = label;
        this.rows = rows;
        code = name().toLowerCase(Locale.ROOT);
        locale = Locale.forLanguageTag(code);
    }

    static InputLanguage from(String code) {
        for (InputLanguage language : values()) if (language.code.equals(code)) return language;
        return null;
    }

    // Some characters live under a long press. Treat them as the base key for glide paths.
    char base(char letter) {
        return switch (letter) {
            case 'ё' -> 'е';
            case 'ъ' -> 'ь';
            case 'ґ' -> 'г';
            case 'ї' -> 'і';
            default -> letter;
        };
    }

    // The Cyrillic Shift is slightly wider than Delete before row weights are rounded.
    float sideWeight(int row, boolean left) {
        if (row == 2 && this != EN) return left ? 1.295f : 9f / 7f;
        return (rows[0].length() - rows[row].length()) * .5f;
    }

    float center(int row, int column) {
        float left = sideWeight(row, true);
        float width = left + rows[row].length() + sideWeight(row, false);
        return (left + column + .5f) * rows[0].length() / width;
    }

    private static final String[][] SYMBOLS = {
            {"%‰", "\\", "|", "=≠", "[", "]", "<", ">", "{", "}", "`[]{}"},
            {"@", "#№", "$€", "_", "&", "-—–", "+±", "([{", ")]}", "/÷", "~"},
            {"*×", "\"«»", "'‘’", ":", ";", "!¡", "?¿", "\\", "%‰"}
    };

    String currency() {
        return switch (this) {
            case RU -> "₽";
            case UK -> "₴";
            case EN -> "$";
        };
    }

    String[] symbols(boolean more) {
        if (!more) return new String[]{"1234567890", "@#" + currency() + "_&-+()/", "*\"':;!?"};
        String currencies = this == EN ? "£¢€¥" : "£€$¢";
        return new String[]{"~`|•√π÷×§∆", currencies + "^°={}\\", "%©®™✓[]"};
    }

    String defaultHold(char key, int row, int column, boolean digitRow) {
        String variants = switch (key) {
            case 'е' -> this == RU ? "ё" : "";
            case 'ь' -> this == RU ? "ъ" : "'";
            case 'г' -> this == UK ? "ґ" : "";
            case 'і' -> "ї";
            case 'a' -> "áàâäãåæ";
            case 'e' -> "éèêë";
            case 'u' -> "üúùû";
            case 'i' -> "íìîï";
            case 'o' -> "öóòôõø";
            case 'n' -> "ñ";
            case 'c' -> "ç";
            case 's' -> "ß";
            default -> "";
        };
        // Digits and punctuation belong to positions. Accents and additional letters follow the key.
        boolean number = row == 0 && !digitRow && column < 10;
        String signs = number ? "1234567890".substring(column, column + 1)
                : SYMBOLS[row][column].replace("$", currency());
        if (this != EN && !variants.isEmpty()) {
            String extra = signs.substring(0, 1);
            if (extra.equals(variants)) extra = "";
            return variants + extra + (this == RU && key == 'е' && !digitRow ? "е\u0301ѣ" : "");
        }
        return signs + variants;
    }
}
