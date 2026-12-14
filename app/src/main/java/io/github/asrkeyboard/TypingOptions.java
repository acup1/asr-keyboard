package io.github.asrkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class TypingOptions {
    private static final String HOLD_DELAY = "hold_delay";
    private static final int MIN_DELAY = 100;
    private static final int MAX_DELAY = 1000;
    private static final int STEP = 25;

    enum Option {
        SYNC(R.string.sync_language, true),
        DIGITS(R.string.digit_row, false),
        SYMBOL_HINTS(R.string.symbol_hints, false),
        CAPITALS(R.string.auto_caps, true),
        DOUBLE_SPACE(R.string.double_space, true),
        HAPTICS(R.string.haptic, true),
        GLIDE(R.string.glide, true),
        SUGGEST(R.string.suggest, true),
        CORRECT(R.string.autocorrect, true);

        final int label;
        final boolean initial;

        Option(int label, boolean initial) {
            this.label = label;
            this.initial = initial;
        }
    }

    private final Context context;
    private final SharedPreferences preferences;

    TypingOptions(Context context) {
        this.context = context.getApplicationContext();
        preferences = context.getSharedPreferences("typing", Context.MODE_PRIVATE);
    }

    SharedPreferences keys(InputLanguage language) {
        return context.getSharedPreferences("keys_" + language.code, Context.MODE_PRIVATE);
    }

    LetterLayout layout(InputLanguage language) {
        return new LetterLayout(language, enabled(Option.DIGITS), enabled(Option.SYMBOL_HINTS),
                keys(language).getAll());
    }

    boolean enabled(Option option) {
        return preferences.getBoolean(option.name(), option.initial);
    }

    int holdDelay() {
        return Math.max(MIN_DELAY, Math.min(MAX_DELAY, preferences.getInt(HOLD_DELAY, 300)));
    }

    private void addHoldDelay(LinearLayout items) {
        Context context = items.getContext();
        TextView label = Ui.text(context, 16, R.color.ink);
        label.setText(context.getString(R.string.hold_delay_ms, holdDelay()));
        label.setPadding(0, Ui.dp(context, 8), 0, 0);
        items.addView(label);
        SeekBar slider = new SeekBar(context);
        slider.setContentDescription(context.getString(R.string.hold_delay));
        slider.setMax((MAX_DELAY - MIN_DELAY) / STEP);
        slider.setProgress((holdDelay() - MIN_DELAY) / STEP);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                int delay = MIN_DELAY + value * STEP;
                label.setText(context.getString(R.string.hold_delay_ms, delay));
                if (fromUser) preferences.edit().putInt(HOLD_DELAY, delay).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        items.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(context, 46)));
    }

    List<InputLanguage> languages() {
        List<InputLanguage> result = new ArrayList<>();
        for (InputLanguage lang : InputLanguage.values()) {
            if (preferences.getBoolean(lang.code, lang != InputLanguage.UK)) result.add(lang);
        }
        if (result.isEmpty()) result.add(InputLanguage.RU);
        return result;
    }

    InputLanguage current() {
        List<InputLanguage> languages = languages();
        InputLanguage selected = InputLanguage.from(preferences.getString("layout", ""));
        return languages.contains(selected) ? selected : languages.get(0);
    }

    void select(InputLanguage language) {
        preferences.edit().putString("layout", language.code).apply();
    }

    void syncVoice(Context context, InputLanguage language) {
        if (!enabled(Option.SYNC)) return;
        ModelStore store = ModelStore.get(context);
        ModelStore.Model model = store.selected();
        if (model != null && model.languages().contains(language.code)
                && !store.language(model).isEmpty()) store.selectLanguage(model, language.code);
    }

    void show(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout items = Ui.column(activity);
        int pad = Ui.dp(activity, 18);
        items.setPadding(pad, pad, pad, pad);
        scroll.addView(items);
        for (InputLanguage lang : InputLanguage.values()) {
            CheckBox box = check(items, lang.label, languages().contains(lang));
            box.setOnCheckedChangeListener((view, checked) -> {
                if (!checked && languages().size() == 1) view.setChecked(true);
                else {
                    InputLanguage previous = current();
                    preferences.edit().putBoolean(lang.code, checked).apply();
                    if (current() != previous) syncVoice(activity, current());
                }
            });
        }
        Button edit = Ui.button(activity, R.string.edit_layout);
        Ui.tint(edit, R.color.primary, R.color.on_primary);
        edit.setOnClickListener(v -> activity.startActivity(new Intent(activity, LayoutActivity.class)));
        items.addView(edit);
        addHoldDelay(items);
        for (Option option : Option.values()) {
            CheckBox box = check(items, activity.getString(option.label), enabled(option));
            box.setOnCheckedChangeListener((view, checked) -> {
                preferences.edit().putBoolean(option.name(), checked).apply();
                if (option == Option.SYNC && checked) syncVoice(activity, current());
            });
        }
        new AlertDialog.Builder(activity).setTitle(R.string.typing_settings).setView(scroll)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private CheckBox check(LinearLayout parent, String label, boolean checked) {
        CheckBox box = new CheckBox(parent.getContext());
        box.setText(label);
        box.setChecked(checked);
        box.setMinHeight(Ui.dp(parent.getContext(), 48));
        parent.addView(box);
        return box;
    }
}
