package io.github.asrkeyboard;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.EnumMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ThemeActivity extends Activity {
    private static final int PICK_WALLPAPER = 1;
    private static final ExecutorService images = Executors.newSingleThreadExecutor();
    private final EnumMap<KeyboardTheme, View> options = new EnumMap<>(KeyboardTheme.class);
    private final EnumMap<KeyboardTheme.ColorSlot, Button> colorRows = new EnumMap<>(KeyboardTheme.ColorSlot.class);
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceChanged =
            (preferences, key) -> refresh();
    private KeyboardPanel preview;
    private Button docked;
    private Button mini;
    private Button wallpaper;
    private ImageButton removeWallpaper;
    private TextView height;
    private LinearLayout heightCard;
    private TextView opacity;
    private boolean previewMini;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        previewMini = state != null && state.getBoolean("preview_mini");
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getColor(R.color.background));
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
            getWindow().setDecorFitsSystemWindows(false);
        }

        LinearLayout content = Ui.column(this);
        int gutter = Ui.dp(this, 16);
        content.setPadding(gutter, Ui.dp(this, 12), gutter, gutter);
        scroll.addView(content);

        LinearLayout heading = Ui.row(this);
        ImageButton back = Ui.icon(this, R.drawable.ic_back, R.string.back);
        Ui.iconStyle(back, getColor(R.color.background), getColor(R.color.ink), 24, 0);
        back.setOnClickListener(v -> finish());
        heading.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView title = Ui.text(this, 24, R.color.ink);
        Ui.bold(title);
        title.setText(R.string.theme_title);
        heading.addView(title);
        add(content, heading, 0);

        LinearLayout modes = Ui.row(this);
        docked = Ui.button(this, R.string.theme_preview_keyboard);
        mini = Ui.button(this, R.string.theme_preview_mini);
        docked.setOnClickListener(v -> showMini(false));
        mini.setOnClickListener(v -> showMini(true));
        modes.addView(docked, new LinearLayout.LayoutParams(0, -2, 1));
        var miniParams = new LinearLayout.LayoutParams(0, -2, 1);
        miniParams.setMarginStart(Ui.dp(this, 6));
        modes.addView(mini, miniParams);
        add(content, modes, 10);

        FrameLayout stage = new FrameLayout(this);
        stage.setMinimumHeight(Ui.dp(this, 126));
        stage.setBackground(Ui.background(this, R.color.surface, 16));
        preview = new KeyboardPanel(this);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        preview.setClipToOutline(true);
        preview.model.setText(getString(R.string.dropdown, "en-ru-uk"));
        preview.language.setText(getString(R.string.dropdown, ModelStore.languageName("ru")));
        preview.discard.setEnabled(false);
        stage.addView(preview, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        heightCard = Ui.column(this);
        heightCard.setBackground(Ui.background(this, R.color.surface, 14));
        heightCard.setPadding(gutter, Ui.dp(this, 9), gutter, 0);
        height = Ui.text(this, 14, R.color.ink);
        heightCard.addView(height);
        SeekBar sizes = new SeekBar(this);
        sizes.setContentDescription(getString(R.string.theme_height));
        sizes.setMax(KeyboardSize.values().length - 1);
        sizes.setProgress(KeyboardTheme.size(this).ordinal());
        sizes.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
                if (fromUser) KeyboardTheme.setSize(ThemeActivity.this, KeyboardSize.values()[value]);
            }

            @Override public void onStartTrackingTouch(SeekBar view) {}
            @Override public void onStopTrackingTouch(SeekBar view) {}
        });
        heightCard.addView(sizes, new LinearLayout.LayoutParams(-1, Ui.dp(this, 46)));
        add(content, heightCard, 6);
        add(content, stage, 8);

        for (KeyboardTheme.ColorSlot slot : KeyboardTheme.ColorSlot.values()) {
            Button button = Ui.button(this, slot.label);
            button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            button.setCompoundDrawablePadding(Ui.dp(this, 10));
            button.setOnClickListener(v -> new ThemeColorDialog(this, slot, this::refresh).show());
            colorRows.put(slot, button);
            add(content, button, 5);
        }

        LinearLayout background = Ui.row(this);
        wallpaper = Ui.button(this, R.string.theme_choose_image);
        wallpaper.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        wallpaper.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_WALLPAPER));
        background.addView(wallpaper, new LinearLayout.LayoutParams(0, -2, 1));
        removeWallpaper = Ui.icon(this, R.drawable.ic_delete, R.string.theme_remove_image);
        removeWallpaper.setOnClickListener(v -> changeWallpaper(null));
        var removal = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
        removal.setMarginStart(Ui.dp(this, 6));
        background.addView(removeWallpaper, removal);
        add(content, background, 5);

        LinearLayout opacityCard = Ui.column(this);
        opacityCard.setBackground(Ui.background(this, R.color.surface, 14));
        opacityCard.setPadding(gutter, Ui.dp(this, 9), gutter, 0);
        opacity = Ui.text(this, 14, R.color.ink);
        opacityCard.addView(opacity);
        SeekBar slider = new SeekBar(this);
        slider.setMax(100);
        slider.setContentDescription(getString(R.string.theme_opacity_title));
        slider.setProgress(KeyboardTheme.miniOpacity(this));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
                if (fromUser) {
                    previewMini = true;
                    KeyboardTheme.setMiniOpacity(ThemeActivity.this, value);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar view) {}
            @Override public void onStopTrackingTouch(SeekBar view) {}
        });
        opacityCard.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 46)));
        add(content, opacityCard, 6);

        Switch borders = new Switch(this);
        borders.setText(R.string.theme_borders);
        borders.setTextSize(15);
        borders.setMinHeight(Ui.dp(this, 48));
        borders.setTextColor(getColor(R.color.ink));
        borders.setPadding(gutter, 0, gutter, 0);
        borders.setBackground(Ui.background(this, R.color.surface, 14));
        borders.setChecked(KeyboardTheme.borders(this));
        borders.setOnCheckedChangeListener((control, enabled) -> KeyboardTheme.setBorders(this, enabled));
        add(content, borders, 6);

        TextView presets = Ui.text(this, 18, R.color.ink);
        Ui.bold(presets);
        presets.setText(R.string.theme_presets);
        add(content, presets, 16);
        LinearLayout row = null;
        int position = 0;
        for (KeyboardTheme theme : KeyboardTheme.values()) {
            if (position % 2 == 0) {
                row = Ui.row(this);
                add(content, row, 8);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            if (position % 2 != 0) params.setMarginStart(Ui.dp(this, 8));
            View card = swatch(theme);
            row.addView(card, params);
            options.put(theme, card);
            position++;
        }
        if (position % 2 != 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        setContentView(scroll);
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        KeyboardTheme.preferences(this).registerOnSharedPreferenceChangeListener(preferenceChanged);
        refresh();
    }

    @Override protected void onStop() {
        KeyboardTheme.preferences(this).unregisterOnSharedPreferenceChangeListener(preferenceChanged);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("preview_mini", previewMini);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent result) {
        super.onActivityResult(requestCode, resultCode, result);
        if (requestCode == PICK_WALLPAPER && resultCode == RESULT_OK && result != null
                && result.getData() != null) {
            changeWallpaper(result.getData());
        }
    }

    private void changeWallpaper(Uri uri) {
        var context = getApplicationContext();
        images.execute(() -> {
            try {
                if (uri == null) ThemeWallpaper.remove(context);
                else ThemeWallpaper.importImage(context, uri);
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> Toast.makeText(context, R.string.theme_image_failed, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showMini(boolean value) {
        previewMini = value;
        refresh();
    }

    private View swatch(KeyboardTheme theme) {
        KeyboardTheme.Palette colors = theme.palette(this);
        LinearLayout card = Ui.column(this);
        int pad = Ui.dp(this, 10);
        card.setPadding(pad, pad, pad, pad);
        card.setContentDescription(getString(theme.label));
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            KeyboardTheme.select(this, theme);
            refresh();
        });

        LinearLayout sample = Ui.row(this);
        sample.setGravity(Gravity.CENTER);
        sample.setBackground(Ui.shape(this, colors.background(), 11, 0));
        for (int i = 0; i < 3; i++) {
            boolean center = i == 1;
            View key = center ? new ImageView(this) : new View(this);
            key.setBackground(Ui.shape(this, center ? colors.accent() : colors.key(),
                    center ? 16 : 7, center ? 0 : colors.line()));
            if (key instanceof ImageView icon) {
                icon.setImageResource(R.drawable.ic_mic);
                icon.setImageTintList(ColorStateList.valueOf(colors.onAccent()));
                int inset = Ui.dp(this, 8);
                icon.setPadding(inset, inset, inset, inset);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    Ui.dp(this, center ? 32 : 21), Ui.dp(this, center ? 32 : 21));
            params.setMarginStart(Ui.dp(this, 4));
            params.setMarginEnd(Ui.dp(this, 4));
            sample.addView(key, params);
        }
        card.addView(sample, new LinearLayout.LayoutParams(-1, Ui.dp(this, 48)));

        TextView label = Ui.text(this, 14, R.color.ink);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setText(theme.label);
        add(card, label, 6);
        return card;
    }

    private void refresh() {
        KeyboardTheme selected = KeyboardTheme.selected(this);
        KeyboardTheme.Palette colors = KeyboardTheme.current(this);
        var image = ThemeWallpaper.current(this);
        int percent = KeyboardTheme.miniOpacity(this);
        preview.setFloating(previewMini);
        preview.setLayoutParams(new FrameLayout.LayoutParams(previewMini
                ? Ui.dp(this, KeyboardPanel.MINI_WIDTH_DP) : -1, -2, Gravity.CENTER));
        preview.paint(colors, KeyboardTheme.borders(this), false, image, percent, true);
        Ui.tint(docked, previewMini ? R.color.surface : R.color.primary,
                previewMini ? R.color.ink : R.color.on_primary);
        Ui.tint(mini, previewMini ? R.color.primary : R.color.surface,
                previewMini ? R.color.on_primary : R.color.ink);
        heightCard.setVisibility(previewMini ? View.GONE : View.VISIBLE);
        height.setText(getString(R.string.theme_height_value,
                getResources().getStringArray(R.array.theme_heights)[KeyboardTheme.size(this).ordinal()]));
        opacity.setText(getString(R.string.theme_opacity, percent));
        wallpaper.setText(image == null ? R.string.theme_choose_image : R.string.theme_change_image);
        removeWallpaper.setVisibility(image == null ? View.GONE : View.VISIBLE);

        for (var entry : colorRows.entrySet()) {
            int value = entry.getKey().read(colors);
            Button button = entry.getValue();
            button.setText(getString(R.string.theme_color_value,
                    getString(entry.getKey().label), ThemeColorDialog.hex(value)));
            var dot = Ui.shape(this, value, 9, 0xffa4acac);
            dot.setBounds(0, 0, Ui.dp(this, 21), Ui.dp(this, 21));
            button.setCompoundDrawablesRelative(dot, null, null, null);
        }
        for (var option : options.entrySet()) {
            View card = option.getValue();
            boolean checked = option.getKey() == selected && !KeyboardTheme.customColors(this);
            card.setSelected(checked);
            card.setContentDescription(checked
                    ? getString(R.string.theme_selected, getString(option.getKey().label))
                    : getString(option.getKey().label));
            card.setBackground(Ui.ripple(this, getColor(R.color.surface), getColor(R.color.ink),
                    14, checked ? getColor(R.color.primary) : 0));
        }
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = Ui.dp(this, margin);
        parent.addView(child, params);
    }
}
