package io.github.asrkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class DictionaryActivity extends Activity {
    private static final int PICK = 1;
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private DictionaryStore dictionary;
    private TextView systemStatus;
    private TextView localStatus;
    private TextView learningStatus;
    private Button pick;
    private ImageButton clear;
    private boolean busy;
    private int revision;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dictionary = DictionaryStore.get(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.background));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout content = Ui.column(this);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);
        LinearLayout heading = Ui.row(this);
        ImageButton back = Ui.icon(this, R.drawable.ic_back, R.string.back);
        Ui.iconStyle(back, getColor(R.color.background), getColor(R.color.ink), 24, 0);
        back.setOnClickListener(v -> finish());
        heading.addView(back);
        TextView title = Ui.text(this, 24, R.color.ink);
        Ui.bold(title);
        title.setText(R.string.dictionary);
        heading.addView(title);
        content.addView(heading);

        LinearLayout learning = card(content);
        Switch remember = new Switch(this);
        remember.setText(R.string.learn_words);
        remember.setTextSize(17);
        remember.setTextColor(getColor(R.color.ink));
        remember.setMinHeight(Ui.dp(this, 48));
        remember.setChecked(dictionary.learning());
        remember.setOnCheckedChangeListener((v, checked) -> dictionary.setLearning(checked));
        learning.addView(remember);
        caption(learning).setText(R.string.learning_info);
        learningStatus = caption(learning);
        Button forget = Ui.button(this, R.string.clear_learned);
        Ui.tint(forget, R.color.background, R.color.primary);
        forget.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(R.string.clear_learned_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    dictionary.clearLearned();
                    refresh();
                }).show());
        learning.addView(forget);

        LinearLayout system = card(content);
        Switch enabled = new Switch(this);
        enabled.setText(R.string.system_dictionary);
        enabled.setTextSize(17);
        enabled.setTextColor(getColor(R.color.ink));
        enabled.setMinHeight(Ui.dp(this, 48));
        enabled.setChecked(dictionary.useSystem());
        enabled.setOnCheckedChangeListener((v, checked) -> {
            dictionary.setSystem(checked);
            refresh();
        });
        system.addView(enabled);
        systemStatus = caption(system);
        Button manage = Ui.button(this, R.string.manage_dictionary);
        Ui.tint(manage, R.color.background, R.color.primary);
        manage.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USER_DICTIONARY_SETTINGS));
            } catch (ActivityNotFoundException | SecurityException absent) {
                toast(getString(R.string.no_dictionary_settings));
            }
        });
        system.addView(manage);

        LinearLayout local = card(content);
        TextView label = Ui.text(this, 18, R.color.ink);
        Ui.bold(label);
        label.setText(R.string.gboard_dictionary);
        local.addView(label);
        caption(local).setText(R.string.gboard_export_hint);
        LinearLayout actions = Ui.row(this);
        pick = Ui.button(this, R.string.pick_dictionary);
        Ui.tint(pick, R.color.primary, R.color.on_primary);
        pick.setOnClickListener(v -> chooseFile());
        actions.addView(pick, new LinearLayout.LayoutParams(0, -2, 1));
        clear = Ui.icon(this, R.drawable.ic_delete, R.string.clear_dictionary);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(R.string.clear_dictionary_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    dictionary.clearImported();
                    refresh();
                }).show());
        actions.addView(clear);
        local.addView(actions);
        localStatus = caption(local);
        caption(content).setText(R.string.dictionary_privacy);
        setContentView(scroll);
    }

    private LinearLayout card(LinearLayout container) {
        LinearLayout item = Ui.column(this);
        int pad = Ui.dp(this, 16);
        item.setPadding(pad, pad, pad, pad);
        item.setBackground(Ui.background(this, R.color.surface, 16));
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = Ui.dp(this, 12);
        container.addView(item, params);
        return item;
    }

    private TextView caption(LinearLayout parent) {
        TextView label = Ui.text(this, 15, R.color.muted);
        label.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
        parent.addView(label);
        return label;
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        int id = ++revision;
        boolean enabled = dictionary.useSystem();
        pick.setEnabled(!busy);
        clear.setEnabled(!busy);
        systemStatus.setText(enabled ? R.string.dictionary_reading : R.string.dictionary_disabled);
        io.execute(() -> {
            int system = enabled ? dictionary.systemCount() : -1;
            int count = dictionary.importedCount();
            int learned = dictionary.learnedCount();
            runOnUiThread(() -> {
                if (isDestroyed() || id != revision) return;
                learningStatus.setText(getString(R.string.learned_count, learned));
                if (enabled) systemStatus.setText(system < 0 ? getString(R.string.dictionary_unavailable)
                        : getString(R.string.system_entries, system));
                localStatus.setText(getString(R.string.imported_entries, count));
                clear.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
            });
        });
    }

    private void chooseFile() {
        Intent pickFile = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/zip", "application/x-zip-compressed", "text/plain", "text/tab-separated-values"});
        try {
            startActivityForResult(pickFile, PICK);
        } catch (ActivityNotFoundException absent) {
            toast(getString(R.string.import_failed));
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        busy = true;
        io.execute(() -> {
            int count;
            try {
                count = dictionary.importFile(data.getData());
            } catch (IOException | RuntimeException failed) {
                count = -1;
            }
            String message = count < 0 ? getString(R.string.import_failed) : getString(R.string.import_done, count);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy = false;
                toast(message);
                refresh();
            });
        });
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
