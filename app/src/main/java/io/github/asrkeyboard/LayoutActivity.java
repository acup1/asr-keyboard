package io.github.asrkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class LayoutActivity extends Activity {
    private enum Swap { NONE, SIGNS, LETTERS }

    private TypingOptions options;
    private LinearLayout content;
    private InputLanguage language;
    private LetterLayout layout;
    private char selected;
    private Swap swap = Swap.NONE;
    private EditText editing;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        options = new TypingOptions(this);
        language = state == null ? options.current() : InputLanguage.from(state.getString("lang"));
        selected = state == null ? initial() : state.getChar("key");
        if (state != null) swap = Swap.valueOf(state.getString("swap"));

        ScrollView scroll = new ScrollView(this);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        content = Ui.column(this);
        content.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        content.setPadding(dp(12), dp(10), dp(12), dp(20));
        scroll.addView(content);
        setContentView(scroll);
        render();
        if (state != null && state.containsKey("edit")) edit(state.getString("edit"));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("lang", language.code);
        state.putChar("key", selected);
        state.putString("swap", swap.name());
        if (editing != null) state.putString("edit", editing.getText().toString());
    }

    private int dp(int value) { return Ui.dp(this, value); }

    private char initial() { return language == InputLanguage.EN ? 'e' : 'е'; }

    private SharedPreferences keys() { return options.keys(language); }

    private void add(View child, int margin) {
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(margin);
        content.addView(child, params);
    }

    private void equal(LinearLayout row, View child) {
        var params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() != 0) params.leftMargin = dp(6);
        row.addView(child, params);
    }

    private void render() {
        layout = options.layout(language);
        content.removeAllViews();
        LinearLayout header = Ui.row(this);
        ImageButton back = Ui.icon(this, R.drawable.ic_back, R.string.back);
        Ui.iconStyle(back, getColor(R.color.background), getColor(R.color.ink), 24, 0);
        back.setOnClickListener(v -> finish());
        header.addView(back, dp(48), dp(48));
        TextView title = Ui.text(this, 24, R.color.ink);
        title.setText(R.string.layout_title);
        Ui.bold(title);
        header.addView(title);
        add(header, 0);

        LinearLayout languages = Ui.row(this);
        for (InputLanguage lang : InputLanguage.values()) {
            Button button = Ui.button(this, R.string.layout_title);
            button.setText(lang.label);
            button.setPadding(dp(3), 0, dp(3), 0);
            button.setMaxLines(1);
            button.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, TypedValue.COMPLEX_UNIT_SP);
            button.setSelected(lang == language);
            if (button.isSelected()) Ui.tint(button, R.color.primary, R.color.on_primary);
            button.setOnClickListener(v -> {
                if (language != lang) {
                    language = lang;
                    selected = initial();
                    swap = Swap.NONE;
                    render();
                }
            });
            equal(languages, button);
        }
        add(languages, 10);

        String letter = String.valueOf(Character.toUpperCase(selected));
        TextView prompt = Ui.text(this, 16, R.color.ink);
        Ui.bold(prompt);
        prompt.setText(switch (swap) {
            case NONE -> getString(R.string.layout_choose);
            case LETTERS -> getString(R.string.layout_pick_letter, letter);
            case SIGNS -> getString(R.string.layout_pick_signs, letter);
        });
        prompt.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(prompt, 22);
        for (int r = 0; r < language.rows.length; r++) {
            LinearLayout row = Ui.row(this);
            float margin = language.sideWeight(r, true);
            if (margin > 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 0, margin));
            for (char key : layout.row(r).toCharArray()) {
                var params = new LinearLayout.LayoutParams(0, dp(54), 1);
                params.leftMargin = params.rightMargin = dp(1);
                row.addView(keyButton(key), params);
            }
            if (margin > 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 0, margin));
            add(row, r == 0 ? 10 : 4);
        }
        if (swap != Swap.NONE) {
            Button cancel = Ui.button(this, R.string.cancel);
            cancel.setOnClickListener(v -> { swap = Swap.NONE; render(); });
            add(cancel, 16);
            return;
        }

        add(holdCard(letter), 16);
        LinearLayout actions = Ui.row(this);
        Button signs = Ui.button(this, R.string.layout_swap_signs);
        signs.setOnClickListener(v -> { swap = Swap.SIGNS; render(); });
        equal(actions, signs);
        Button letters = Ui.button(this, R.string.layout_swap_letters);
        letters.setOnClickListener(v -> { swap = Swap.LETTERS; render(); });
        equal(actions, letters);
        add(actions, 8);

        Button reset = Ui.button(this, R.string.layout_reset);
        Ui.tint(reset, R.color.background, R.color.primary);
        reset.setEnabled(!keys().getAll().isEmpty());
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(getString(R.string.layout_reset_confirm, language.label))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.layout_reset_ok, (dialog, which) -> {
                    keys().edit().clear().apply();
                    render();
                }).show());
        add(reset, 10);
    }

    private View keyButton(char key) {
        FrameLayout face = new FrameLayout(this);
        var hold = layout.hold(key);
        boolean active = key == selected;
        int ink = active ? R.color.on_primary : R.color.ink;
        face.setSelected(active);
        face.setBackground(Ui.ripple(this, getColor(active ? R.color.primary : R.color.surface),
                getColor(ink), 8, hold.custom() && !active ? getColor(R.color.primary) : 0));
        TextView main = Ui.text(this, 19, ink);
        main.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        main.setText(String.valueOf(Character.toUpperCase(key)));
        main.setGravity(Gravity.CENTER);
        main.setPadding(0, dp(9), 0, 0);
        main.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        face.addView(main, -1, -1);
        TextView badge = Ui.text(this, 12, active ? R.color.on_primary : R.color.primary);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        badge.setText(hold.first());
        badge.setGravity(Gravity.END);
        badge.setPadding(0, dp(2), dp(4), 0);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        face.addView(badge, -1, -2);
        face.setContentDescription(hold.first().isEmpty() ? main.getText()
                : getString(R.string.layout_key, main.getText(), hold.first()));
        face.setOnClickListener(v -> select(key));
        return face;
    }

    private void select(char next) {
        if (swap == Swap.NONE) selected = next;
        else if (selected != next) {
            var change = keys().edit();
            if (swap == Swap.LETTERS) {
                change.putString(LetterLayout.ORDER, layout.swap(selected, next));
            } else {
                change.putString(String.valueOf(selected), layout.hold(next).text());
                change.putString(String.valueOf(next), layout.hold(selected).text());
            }
            change.apply();
        }
        swap = Swap.NONE;
        render();
    }

    private View holdCard(String letter) {
        var hold = layout.hold(selected);
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.background(this, R.color.surface, 16));
        card.setPadding(dp(14), dp(6), dp(14), dp(14));
        LinearLayout header = Ui.row(this);
        TextView title = Ui.text(this, 17, R.color.ink);
        title.setText(getString(R.string.layout_hold, letter));
        Ui.bold(title);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (hold.custom()) {
            ImageButton reset = Ui.icon(this, R.drawable.ic_undo, R.string.layout_reset_key);
            reset.setOnClickListener(v -> save(null));
            header.addView(reset, dp(48), dp(48));
        }
        Button edit = Ui.button(this, R.string.layout_change);
        Ui.tint(edit, R.color.surface, R.color.primary);
        edit.setOnClickListener(v -> edit(hold.text()));
        header.addView(edit);
        card.addView(header);

        String[] labels = hold.labels();
        if (labels.length > 0) {
            LinearLayout choices = null;
            int perRow = labels.length > 5 ? (labels.length + 1) / 2 : labels.length;
            for (int i = 0; i < labels.length; i++) {
                if (i % perRow == 0) {
                    choices = Ui.row(this);
                    choices.setPadding(0, dp(4), 0, 0);
                    card.addView(choices);
                }
                String label = labels[i];
                Button sign = Ui.button(this, R.string.symbols);
                sign.setText(label);
                sign.setTextSize(20);
                sign.setPadding(0, 0, 0, 0);
                sign.setSelected(i == 0);
                Ui.tint(sign, i == 0 ? R.color.primary : R.color.background,
                        i == 0 ? R.color.on_primary : R.color.ink);
                int index = i;
                sign.setOnClickListener(v -> {
                    if (index == 0) return;
                    String[] copy = labels.clone();
                    System.arraycopy(labels, 0, copy, 1, index);
                    copy[0] = label;
                    save(String.join("", copy));
                });
                var params = new LinearLayout.LayoutParams(dp(46), dp(48));
                if (i % perRow != 0) params.leftMargin = dp(6);
                choices.addView(sign, params);
            }
        }
        TextView help = Ui.text(this, 14, R.color.muted);
        help.setText(switch (labels.length) {
            case 0 -> R.string.layout_empty;
            case 1 -> R.string.layout_single;
            default -> R.string.layout_primary;
        });
        help.setPadding(0, dp(10), 0, 0);
        card.addView(help);
        return card;
    }

    private void save(String value) {
        keys().edit().putString(String.valueOf(selected), value).apply();
        render();
    }

    private void edit(String value) {
        EditText field = new EditText(this);
        editing = field;
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setTextSize(24);
        field.setText(value);
        field.setSelectAllOnFocus(true);
        LinearLayout form = Ui.column(this);
        form.setPadding(dp(22), dp(8), dp(22), 0);
        form.addView(field);
        var dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.layout_hold, Character.toUpperCase(selected)))
                .setMessage(getString(R.string.layout_edit_hint, LetterLayout.LIMIT))
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.layout_save, null)
                .setOnDismissListener(d -> editing = null)
                .create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(v -> {
            String text = field.getText().toString();
            if (LetterLayout.split(text) == null) {
                field.setError(getString(R.string.layout_invalid, LetterLayout.LIMIT));
                return;
            }
            save(text);
            dialog.dismiss();
        });
        field.setOnEditorActionListener((view, action, event) ->
                action == EditorInfo.IME_ACTION_DONE && save.performClick());
        field.requestFocus();
    }
}
