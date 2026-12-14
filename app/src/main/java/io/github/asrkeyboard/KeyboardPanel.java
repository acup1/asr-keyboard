package io.github.asrkeyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Shares the toolbar, full keyboard and compact voice controls with the theme preview. */
final class KeyboardPanel extends LinearLayout {
    static final int MINI_WIDTH_DP = 168;

    final Button model;
    final Button language;
    final ImageButton settings;
    final ImageButton tools;
    final ImageButton discard;
    final ImageButton mic;
    final ImageButton floatToggle;
    final ImageButton grip;
    final TypingBoard board;
    private final TextView status;
    private final LinearLayout toolbar;
    private final LinearLayout suggestions;
    private final List<TextView> candidates = new ArrayList<>();
    private boolean floating;
    private boolean dictating;
    private boolean hasChoices;
    private boolean privateField;
    private int barInset;
    private KeyboardSize size;

    KeyboardPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        toolbar = Ui.row(context);
        toolbar.setGravity(Gravity.CENTER);
        grip = icon(R.drawable.ic_grip, R.string.drag_keyboard);
        discard = icon(R.drawable.ic_close, R.string.cancel_dictation);
        tools = icon(R.drawable.ic_tools, R.string.tools);
        model = selector(R.string.select_model);
        language = selector(R.string.select_language);
        suggestions = Ui.row(context);
        toolbar.addView(suggestions, new LayoutParams(0, -1, 1));
        for (int i = 0; i < 3; i++) {
            TextView word = Ui.text(context, 16, R.color.ink);
            word.setGravity(Gravity.CENTER);
            word.setMaxLines(1);
            word.setEllipsize(TextUtils.TruncateAt.END);
            word.setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
            suggestions.addView(word, new LayoutParams(0, -1, 1));
            candidates.add(word);
        }
        status = Ui.text(context, 13, R.color.ink);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(2);
        settings = icon(R.drawable.ic_settings, R.string.keyboard_settings);
        mic = icon(R.drawable.ic_mic, R.string.start_recording);
        floatToggle = icon(R.drawable.ic_float, R.string.float_keyboard);
        board = new TypingBoard(context);
        setFloating(false);
    }

    private ImageButton icon(int drawable, int label) {
        ImageButton button = Ui.icon(getContext(), drawable, label);
        button.setMinimumHeight(0);
        button.setMinimumWidth(0);
        toolbar.addView(button);
        return button;
    }

    private Button selector(int label) {
        Button button = Ui.button(getContext(), label);
        // SingleLine enables horizontal scrolling, so auto-size would ignore the available width.
        button.setMaxLines(1);
        button.setLetterSpacing(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
        button.setGravity(Gravity.CENTER);
        button.setPadding(Ui.dp(getContext(), 1), 0, Ui.dp(getContext(), 1), 0);
        toolbar.addView(button, new LayoutParams(0, -1, 1));
        return button;
    }

    void setFloating(boolean value) {
        if (value == floating && toolbar.getParent() == this) return;
        floating = value;
        removeAllViews();
        toolbar.removeView(status);
        toolbar.removeView(floatToggle);
        if (value) {
            addView(status, new LayoutParams(-1, -2));
            toolbar.addView(floatToggle);
        } else {
            toolbar.addView(status, toolbar.indexOfChild(settings), new LayoutParams(0, -1, 1));
            toolbar.addView(floatToggle, toolbar.indexOfChild(settings));
        }
        addView(toolbar, new LayoutParams(-1, -2));
        if (!value) addView(board, new LayoutParams(-1, -2));
        Ui.icon(floatToggle, value ? R.drawable.ic_dock : R.drawable.ic_float,
                value ? R.string.dock_keyboard : R.string.float_keyboard);
        resize();
        visibility();
    }

    void resize() {
        size = KeyboardTheme.size(getContext());
        boolean auto = size == KeyboardSize.AUTO && !floating;
        int height = Ui.dp(getContext(), floating ? 38 : board.compact() ? (auto ? 41 : 36)
                : auto ? (board.narrow() ? 38 : 44) : 40);
        int iconWidth = Ui.dp(getContext(), board.narrow() ? 36 : 40);
        int glyph = Ui.dp(getContext(), floating ? 22 : 19);
        toolbar.getLayoutParams().height = height;
        ((LayoutParams) toolbar.getLayoutParams()).bottomMargin =
                auto ? Ui.dp(getContext(), board.compact() ? 2 : 8) : 0;
        for (ImageButton button : new ImageButton[]{tools, grip, discard, settings, mic, floatToggle}) {
            int width = button == mic || floating ? height : iconWidth;
            int horizontal = (width - glyph) / 2;
            int vertical = (height - glyph) / 2;
            button.setPadding(horizontal, vertical, horizontal, vertical);
            button.setLayoutParams(new LayoutParams(floating ? 0 : width, height, floating ? 1 : 0));
        }
        updatePadding();
    }

    private void visibility() {
        boolean idle = !floating && !dictating;
        boolean choices = idle && hasChoices && !privateField;
        boolean normal = idle && !choices && status.getText().length() == 0;
        grip.setVisibility(floating ? VISIBLE : GONE);
        discard.setVisibility(dictating ? VISIBLE : GONE);
        tools.setVisibility(idle ? VISIBLE : GONE);
        suggestions.setVisibility(choices ? VISIBLE : GONE);
        status.setVisibility(status.getText().length() > 0 && !choices ? VISIBLE : GONE);
        model.setVisibility(normal ? VISIBLE : GONE);
        language.setVisibility(normal && language.getText().length() > 0 ? VISIBLE : GONE);
        settings.setVisibility(idle && !choices ? VISIBLE : GONE);
        floatToggle.setVisibility(floating || (!choices && !privateField) ? VISIBLE : GONE);
        mic.setVisibility(privateField ? GONE : VISIBLE);
    }

    void setPrivateField(boolean value) {
        privateField = value;
        visibility();
    }

    void setChoices(List<String> words, Consumer<String> choose) {
        hasChoices = !words.isEmpty();
        for (int i = 0; i < candidates.size(); i++) {
            TextView key = candidates.get(i);
            String word = i < words.size() ? words.get(i) : "";
            key.setText(word);
            key.setVisibility(word.isEmpty() ? GONE : VISIBLE);
            key.setOnClickListener(word.isEmpty() ? null : v -> choose.accept(word));
        }
        visibility();
    }

    void setBarInset(int extra) {
        if (barInset == extra) return;
        barInset = extra;
        updatePadding();
    }

    private void updatePadding() {
        int side = Ui.dp(getContext(), floating ? 4 : board.compact() ? 0 : 2);
        int top = Ui.dp(getContext(), floating ? 4 : board.compact() ? 0 : 2);
        int bottom = Ui.dp(getContext(), floating ? 4 : size == KeyboardSize.AUTO ? 0 : 2);
        setPadding(side, top, side, bottom + barInset);
    }

    void setStatus(CharSequence text) {
        status.setText(text);
        visibility();
    }

    void paint(KeyboardTheme.Palette colors, boolean borders, boolean recording, Bitmap wallpaper,
               int miniOpacity, boolean preview) {
        dictating = recording;
        if (size != KeyboardTheme.size(getContext())) resize();
        int radius = Ui.dp(getContext(), floating ? 16 : preview ? 15 : 0);
        int alpha = floating ? Math.round(miniOpacity * 2.55f) : 255;
        setBackground(new KeyboardSurface(colors.background(), wallpaper, radius, alpha, floating));
        int key = floating ? colors.key() : Color.TRANSPARENT;
        int ink = floating ? colors.onKey() : wallpaper == null ? colors.muted() : colors.ink();
        int inset = Ui.dp(getContext(), 3);
        status.setTextColor(ink);
        status.setBackground(Ui.shape(getContext(), key, 10, 0));
        for (Button button : new Button[]{model, language}) {
            button.setTextColor(ink);
            button.setBackground(new InsetDrawable(Ui.ripple(getContext(), key, ink, 16, 0), inset));
        }
        for (TextView button : candidates) {
            button.setTextColor(wallpaper == null ? colors.ink() : ink);
            button.setBackground(new InsetDrawable(Ui.ripple(getContext(), key, ink, 16, 0), inset));
        }
        for (ImageButton button : new ImageButton[]{settings, tools, grip, discard, floatToggle, mic}) {
            int color = floating ? (colors.key() & 0x00ffffff) | (Math.max(168, alpha) << 24) : key;
            if (button == mic) color = recording ? colors.recording() : colors.accent();
            int tint = button == mic ? KeyboardTheme.contrast(color) : ink;
            Ui.iconStyle(button, color, tint, 24, 0);
            int margin = button == mic ? Ui.dp(getContext(), 4) : inset;
            button.setBackground(new InsetDrawable(button.getBackground(), floating ? 0 : margin));
        }
        board.paint(colors, borders);
        visibility();
    }
}
