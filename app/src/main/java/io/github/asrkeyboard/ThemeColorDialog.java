package io.github.asrkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

final class ThemeColorDialog {
    private final Activity activity;
    private final KeyboardTheme.ColorSlot slot;
    private final Runnable changed;
    private final SeekBar[] rgb = new SeekBar[3];
    private final TextView[] numbers = new TextView[3];
    private final EditText hex;
    private final View sample;
    private boolean updating;

    static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xffffff);
    }

    ThemeColorDialog(Activity activity, KeyboardTheme.ColorSlot slot, Runnable changed) {
        this.activity = activity;
        this.slot = slot;
        this.changed = changed;
        hex = new EditText(activity);
        sample = new View(activity);
    }

    void show() {
        LinearLayout content = Ui.column(activity);
        int pad = Ui.dp(activity, 20);
        content.setPadding(pad, Ui.dp(activity, 12), pad, 0);
        content.addView(sample, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 38)));
        hex.setHint(R.string.theme_hex);
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        content.addView(hex);

        int[] labels = {R.string.theme_red, R.string.theme_green, R.string.theme_blue};
        for (int i = 0; i < rgb.length; i++) {
            int channel = i;
            LinearLayout row = Ui.row(activity);
            TextView label = Ui.text(activity, 13, R.color.ink);
            label.setText(labels[i]);
            row.addView(label, new LinearLayout.LayoutParams(Ui.dp(activity, 76), -2));
            SeekBar slider = new SeekBar(activity);
            slider.setMax(255);
            slider.setContentDescription(activity.getString(labels[i]));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
                    numbers[channel].setText(String.format(Locale.getDefault(), "%d", value));
                    if (fromUser && !updating) setColor(Color.rgb(rgb[0].getProgress(),
                            rgb[1].getProgress(), rgb[2].getProgress()), true);
                }
                @Override public void onStartTrackingTouch(SeekBar view) {}
                @Override public void onStopTrackingTouch(SeekBar view) {}
            });
            row.addView(slider, new LinearLayout.LayoutParams(0, Ui.dp(activity, 48), 1));
            numbers[i] = Ui.text(activity, 13, R.color.ink);
            row.addView(numbers[i], new LinearLayout.LayoutParams(Ui.dp(activity, 32), -2));
            content.addView(row);
            rgb[i] = slider;
        }

        LinearLayout colors = Ui.row(activity);
        for (int color : new int[]{0xff000000, 0xffffffff, 0xff55d6a9, 0xff6faaff, 0xffd5a5ff}) {
            View button = new View(activity);
            button.setContentDescription(hex(color));
            button.setBackground(Ui.ripple(activity, color, KeyboardTheme.contrast(color), 9, 0xffa4acac));
            button.setOnClickListener(v -> setColor(color, true));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Ui.dp(activity, 36), 1);
            params.setMarginEnd(Ui.dp(activity, 6));
            colors.addView(button, params);
        }
        content.addView(colors);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(slot.label)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.theme_reset_color, (d, which) -> {
                    KeyboardTheme.resetColor(activity, slot);
                    changed.run();
                })
                .setPositiveButton(R.string.theme_apply, (d, which) -> {
                    KeyboardTheme.setColor(activity, slot, readHex());
                    changed.run();
                }).create();
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void afterTextChanged(Editable text) {
                if (updating) return;
                Integer color = readHex();
                if (color != null) setColor(color, false);
                var apply = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (apply != null) apply.setEnabled(color != null);
            }
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        });
        setColor(slot.read(KeyboardTheme.current(activity)), true);
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
    }

    private void setColor(int color, boolean writeHex) {
        updating = true;
        rgb[0].setProgress(Color.red(color));
        rgb[1].setProgress(Color.green(color));
        rgb[2].setProgress(Color.blue(color));
        for (int i = 0; i < rgb.length; i++) {
            numbers[i].setText(String.format(Locale.getDefault(), "%d", rgb[i].getProgress()));
        }
        sample.setBackground(Ui.shape(activity, color, 12, 0xffa4acac));
        if (writeHex) hex.setText(hex(color));
        updating = false;
    }

    private Integer readHex() {
        String value = hex.getText().toString().trim();
        if (value.startsWith("#")) value = value.substring(1);
        if (!value.matches("[0-9a-fA-F]{6}")) return null;
        return 0xff000000 | Integer.parseInt(value, 16);
    }
}
