package io.github.asrkeyboard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class SettingsActivity extends Activity {
    static final String SHOW_TYPING = "show_typing";
    static final String REQUEST_MIC = "request_microphone";
    private static final int MIC_PERMISSION = 1;

    private record ModelRow(ModelStore.Model model, TextView status, ProgressBar progress, ImageButton action) {}

    private final List<ModelRow> rows = new ArrayList<>();
    private final Runnable refresh = this::refreshModels;
    private ModelStore store;
    private Button enable;
    private Button microphone;
    private Button theme;
    private TextView permissionHelp;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = ModelStore.get(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        setContentView(createContent());
        if (state == null && getIntent().getBooleanExtra(SHOW_TYPING, false)) new TypingOptions(this).show(this);
        if (state == null && getIntent().getBooleanExtra(REQUEST_MIC, false)) requestMicrophone();
    }

    private View createContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getColor(R.color.background));

        LinearLayout content = Ui.column(this);
        int gutter = Ui.dp(this, 16);
        content.setPadding(gutter, gutter, gutter, gutter);
        content.setFocusableInTouchMode(true);
        scroll.addView(content);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                var safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        TextView title = Ui.text(this, 29, R.color.ink);
        Ui.bold(title);
        title.setText(R.string.app_name);
        add(content, title, 0);
        TextView intro = Ui.text(this, 15, R.color.muted);
        intro.setText(R.string.settings_intro);
        add(content, intro, 4);

        enable = Ui.button(this, R.string.enable_keyboard);
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        add(content, enable, 16);
        Button pick = Ui.button(this, R.string.pick_keyboard);
        pick.setOnClickListener(v -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        add(content, pick, 6);
        microphone = Ui.button(this, R.string.allow_microphone);
        microphone.setOnClickListener(v -> requestMicrophone());
        add(content, microphone, 6);
        permissionHelp = Ui.text(this, 14, R.color.muted);
        permissionHelp.setText(R.string.microphone_denied);
        add(content, permissionHelp, 6);

        EditText test = new EditText(this);
        test.setHint(R.string.test_hint);
        test.setTextColor(getColor(R.color.ink));
        test.setHintTextColor(getColor(R.color.muted));
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        test.setMinHeight(Ui.dp(this, 56));
        test.setSaveEnabled(false);
        test.setBackground(Ui.background(this, R.color.surface, 14));
        test.setPadding(gutter, Ui.dp(this, 12), gutter, Ui.dp(this, 12));
        add(content, test, 12);

        Button typing = Ui.button(this, R.string.typing_settings);
        typing.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        typing.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_keyboard, 0, 0, 0);
        typing.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.ink)));
        typing.setCompoundDrawablePadding(Ui.dp(this, 10));
        typing.setOnClickListener(v -> new TypingOptions(this).show(this));
        add(content, typing, 8);

        theme = Ui.button(this, R.string.theme_title);
        theme.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        theme.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_palette, 0, 0, 0);
        theme.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.ink)));
        theme.setCompoundDrawablePadding(Ui.dp(this, 10));
        theme.setOnClickListener(v -> startActivity(new Intent(this, ThemeActivity.class)));
        add(content, theme, 8);

        Button dictionary = Ui.button(this, R.string.dictionary);
        dictionary.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        dictionary.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_book, 0, 0, 0);
        dictionary.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.ink)));
        dictionary.setCompoundDrawablePadding(Ui.dp(this, 10));
        dictionary.setOnClickListener(v -> startActivity(new Intent(this, DictionaryActivity.class)));
        add(content, dictionary, 8);

        TextView models = Ui.text(this, 23, R.color.ink);
        Ui.bold(models);
        models.setText(R.string.models_title);
        add(content, models, 22);
        for (ModelStore.Model model : store.models) createModelRow(content, model);
        TextView credit = Ui.text(this, 13, R.color.muted);
        credit.setText(R.string.words_credit);
        credit.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.words_credit).setMessage(R.string.words_notice)
                .setPositiveButton(android.R.string.ok, null).show());
        add(content, credit, 18);
        content.requestFocus();
        return scroll;
    }

    private void createModelRow(LinearLayout content, ModelStore.Model model) {
        LinearLayout card = Ui.column(this);
        int padding = Ui.dp(this, 12);
        card.setPadding(padding, padding, padding, padding);
        card.setBackground(Ui.background(this, R.color.surface, 16));

        TextView name = Ui.text(this, 17, R.color.ink);
        Ui.bold(name);
        name.setText(model.id());
        add(card, name, 0);
        TextView details = Ui.text(this, 14, R.color.muted);
        details.setText(getString(R.string.model_size, model.languageNames(),
                Formatter.formatFileSize(this, model.downloadBytes())));
        add(card, details, 4);

        LinearLayout row = Ui.row(this);
        TextView status = Ui.text(this, 13, R.color.muted);
        row.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton action = Ui.icon(this, R.drawable.ic_download, R.string.download);
        action.setOnClickListener(v -> {
            if (store.ready(model)) {
                new AlertDialog.Builder(this)
                        .setMessage(getString(R.string.delete_title, model.id()))
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.delete, (dialog, which) -> store.delete(model))
                        .show();
            } else {
                store.download(model);
            }
        });
        row.addView(action, new LinearLayout.LayoutParams(-2, -2));
        add(card, row, 3);

        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(card, progress, 2);
        add(content, card, 8);
        rows.add(new ModelRow(model, status, progress, action));
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = Ui.dp(this, margin);
        parent.addView(child, params);
    }

    @Override
    protected void onStart() {
        super.onStart();
        store.addListener(refresh);
        refreshModels();
    }

    @Override
    protected void onStop() {
        store.removeListener(refresh);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = getSystemService(InputMethodManager.class).getEnabledInputMethodList()
                .stream().anyMatch(ime -> ime.getPackageName().equals(getPackageName()));
        enable.setVisibility(enabled ? View.GONE : View.VISIBLE);
        int themeLabel = KeyboardTheme.customColors(this) ? R.string.theme_custom
                : KeyboardTheme.selected(this).label;
        theme.setText(getString(R.string.theme_current, getString(themeLabel)));
        refreshPermission();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra(SHOW_TYPING, false)) new TypingOptions(this).show(this);
        if (intent.getBooleanExtra(REQUEST_MIC, false)) requestMicrophone();
    }

    private void refreshModels() {
        for (ModelRow row : rows) {
            ModelStore.Model model = row.model();
            int progress = store.progress(model);
            int error = store.error(model);
            boolean ready = store.ready(model);
            row.progress().setVisibility(progress >= 0 ? View.VISIBLE : View.GONE);
            if (progress >= 0) {
                row.progress().setProgress(progress);
                row.status().setText(getString(R.string.download_percent, progress));
            } else if (error != 0) {
                row.status().setText(error);
            } else if (ready) {
                row.status().setText(R.string.ready);
            } else {
                row.status().setText("");
            }
            Ui.icon(row.action(), ready ? R.drawable.ic_delete : R.drawable.ic_download,
                    ready ? R.string.delete : R.string.download);
            row.action().setContentDescription(getString(R.string.model_action,
                    getString(ready ? R.string.delete : R.string.download), model.id()));
            row.action().setEnabled(ready || !store.busy());
            Ui.iconStyle(row.action(), getColor(ready || store.busy() ? R.color.background : R.color.primary),
                    getColor(ready || store.busy() ? R.color.ink : R.color.on_primary), 14, 0);
        }
    }

    private void requestMicrophone() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return;
        if (needsAppSettings()) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } else {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_microphone", true).apply();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
        }
    }

    private boolean needsAppSettings() {
        return getPreferences(MODE_PRIVATE).getBoolean("asked_microphone", false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
    }

    private void refreshPermission() {
        boolean granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean settings = !granted && needsAppSettings();
        microphone.setVisibility(granted ? View.GONE : View.VISIBLE);
        microphone.setText(settings ? R.string.app_settings : R.string.allow_microphone);
        permissionHelp.setVisibility(settings ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == MIC_PERMISSION) refreshPermission();
    }
}
