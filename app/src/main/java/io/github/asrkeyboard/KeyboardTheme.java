package io.github.asrkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

enum KeyboardTheme {
    SYSTEM("system", R.string.theme_system, 0, 0, 0),
    LIGHT("light", R.string.theme_light, 0xfff1f3f5, 0xff263c4b, 0xffffffff),
    DARK("dark", R.string.theme_dark, 0xff1a2026, 0xffb5cfe4, 0xff252e37),
    BLACK("black", R.string.theme_black, 0xff000000, 0xff26a69a, 0xff303030),
    LAGOON("lagoon", R.string.theme_lagoon, 0xffe6f0ed, 0xff215c50, 0xfff6fbf9),
    IRIS("iris", R.string.theme_iris, 0xffeeeaf6, 0xff5d427c, 0xfffaf7fd),
    SAND("sand", R.string.theme_sand, 0xfff0e9df, 0xff684938, 0xfffff9f1);

    record Palette(int background, int accent, int key) {
        int ink() { return contrast(background); }
        int onAccent() { return contrast(accent); }
        int enter() { return equals(BLACK.colors) ? blend(accent, Color.WHITE, 42) : accent; }
        int onKey() { return contrast(key); }
        int line() { return blend(key, onKey(), 18); }
        int muted() { return blend(background, ink(), 74); }
        int recording() { return Color.luminance(background) > 0.18f ? 0xffab3339 : 0xffffaeb4; }
    }

    enum ColorSlot {
        BACKGROUND("background_color", R.string.theme_background),
        ACCENT("accent_color", R.string.theme_accent),
        SECONDARY("secondary_color", R.string.theme_secondary);

        final String key;
        final int label;
        ColorSlot(String key, int label) {
            this.key = key;
            this.label = label;
        }

        int read(Palette colors) {
            return switch (this) {
                case BACKGROUND -> colors.background();
                case ACCENT -> colors.accent();
                case SECONDARY -> colors.key();
            };
        }
    }

    private static final String THEME = "theme";
    private static final String SIZE = "keyboard_size";
    private static final String BORDERS = "key_borders";
    private static final String OPACITY = "mini_opacity";
    final String id;
    final int label;
    private final Palette colors;

    KeyboardTheme(String id, int label, int background, int accent, int secondary) {
        this.id = id;
        this.label = label;
        colors = new Palette(background, accent, secondary);
    }

    Palette palette(Context context) {
        if (this != SYSTEM) return colors;
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? DARK.colors : LIGHT.colors;
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("keyboard_appearance", Context.MODE_PRIVATE);
    }

    static KeyboardTheme selected(Context context) {
        String id = preferences(context).getString(THEME, SYSTEM.id);
        for (KeyboardTheme theme : values()) if (theme.id.equals(id)) return theme;
        return SYSTEM;
    }

    static void select(Context context, KeyboardTheme theme) {
        preferences(context).edit().putString(THEME, theme.id)
                .remove(ColorSlot.BACKGROUND.key)
                .remove(ColorSlot.ACCENT.key)
                .remove(ColorSlot.SECONDARY.key).apply();
    }

    static Palette current(Context context) {
        Palette base = selected(context).palette(context);
        SharedPreferences prefs = preferences(context);
        return new Palette(prefs.getInt(ColorSlot.BACKGROUND.key, base.background()),
                prefs.getInt(ColorSlot.ACCENT.key, base.accent()),
                prefs.getInt(ColorSlot.SECONDARY.key, base.key()));
    }

    static void setColor(Context context, ColorSlot slot, int color) {
        preferences(context).edit().putInt(slot.key, color).apply();
    }

    static void resetColor(Context context, ColorSlot slot) {
        preferences(context).edit().remove(slot.key).apply();
    }

    static boolean customColors(Context context) {
        var prefs = preferences(context);
        for (ColorSlot slot : ColorSlot.values()) if (prefs.contains(slot.key)) return true;
        return false;
    }

    static boolean borders(Context context) {
        return preferences(context).getBoolean(BORDERS, true);
    }

    static KeyboardSize size(Context context) {
        String value = preferences(context).getString(SIZE, "");
        for (KeyboardSize size : KeyboardSize.values()) if (size.name().equals(value)) return size;
        return KeyboardSize.AUTO;
    }

    static void setSize(Context context, KeyboardSize size) {
        preferences(context).edit().putString(SIZE, size.name()).apply();
    }

    static void setBorders(Context context, boolean value) {
        preferences(context).edit().putBoolean(BORDERS, value).apply();
    }

    static int miniOpacity(Context context) {
        return preferences(context).getInt(OPACITY, 100);
    }

    static void setMiniOpacity(Context context, int value) {
        preferences(context).edit().putInt(OPACITY, value).apply();
    }

    static int contrast(int color) {
        return Color.luminance(color) > 0.179f ? Color.BLACK : Color.WHITE;
    }

    static int blend(int base, int tint, int percent) {
        int remainder = 100 - percent;
        return Color.rgb((Color.red(base) * remainder + Color.red(tint) * percent) / 100,
                (Color.green(base) * remainder + Color.green(tint) * percent) / 100,
                (Color.blue(base) * remainder + Color.blue(tint) * percent) / 100);
    }
}
