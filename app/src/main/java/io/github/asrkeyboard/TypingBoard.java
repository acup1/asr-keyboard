package io.github.asrkeyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import static io.github.asrkeyboard.TypingOptions.Option;

/** Key faces use inset backgrounds so the gaps between adjacent keys remain tappable. */
final class TypingBoard extends LinearLayout {
    interface Actions {
        void type(String text);
        void delete();
        void enter();
        void move(int keyCode);
        void edit(int command);
        void changeLanguage(View key, boolean picker);
        boolean glide(float[] path, LetterLayout layout, boolean upper, boolean caps);
        void pageChanged();
    }

    private enum Page { ABC, SYMBOLS, MORE, PAD, EMOJI, EDIT, NUMBER }
    private enum Style { PLAIN, SPECIAL, TOGGLE, SPACE, ACCENT }
    private record Face(View view, Style style) {}
    private record Letter(TextView view, String lower) {}
    private record Hint(TextView key, String value) {}

    // The second choice after a slash is for devices with older system emoji fonts.
    private static final String[] EMOJI = {
            "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😍 🥰/😚 😘 😋 😜 🤪 😎 🤩 🥳/😝 🥹/😌 🥲/😥",
            "😢 😭 😔 😤 😡 😱 😅 😓 🤔 🤨 🧐 😑 😐 🙄 🤭 🤫 😴 😬 😮 😲 🤯 🥺/😟 😏 😌",
            "👍 👎 👏 🙌 🤝 🙏 ✌️ 👌 💪 👋 🤞 🤗 🫶/💞 👀 🧠 🫂/👥 🤷 🤦 🕺 💃 👶 🧑 👩 👨",
            "❤️ 🧡 💛 💚 💙 💜 🖤 🤍/💗 💔 💕 💖 💯 🔥 ✨ 🎉 🎁 ✅ ❌ ⚠️ ❗ ❓ ⭐ 💫 💡",
            "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐸 🐵 🐣 🦋 🐝 🌹 🌸 🌲 ☀️ 🌙 🌈 ☁️ ❄️",
            "🍎 🍒 🍓 🍊 🍉 🍌 🥑 🍅 🍔 🍟 🍕 🌭 🥗 🍝 🍣 🍰 🎂 🍩 🍫 ☕ 🍵 🥂 🍺 🍷",
            "🚀 ✈️ 🚗 🚕 🚌 🚲 🚂 🏠 🌍 🌊 🏖️ 🏔️ 🎵 🎧 🎸 🎬 📷 🏆 ⚽ 🎮 📱 💻 📌 ⏰"
    };

    private final TypingOptions options;
    private final List<Face> faces = new ArrayList<>();
    private final List<Letter> letters = new ArrayList<>();
    private final List<Hint> hints = new ArrayList<>();
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trail = new Path();
    private final KeyGestures gestures;
    private Actions actions;
    private InputLanguage language;
    private LetterLayout layout;
    private FieldMode field = FieldMode.from(null);
    private KeyboardTheme.Palette colors;
    private boolean borders;
    private Page page = Page.ABC;
    private int emojiCategory;
    private KeyboardSize size;
    private KeyboardSize.Grid grid;
    private int letterHeight;
    private int letterTop;
    private int bottomHeight;
    private TextView comma;
    private final Drawable smiley;
    private boolean upper;
    private boolean locked;
    private boolean manualCase;
    private long lastShift;
    private ImageButton shift;
    private RepeatingBackspace repeat;

    TypingBoard(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setMotionEventSplittingEnabled(true);
        colors = KeyboardTheme.current(context);
        options = new TypingOptions(context);
        language = options.current();
        gestures = new KeyGestures(this);
        smiley = context.getDrawable(R.drawable.ic_emoji).mutate();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.dp(context, 6));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        hintPaint.setTextAlign(Paint.Align.RIGHT);
        rebuild();
    }

    void bind(Actions actions) { this.actions = actions; }

    int holdDelay() { return options.holdDelay(); }

    void start(FieldMode field, InputLanguage language) {
        this.field = field;
        this.language = language;
        upper = locked = manualCase = false;
        lastShift = 0;
        page = field.pad() ? Page.NUMBER : Page.ABC;
        rebuild();
    }

    boolean compact() {
        return getResources().getConfiguration().screenHeightDp < 500;
    }

    boolean narrow() {
        return getResources().getConfiguration().screenWidthDp < 360;
    }

    boolean typingLetters() { return page == Page.ABC; }

    void editPage() { page(page == Page.EDIT ? regular() : Page.EDIT); }

    private Page regular() { return field.pad() ? Page.NUMBER : Page.ABC; }

    private void page(Page next) {
        page = next;
        rebuild();
        if (actions != null) actions.pageChanged();
    }

    void stop() {
        if (repeat != null) repeat.stop();
        gestures.cancel();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    void rebuild() {
        stop();
        removeAllViews();
        faces.clear();
        letters.clear();
        hints.clear();
        shift = null;
        comma = null;
        size = KeyboardTheme.size(getContext());
        var config = getResources().getConfiguration();
        var metrics = getResources().getDisplayMetrics();
        int screenHeight = config.screenHeightDp;
        // Keep the bottom clearance on tall phones when Android display scaling is enlarged.
        if (!compact() && metrics.ydpi > 0) {
            screenHeight = Math.max(screenHeight, Math.round(metrics.heightPixels * 160f / metrics.ydpi));
        }
        grid = size.grid(config.screenWidthDp, screenHeight, !field.pad() && options.enabled(Option.DIGITS));
        hintPaint.setTextSize(Ui.dp(getContext(), grid.font() >= 25 ? 11 : 9));
        float density = metrics.density;
        letterHeight = size == KeyboardSize.AUTO ? grid.letterPixels(density)
                : Ui.dp(getContext(), grid.height() * 3 / 4);
        int height = size == KeyboardSize.AUTO && compact() ? (int) Math.ceil(grid.height() * density)
                : Ui.dp(getContext(), grid.height());
        bottomHeight = height - letterHeight;
        letterTop = Ui.dp(getContext(), grid.digits());
        switch (page) {
            case ABC -> alphabet();
            case SYMBOLS, MORE -> symbols();
            case PAD -> pad();
            case EMOJI -> emoji();
            case EDIT -> editing();
            case NUMBER -> number();
        }
        applyColors();
        // A second finger can land on the new page before the next traversal.
        // Give the new rows hit bounds immediately when the keyboard is on screen.
        if (getWidth() > 0 && isAttachedToWindow()) {
            measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            layout(getLeft(), getTop(), getRight(), getTop() + getMeasuredHeight());
        }
    }

    private LinearLayout row() {
        int index = getChildCount();
        int height;
        if (page == Page.EMOJI) {
            height = KeyboardSize.share(letterHeight + bottomHeight + letterTop, index, 5);
        } else if (page == Page.ABC && letterTop > 0 && index == 0) {
            height = letterTop;
        } else {
            if (page == Page.ABC && letterTop > 0) index--;
            int total = letterHeight + (page == Page.ABC ? 0 : letterTop);
            height = index == 3 ? bottomHeight : KeyboardSize.share(total, index, 3);
        }
        LinearLayout row = addRow(this, height);
        if (page == Page.ABC && index < 3 && language != InputLanguage.EN
                && (grid.font() >= 25 || compact())) {
            row.setPadding(1, 0, 1, 0);
        }
        return row;
    }

    private LinearLayout addRow(LinearLayout parent, int height) {
        LinearLayout row = Ui.row(getContext());
        row.setMotionEventSplittingEnabled(true);
        row.setBaselineAligned(false);
        parent.addView(row, new LayoutParams(-1, height));
        return row;
    }

    private void face(LinearLayout row, View key, float weight, Style style, Runnable action) {
        faces.add(new Face(key, style));
        key.setMinimumHeight(0);
        key.setMinimumWidth(0);
        key.setSoundEffectsEnabled(false);
        gestures.key(key);
        key.setOnClickListener(v -> {
            if (actions == null) return;
            haptic(v);
            action.run();
        });
        row.addView(key, new LayoutParams(0, -1, weight));
    }

    private void haptic(View key) {
        if (options.enabled(Option.HAPTICS)) key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private TextView text(LinearLayout row, String value, float weight, int size, Style style, Runnable action) {
        TextView key = new TextView(getContext());
        key.setSingleLine();
        key.setGravity(Gravity.CENTER);
        key.setIncludeFontPadding(false);
        key.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        key.setText(value);
        face(row, key, weight, style, action);
        return key;
    }

    private ImageButton icon(LinearLayout row, int image, int label, float weight, Style style, Runnable action) {
        ImageButton key = Ui.icon(getContext(), image, label);
        key.setTooltipText(null);
        face(row, key, weight, style, action);
        return key;
    }

    private void characters(LinearLayout row, String values) {
        for (int i = 0; i < values.length(); i++) {
            String value = values.substring(i, i + 1);
            TextView key = character(row, value, 1);
            if (page != Page.NUMBER) alternatives(key, symbolVariants(value));
        }
    }

    private static String symbolVariants(String symbol) {
        return switch (symbol) {
            case "1" -> "¹½⅓¼⅕⅙⅛";
            case "2" -> "²⅔⅖";
            case "3" -> "³¾⅗⅜";
            case "4" -> "⁴⅘";
            case "5" -> "⁵⅚⅝";
            case "6" -> "⁶";
            case "7" -> "⁷⅞";
            case "8" -> "⁸";
            case "9" -> "⁹";
            case "0" -> "⁰°";
            case "-" -> "—–−_";
            case "+" -> "±";
            case "%" -> "‰";
            case "#" -> "№";
            case "*" -> "×•";
            case "/" -> "\\÷";
            case "(" -> "[{<";
            case ")" -> "]}>";
            case "\"" -> "«»„“”";
            case "'" -> "‘’`";
            case "!" -> "¡";
            case "?" -> "¿";
            case "=" -> "≠≈≤≥";
            case "₽", "₴", "$", "€", "¥", "£", "¢" -> "$₽₴€£¥¢".replace(symbol, "");
            default -> "";
        };
    }

    private TextView character(LinearLayout row, String value, float weight) {
        int font = page == Page.SYMBOLS || page == Page.MORE || page == Page.PAD
                ? grid.font() : compact() ? 17 : 20;
        return text(row, value, weight, font, Style.PLAIN, () -> write(value));
    }

    void write(String value) {
        actions.type(value);
        if (" ".equals(value) && (page == Page.SYMBOLS || page == Page.MORE)) page(Page.ABC);
    }

    private void alphabet() {
        boolean digits = letterTop > 0;
        if (digits) {
            LinearLayout numbers = row();
            for (char digit : "1234567890".toCharArray()) {
                String value = String.valueOf(digit);
                alternatives(text(numbers, value, 1, size == KeyboardSize.AUTO ? grid.font() : 16,
                        Style.PLAIN, () -> write(value)), symbolVariants(value));
            }
        }
        layout = options.layout(language);
        for (int r = 0; r < 3; r++) {
            LinearLayout row = row();
            String keys = layout.row(r);
            float margin = language.sideWeight(r, true);
            if (r == 2) {
                shift = icon(row, shiftImage(), locked ? R.string.caps_lock : R.string.shift,
                        margin, Style.SPECIAL, this::shiftCase);
                shift.setOnLongClickListener(v -> {
                    manualCase = locked = upper = true;
                    updateCase();
                    return true;
                });
            }
            for (int i = 0; i < keys.length(); i++) {
                String lower = keys.substring(i, i + 1);
                // A and L also own the outer half-key so edge taps never fall in a dead zone.
                boolean outer = r == 1 && (i == 0 || i == keys.length() - 1);
                TextView key = text(row, letter(lower), outer ? 1 + margin : 1, grid.font(),
                        Style.PLAIN, () -> write(letter(lower)));
                letters.add(new Letter(key, lower));
                var hold = layout.hold(lower.charAt(0));
                if (!hold.hint().isEmpty()) hints.add(new Hint(key, hold.hint()));
                if (hold.labels().length > 0) alternatives(key, hold.labels());
                if (field.prose() && options.enabled(Option.GLIDE)) gestures.letter(key);
            }
            if (r == 2) delete(row, language.sideWeight(r, false));
        }
        bottom();
    }

    private String letter(String lower) { return upper ? lower.toUpperCase(language.locale) : lower; }

    private void alternatives(TextView key, String values) {
        if (values.isEmpty()) return;
        String[] choices = new String[values.length()];
        for (int i = 0; i < values.length(); i++) choices[i] = values.substring(i, i + 1);
        alternatives(key, choices);
    }

    private void alternatives(TextView key, String... values) {
        alternatives(key, PopupLayout.Keys.strip(values));
    }

    private void alternatives(TextView key, PopupLayout.Keys variants) {
        key.setHapticFeedbackEnabled(options.enabled(Option.HAPTICS));
        key.setOnLongClickListener(v -> {
            if (actions == null || !v.isShown()) return false;
            PopupLayout.Keys choices = variants;
            if (upper && variants.focus() < 0) {
                String[] labels = variants.labels().clone();
                for (int i = 0; i < labels.length; i++) {
                    if (!labels[i].startsWith(".")) labels[i] = letter(labels[i]);
                }
                choices = PopupLayout.Keys.strip(labels);
            }
            if (v.isPressed()) {
                gestures.showPopup(v, choices, colors);
            } else {
                // Accessibility long-clicks have no pointer for slide-to-select.
                PopupMenu menu = new PopupMenu(getContext(), v);
                for (String value : choices.labels()) {
                    menu.getMenu().add(value).setOnMenuItemClickListener(item -> {
                        write(value);
                        return true;
                    });
                }
                menu.show();
            }
            return true;
        });
    }

    private void shiftCase() {
        long now = SystemClock.uptimeMillis();
        if (!locked && now - lastShift < 350) {
            locked = upper = true;
        } else {
            upper = !upper;
            locked = false;
        }
        lastShift = now;
        manualCase = true;
        updateCase();
    }

    void autoCase(boolean value, boolean typed) {
        if (typed) {
            manualCase = false;
            lastShift = 0;
        }
        if (locked || manualCase || upper == value) return;
        upper = value;
        updateCase();
    }

    private int shiftImage() {
        return locked ? R.drawable.ic_caps : upper ? R.drawable.ic_shift_on : R.drawable.ic_shift;
    }

    private void updateCase() {
        for (Letter letter : letters) letter.view().setText(letter(letter.lower()));
        if (shift != null) {
            Ui.icon(shift, shiftImage(), locked ? R.string.caps_lock : R.string.shift);
            shift.setTooltipText(null);
        }
    }

    private void symbols() {
        boolean more = page == Page.MORE;
        String[] keys = language.symbols(more);
        characters(row(), keys[0]);
        characters(row(), keys[1]);
        LinearLayout last = row();
        text(last, more ? "?123" : "=\\<", 1.5f, narrow() ? 12 : 14, Style.SPECIAL,
                () -> page(more ? Page.SYMBOLS : Page.MORE))
                .setContentDescription(getContext().getString(more ? R.string.symbols : R.string.more_symbols));
        characters(last, keys[2]);
        delete(last, 1.5f);
        bottom();
    }

    private String alphabetLabel() {
        return language == InputLanguage.EN ? "ABC" : "АБВ";
    }

    private void toggle(LinearLayout row) {
        boolean abc = page == Page.ABC;
        TextView key = text(row, abc ? "?123" : alphabetLabel(), 1.5f, narrow() ? 13
                : grid.font() >= 25 ? 18 : 15, Style.TOGGLE, () -> page(abc ? Page.SYMBOLS : Page.ABC));
        key.setContentDescription(getContext().getString(abc ? R.string.symbols : R.string.letters));
        Ui.bold(key);
    }

    private TextView punctuation(LinearLayout row, String value) {
        return text(row, value, 1, grid.font() >= 25 ? 21 : 18, Style.SPECIAL, () -> write(value));
    }

    private static final class SpaceRow extends LinearLayout {
        private final int[] widths = new int[6];

        SpaceRow(Context context) {
            super(context);
            setBaselineAligned(false);
            setMotionEventSplittingEnabled(true);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            KeyboardSize.bottomWidths(MeasureSpec.getSize(widthSpec), widths);
            for (int i = 0; i < getChildCount(); i++) {
                LayoutParams params = (LayoutParams) getChildAt(i).getLayoutParams();
                params.width = widths[i];
                params.weight = 0;
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void bottom() {
        LinearLayout row = new SpaceRow(getContext());
        addView(row, new LayoutParams(-1, bottomHeight));
        toggle(row);
        boolean abc = page == Page.ABC;
        String mark = page == Page.MORE ? "<" : !abc ? "," : field.email() ? "@" : field.url() ? "/" : ",";
        TextView left = punctuation(row, mark);
        if (abc && mark.equals(",") && !field.pad() && !field.sensitive()) {
            comma = left;
            left.setOnLongClickListener(v -> {
                page(Page.EMOJI);
                return true;
            });
            left.setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_LONG_CLICK, getContext().getString(R.string.emoji)));
                }
            });
        } else if (page != Page.MORE) alternatives(left, ",!?;:—…".replace(mark, ""));
        if (abc) {
            ImageButton globe = icon(row, R.drawable.ic_globe, R.string.layout, 1, Style.PLAIN, () -> {});
            globe.setOnClickListener(v -> {
                haptic(v);
                if (actions != null) actions.changeLanguage(v, false);
            });
            globe.setOnLongClickListener(this::picker);
        } else {
            icon(row, R.drawable.ic_numpad, R.string.number_pad, 1, Style.PLAIN, () -> page(Page.PAD));
        }
        TextView space = text(row, language.label, 4, compact() ? 12 : 13, Style.SPACE, () -> write(" "));
        space.setContentDescription(getContext().getString(R.string.space) + " · " + language.label);
        space.setOnLongClickListener(this::picker);
        gestures.space(space);
        TextView dot = punctuation(row, page == Page.MORE ? ">" : ".");
        if (abc && (field.url() || field.email())) {
            alternatives(dot, ".com", ".ru", ".net", ".org", ".ua");
        } else if (page != Page.MORE) alternatives(dot, PopupLayout.Keys.punctuation());
        enter(row, 1.5f);
    }

    // Calculator page reached from symbols. Numeric editors have their own restricted keyboard.
    private void pad() {
        int height = letterHeight + letterTop;
        LinearLayout top = addRow(this, height);
        LinearLayout operators = Ui.column(getContext());
        LinearLayout numbers = Ui.column(getContext());
        top.addView(operators, new LayoutParams(0, -1, 15));
        top.addView(numbers, new LayoutParams(0, -1, 85));
        for (int i = 0; i < 4; i++) {
            LinearLayout row = addRow(operators, KeyboardSize.share(height, i, 4));
            String value = "+-*/".substring(i, i + 1);
            TextView key = text(row, value, 1, compact() ? 15 : 18, Style.SPECIAL, () -> write(value));
            alternatives(key, symbolVariants(value));
        }
        for (int i = 0; i < 3; i++) {
            LinearLayout row = addRow(numbers, KeyboardSize.share(height, i, 3));
            characters(row, "123456789".substring(i * 3, i * 3 + 3));
            float side = 4.5f / 7;
            if (i == 0) text(row, "%", side, 21, Style.SPECIAL, () -> write("%"));
            else if (i == 1) text(row, "␣", side, 20, Style.SPECIAL, () -> write(" "))
                    .setContentDescription(getContext().getString(R.string.space));
            else delete(row, side);
        }
        LinearLayout bottom = addRow(this, bottomHeight);
        toggle(bottom);
        punctuation(bottom, ",");
        text(bottom, "!?#", 4f / 3, 15, Style.PLAIN, () -> page(Page.SYMBOLS))
                .setContentDescription(getContext().getString(R.string.symbols));
        character(bottom, "0", 7f / 3);
        character(bottom, "=", 4f / 3);
        punctuation(bottom, ".");
        enter(bottom, 1.5f);
    }

    private boolean picker(View v) {
        if (actions == null) return false;
        actions.changeLanguage(v, true);
        return true;
    }

    private void number() {
        int kind = field.type() & InputType.TYPE_MASK_CLASS;
        boolean phone = kind == InputType.TYPE_CLASS_PHONE;
        boolean date = kind == InputType.TYPE_CLASS_DATETIME;
        boolean signed = (field.type() & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0;
        boolean decimal = (field.type() & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0;
        LinearLayout first = row();
        characters(first, "123");
        delete(first, 1);
        LinearLayout second = row();
        characters(second, "456");
        if (phone || date || signed) character(second, phone ? "+" : "-", 1);
        else arrow(second, "←", R.string.cursor_left, KeyEvent.KEYCODE_DPAD_LEFT);
        LinearLayout third = row();
        characters(third, "789");
        if (phone || date || decimal) character(third, phone ? "*" : date ? ":" : ",", 1);
        else arrow(third, "→", R.string.cursor_right, KeyEvent.KEYCODE_DPAD_RIGHT);
        LinearLayout last = row();
        if (phone || date || decimal) character(last, phone ? "#" : date ? "/" : ".", 1);
        else last.addView(new View(getContext()), new LayoutParams(0, -1, 1));
        character(last, "0", 1);
        if (phone || date) character(last, phone ? "," : ".", 1);
        else last.addView(new View(getContext()), new LayoutParams(0, -1, 1));
        enter(last, 1);
    }

    private void emoji() {
        LinearLayout categories = row();
        for (int i = 0; i < EMOJI.length; i++) {
            int index = i;
            text(categories, EMOJI[i].split(" ")[0], 1, 20,
                    i == emojiCategory ? Style.ACCENT : Style.SPECIAL, () -> {
                        emojiCategory = index;
                        page(Page.EMOJI);
                    });
        }
        String[] glyphs = EMOJI[emojiCategory].split(" ");
        Paint font = new Paint();
        for (int i = 0; i < glyphs.length; i += 8) {
            LinearLayout row = row();
            for (int j = i; j < i + 8; j++) {
                String[] choice = glyphs[j].split("/");
                String glyph = choice.length == 1 || font.hasGlyph(choice[0]) ? choice[0] : choice[1];
                character(row, glyph, 1);
            }
        }
        LinearLayout last = row();
        text(last, alphabetLabel(), 1.5f, 14, Style.SPECIAL, () -> page(Page.ABC));
        text(last, language.label, 4, 13, Style.SPACE, () -> write(" "));
        delete(last, 1.5f);
        enter(last, 1.5f);
    }

    private void editing() {
        LinearLayout edit = row();
        command(edit, R.drawable.ic_select_all, android.R.string.selectAll, android.R.id.selectAll);
        if (!field.sensitive()) {
            command(edit, R.drawable.ic_cut, android.R.string.cut, android.R.id.cut);
            command(edit, R.drawable.ic_copy, android.R.string.copy, android.R.id.copy);
        }
        command(edit, R.drawable.ic_paste, android.R.string.paste, android.R.id.paste);
        LinearLayout top = row();
        command(top, R.drawable.ic_undo, R.string.undo, android.R.id.undo);
        arrow(top, "↑", R.string.cursor_up, KeyEvent.KEYCODE_DPAD_UP);
        command(top, R.drawable.ic_redo, R.string.redo, android.R.id.redo);
        LinearLayout arrows = row();
        arrow(arrows, "⇤", R.string.line_start, KeyEvent.KEYCODE_MOVE_HOME);
        arrow(arrows, "←", R.string.cursor_left, KeyEvent.KEYCODE_DPAD_LEFT);
        arrow(arrows, "↓", R.string.cursor_down, KeyEvent.KEYCODE_DPAD_DOWN);
        arrow(arrows, "→", R.string.cursor_right, KeyEvent.KEYCODE_DPAD_RIGHT);
        arrow(arrows, "⇥", R.string.line_end, KeyEvent.KEYCODE_MOVE_END);
        LinearLayout last = row();
        icon(last, R.drawable.ic_keyboard, R.string.back, 1, Style.SPECIAL, () -> page(regular()));
        delete(last, 1);
        enter(last, 1);
    }

    private void command(LinearLayout row, int icon, int title, int id) {
        icon(row, icon, title, 1, Style.PLAIN, () -> actions.edit(id));
    }

    private void arrow(LinearLayout row, String arrow, int label, int code) {
        text(row, arrow, 1, 22, Style.PLAIN, () -> actions.move(code))
                .setContentDescription(getContext().getString(label));
    }

    private void delete(LinearLayout row, float weight) {
        ImageButton key = icon(row, R.drawable.ic_backspace, R.string.backspace, weight, Style.SPECIAL, () -> {});
        repeat = new RepeatingBackspace(key, this::holdDelay, () -> {
            if (actions != null) actions.delete();
        });
    }

    private void enter(LinearLayout row, float weight) {
        int image = R.drawable.ic_enter;
        int label = R.string.enter;
        switch (field.action()) {
            case EditorInfo.IME_ACTION_SEARCH -> { image = R.drawable.ic_search; label = R.string.enter_search; }
            case EditorInfo.IME_ACTION_SEND -> { image = R.drawable.ic_send; label = R.string.enter_send; }
            case EditorInfo.IME_ACTION_GO -> { image = R.drawable.ic_go; label = R.string.enter_go; }
            case EditorInfo.IME_ACTION_NEXT -> { image = R.drawable.ic_next; label = R.string.enter_next; }
            case EditorInfo.IME_ACTION_PREVIOUS -> { image = R.drawable.ic_previous; label = R.string.enter_previous; }
            case EditorInfo.IME_ACTION_DONE -> { image = R.drawable.ic_done; label = R.string.enter_done; }
        }
        icon(row, image, label, weight, Style.ACCENT, () -> actions.enter());
    }

    void paint(KeyboardTheme.Palette colors, boolean borders) {
        this.colors = colors;
        this.borders = borders;
        if (size != KeyboardTheme.size(getContext())) rebuild();
        else applyColors();
    }

    private void applyColors() {
        stroke.setColor(colors.accent());
        stroke.setAlpha(195);
        hintPaint.setColor(borders ? colors.onKey() : colors.ink());
        hintPaint.setAlpha(205);
        for (Face face : faces) style(face.view(), face.style());
    }

    private void style(View view, Style style) {
        int color = switch (style) {
            case PLAIN -> borders ? colors.key() : Color.TRANSPARENT;
            case SPECIAL -> borders ? KeyboardTheme.blend(colors.key(), colors.accent(), 13) : Color.TRANSPARENT;
            case TOGGLE -> borders ? KeyboardTheme.blend(colors.key(), colors.accent(), 13) : colors.key();
            case SPACE -> colors.key();
            case ACCENT -> colors.enter();
        };
        int ink = color == Color.TRANSPARENT
                ? KeyboardTheme.blend(colors.background(), colors.ink(), style == Style.PLAIN ? 89 : 80)
                : KeyboardTheme.contrast(color);
        if (color != Color.TRANSPARENT && style != Style.ACCENT) {
            ink = KeyboardTheme.blend(color, ink, style == Style.PLAIN ? 89 : style == Style.SPACE ? 82 : 73);
        }
        if (view == comma) smiley.setTint(ink);
        if (view instanceof TextView text) text.setTextColor(ink);
        if (view instanceof ImageButton icon) icon.setImageTintList(ColorStateList.valueOf(ink));
        View row = (View) view.getParent();
        boolean bottom = row == getChildAt(getChildCount() - 1);
        boolean auto = size == KeyboardSize.AUTO;
        int gap = Ui.dp(getContext(), auto && grid.font() >= 25 && (bottom || page != Page.ABC
                || language == InputLanguage.EN) ? 3 : 2);
        int vertical = bottom ? grid.bottomGap() : grid.gap();
        if (bottom && !borders && auto && !compact()) vertical += 5;
        if (!bottom && page == Page.PAD) vertical = compact() ? 2 : 5;
        if (!bottom && page == Page.ABC && letterTop > 0 && row == getChildAt(0)) vertical = 8;
        int top = auto ? 0 : Ui.dp(getContext(), vertical / 2);
        int under = Ui.dp(getContext(), vertical) - top;
        int left = 0, right = 0;
        if (page == Page.ABC && language == InputLanguage.EN && view instanceof TextView) {
            int margin = (getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels) / 20;
            if (row == getChildAt(letterTop > 0 ? 2 : 1)) {
                LinearLayout middle = (LinearLayout) row;
                if (middle.getChildAt(0) == view) left = margin;
                if (middle.getChildAt(middle.getChildCount() - 1) == view) right = margin;
            }
        }
        int radius = style == Style.ACCENT || style == Style.TOGGLE || (!borders && style == Style.SPACE) ? 32 : 7;
        view.setBackground(new InsetDrawable(Ui.ripple(getContext(), color, ink, radius, 0),
                left + gap, top, right + gap, under));
        if (view instanceof ImageButton) {
            int glyph = Ui.dp(getContext(), narrow() ? 19 : 24);
            int pad = Math.max(0, (row.getLayoutParams().height - top - under - glyph) / 2);
            view.setPadding(gap, top + pad, gap, under + pad);
        } else {
            view.setPadding(left, top, right, under);
        }
    }

    void dragSpace(int direction) {
        if (actions != null) actions.move(direction > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
    }

    void drawTrace(float[] points, int size) {
        trail.rewind();
        if (size > 0) {
            trail.moveTo(points[0], points[1]);
            for (int i = 2; i < size; i += 2) trail.lineTo(points[i], points[i + 1]);
        }
        invalidate();
    }

    boolean finishTrace(float[] points) {
        if (actions == null) return false;
        for (int i = 0; i < points.length; i += 2) {
            points[i] *= (float) language.rows[0].length() / getWidth();
            points[i + 1] = (points[i + 1] - letterTop) * 3 / letterHeight;
        }
        return actions.glide(points, layout, upper, locked);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        boolean handled = super.dispatchTouchEvent(event);
        // A callback may replace an entire row. Wait for ViewGroup to release its touch target.
        gestures.dispatchTap();
        return handled;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int right = Ui.dp(getContext(), 4);
        int baseline = Ui.dp(getContext(), grid.font() >= 25 ? 13 : 11);
        for (Hint hint : hints) {
            TextView key = hint.key();
            canvas.drawText(hint.value(), key.getRight() - key.getPaddingRight() - right,
                    ((View) key.getParent()).getTop() + baseline, hintPaint);
        }
        if (comma != null) {
            int x = comma.getLeft() + comma.getWidth() / 2;
            int y = ((View) comma.getParent()).getTop() + comma.getPaddingTop()
                    + (comma.getHeight() - comma.getPaddingTop() - comma.getPaddingBottom()) * 3 / 10;
            int radius = Ui.dp(getContext(), compact() ? 5 : 6);
            smiley.setBounds(x - radius, y - radius, x + radius, y + radius);
            smiley.draw(canvas);
        }
        canvas.drawPath(trail, stroke);
    }
}
