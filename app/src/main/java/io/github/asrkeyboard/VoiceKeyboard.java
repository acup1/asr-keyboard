package io.github.asrkeyboard;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.hardware.display.DisplayManager;
import android.icu.text.BreakIterator;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.PopupMenu;

import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VoiceKeyboard extends InputMethodService {
    private static final int RECONNECT_MS = 220;
    private static final int ROTATION_MS = 2400;

    private enum State { IDLE, STARTING, RECORDING, FINISHING }

    private record EditorTarget(String packageName, int id, String name, int inputType) {
        static EditorTarget from(EditorInfo info) {
            return new EditorTarget(info.packageName, info.fieldId, info.fieldName, info.inputType);
        }
    }

    private final ExecutorService microphone = Executors.newSingleThreadExecutor();
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable modelsChanged = this::render;
    private final SharedPreferences.OnSharedPreferenceChangeListener themeChanged =
            (preferences, key) -> render();
    private final Runnable reconnect = this::checkReconnect;
    private final Rect floatingBounds = new Rect();
    private ModelStore store;
    private SharedPreferences themePrefs;
    private KeyboardPanel panel;
    private KeyboardHost host;
    private TypingController typing;
    private boolean floating;
    private State state = State.IDLE;
    private EditorDictation active;
    private int message;
    private int seconds;
    private int orientation;
    private int displayRotation;
    private long rotationUntil;

    @Override public void onCreate() {
        super.onCreate();
        typing = new TypingController(this);
        store = ModelStore.get(this);
        store.addListener(modelsChanged);
        themePrefs = KeyboardTheme.preferences(this);
        themePrefs.registerOnSharedPreferenceChangeListener(themeChanged);
        orientation = getResources().getConfiguration().orientation;
        displayRotation = currentRotation();
    }

    @Override public View onCreateInputView() {
        typing.stop();
        var ui = new ContextThemeWrapper(this, R.style.AppTheme);
        host = new KeyboardHost(ui);
        panel = host.panel;
        typing.bind(panel);
        host.setFloating(floating);
        host.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = 0;
            if (Build.VERSION.SDK_INT >= 35) {
                bottom = insets.getInsets(WindowInsets.Type.tappableElement()).bottom;
            }
            int inset = bottom;
            view.post(() -> ((KeyboardHost) view).setBarInset(inset));
            return insets;
        });
        panel.model.setOnClickListener(v -> chooseModel());
        panel.language.setOnClickListener(v -> chooseLanguage());
        panel.settings.setOnClickListener(v -> chooseSettings());
        panel.tools.setOnClickListener(v -> panel.board.editPage());
        panel.mic.setOnClickListener(v -> {
            if (state == State.RECORDING && active != null) {
                active.capture.stop();
                state = State.FINISHING;
                render();
            } else if (state == State.IDLE) startDictation();
        });
        panel.discard.setOnClickListener(v -> end(false));
        panel.floatToggle.setOnClickListener(v -> setFloating(!floating));
        render();
        return host;
    }

    @Override public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override public void onConfigureWindow(Window window, boolean fullscreen, boolean candidatesOnly) {
        super.onConfigureWindow(window, fullscreen, candidatesOnly);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        if (floating && !candidatesOnly) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    private void setFloating(boolean value) {
        floating = value;
        typing.reset();
        panel.board.stop();
        host.setFloating(value);
        onConfigureWindow(getWindow().getWindow(), false, false);
        render();
    }

    @Override public void onComputeInsets(Insets insets) {
        super.onComputeInsets(insets);
        if (!floating || host == null || !host.isShown()) return;
        int height = host.getRootView().getHeight();
        insets.contentTopInsets = height;
        insets.visibleTopInsets = height;
        insets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        host.getTouchableBounds(floatingBounds);
        insets.touchableRegion.set(floatingBounds);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        observeRotation(configuration.orientation);
        super.onConfigurationChanged(configuration);
        if (panel != null) {
            panel.resize();
            panel.board.rebuild();
        }
        if (rotationInProgress() && isInputViewShown()) resume(false);
        render();
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        typing.stop();
        observeRotation();
        if (active == null) return;
        if (!sameEditor(active, info)) {
            end(true);
        } else if (active.composition.field() != getCurrentInputConnection()) {
            suspend();
        }
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        observeRotation();
        if (floating && !canDictate(info)) setFloating(false);
        typing.start(info);
        if (active == null) message = 0;
        resume(restarting);
        render();
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                           int composingStart, int composingEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, composingStart, composingEnd);
        EditorDictation job = active;
        if (job == null) typing.selectionChanged();
        if (job != null && job.canWrite()
                && job.composition.selectionMoved(oldStart, oldEnd, newStart, newEnd, composingEnd)
                && !rotationInProgress()) end(true);
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        typing.stop();
        suspend();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        typing.stop();
        suspend();
        super.onFinishInput();
    }

    @Override public void onWindowHidden() {
        typing.stop();
        suspend();
        super.onWindowHidden();
    }

    @Override public void onDestroy() {
        typing.close();
        end(true);
        store.removeListener(modelsChanged);
        themePrefs.unregisterOnSharedPreferenceChangeListener(themeChanged);
        microphone.shutdownNow();
        decoder.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    void prepareTyping() {
        if (active != null) end(true);
        if (message != 0) {
            message = 0;
            render();
        }
    }

    private int currentRotation() {
        Display display = host == null ? null : host.getDisplay();
        if (display == null) display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        return display == null ? displayRotation : display.getRotation();
    }

    private void observeRotation() {
        observeRotation(getResources().getConfiguration().orientation);
    }

    private void observeRotation(int value) {
        int rotation = currentRotation();
        if (orientation != value || displayRotation != rotation) {
            orientation = value;
            displayRotation = rotation;
            rotationUntil = SystemClock.uptimeMillis() + ROTATION_MS;
        }
    }

    private boolean rotationInProgress() {
        return SystemClock.uptimeMillis() < rotationUntil;
    }

    private void suspend() {
        if (active == null) return;
        observeRotation();
        active.composition.detach();
        main.removeCallbacks(reconnect);
        main.postDelayed(reconnect, RECONNECT_MS);
    }

    private void checkReconnect() {
        if (active == null || active.composition.field() != null) return;
        observeRotation();
        if (!rotationInProgress()) {
            end(true);
        } else {
            if (isInputViewShown()) {
                resume(false);
            } else if (active.restoreRequestedUntil != rotationUntil
                    && getCurrentInputConnection() != null
                    && sameEditor(active, getCurrentInputEditorInfo())) {
                // Some editors regain focus on rotation before Android can show the IME again.
                // Ask once per rotation and wait for onStartInputView to verify the text.
                active.restoreRequestedUntil = rotationUntil;
                if (Build.VERSION.SDK_INT >= 28) requestShowSelf(0);
                else getSystemService(InputMethodManager.class).showSoftInputFromInputMethod(
                        getWindow().getWindow().getAttributes().token, 0);
            }
            if (active != null && active.composition.field() == null) {
                main.postDelayed(reconnect, RECONNECT_MS);
            }
        }
    }

    private void resume(boolean restarting) {
        EditorDictation job = active;
        InputConnection field = getCurrentInputConnection();
        if (job == null || field == null || job.composition.field() == field) return;
        if (!sameEditor(job, getCurrentInputEditorInfo())) {
            end(true);
        } else if (restarting || rotationInProgress()) {
            if (!job.composition.reconnect(field)) return;
            main.removeCallbacks(reconnect);
            if (job.finalText != null) complete(job, job.finalText);
            else job.composition.update(job.text);
        }
    }

    private static boolean sameEditor(EditorDictation job, EditorInfo info) {
        return canDictate(info) && Objects.equals(job.editor, EditorTarget.from(info));
    }

    void deletePrevious() {
        InputConnection field = getCurrentInputConnection();
        if (field == null) return;
        CharSequence selected = field.getSelectedText(0);
        if (selected != null && selected.length() != 0) {
            field.commitText("", 1);
            return;
        }
        CharSequence before = field.getTextBeforeCursor(128, 0);
        if (before == null) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        } else if (before.length() != 0) {
            BreakIterator characters = BreakIterator.getCharacterInstance();
            characters.setText(before.toString());
            int start = characters.preceding(before.length());
            int count = before.length() - Math.max(0, start);
            if (!field.deleteSurroundingText(count, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
    }

    private void chooseModel() {
        ModelStore.Model selected = store.selected();
        if (selected == null) {
            openSettings(false);
            return;
        }
        PopupMenu menu = new PopupMenu(panel.getContext(), panel.model);
        for (ModelStore.Model choice : store.installed()) {
            menu.getMenu().add(choice.id()).setCheckable(true).setChecked(choice == selected)
                    .setOnMenuItemClickListener(item -> {
                        if (state == State.IDLE && store.ready(choice)) {
                            store.select(choice);
                            typing.clearVoiceOverride();
                            message = 0;
                            render();
                        }
                        return true;
                    });
        }
        menu.show();
    }

    private void chooseLanguage() {
        ModelStore.Model model = store.selected();
        if (model == null) return;
        PopupMenu menu = new PopupMenu(panel.getContext(), panel.language);
        if (model.languages().size() > 1) {
            addLanguage(menu, model, "", getString(R.string.auto_language));
        }
        for (String code : model.languages()) {
            addLanguage(menu, model, code, ModelStore.languageName(code));
        }
        menu.show();
    }

    private void addLanguage(PopupMenu menu, ModelStore.Model model, String code, String label) {
        menu.getMenu().add(label).setCheckable(true).setChecked(code.equals(typing.voiceLanguage(model)))
                .setOnMenuItemClickListener(item -> {
                    if (state == State.IDLE && store.selected() == model) {
                        store.selectLanguage(model, code);
                        typing.clearVoiceOverride();
                        message = 0;
                        render();
                    }
                    return true;
                });
    }

    private void chooseSettings() {
        PopupMenu menu = new PopupMenu(panel.getContext(), panel.settings);
        menu.getMenu().add(R.string.typing_settings).setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(SettingsActivity.SHOW_TYPING, true));
            return true;
        });
        menu.getMenu().add(R.string.edit_layout).setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, LayoutActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        });
        menu.getMenu().add(R.string.dictionary).setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, DictionaryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        });
        menu.getMenu().add(R.string.keyboard_picker).setOnMenuItemClickListener(item -> {
            getSystemService(InputMethodManager.class).showInputMethodPicker();
            return true;
        });
        menu.getMenu().add(R.string.models_title).setOnMenuItemClickListener(item -> {
            openSettings(false);
            return true;
        });
        menu.getMenu().add(R.string.theme_title).setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, ThemeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        });
        menu.show();
    }

    void render() {
        if (panel == null) return;
        ModelStore.Model model = active == null ? store.selected() : active.model;
        boolean idle = state == State.IDLE;
        boolean eligible = canDictate(getCurrentInputEditorInfo());
        boolean granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;

        panel.model.setEnabled(idle && eligible);
        panel.language.setEnabled(idle && model != null && model.languages().size() > 1);
        panel.model.setText(getString(R.string.dropdown,
                model == null ? getString(R.string.add_model) : model.id()));
        panel.model.setContentDescription(model == null ? getString(R.string.select_model)
                : getString(R.string.model_action, getString(R.string.select_model), model.id()));
        String language = model == null ? "" : typing.voiceLanguage(model);
        String label = model == null ? ""
                : language.isEmpty() ? getString(R.string.auto_language) : ModelStore.languageName(language);
        panel.language.setText(model != null && model.languages().size() > 1
                ? getString(R.string.dropdown, label) : label);
        panel.language.setContentDescription(getString(R.string.model_action, getString(R.string.select_language), label));
        panel.settings.setEnabled(idle);
        panel.setPrivateField(!eligible);
        panel.discard.setEnabled(!idle);

        int labelMic = idle ? R.string.start_recording : R.string.finish_recording;
        if (idle && eligible) {
            if (model == null) labelMic = R.string.models_title;
            else if (!granted) labelMic = R.string.allow_microphone;
        }
        Ui.icon(panel.mic, idle ? R.drawable.ic_mic : R.drawable.ic_stop, labelMic);
        panel.mic.setEnabled(state == State.RECORDING || (idle && eligible));
        panel.paint(KeyboardTheme.current(this), KeyboardTheme.borders(this), !idle,
                ThemeWallpaper.current(this), KeyboardTheme.miniOpacity(this), false);

        if (state == State.RECORDING) renderTimer();
        else if (state == State.STARTING || state == State.FINISHING) {
            panel.setStatus(getString(state == State.STARTING ? R.string.starting : R.string.finishing));
        } else if (!eligible) {
            panel.setStatus(getString(R.string.sensitive_field));
        } else if (message != 0) {
            panel.setStatus(getString(message));
            main.removeCallbacks(clearMessage);
            main.postDelayed(clearMessage, 3200);
        } else panel.setStatus("");
    }

    private final Runnable clearMessage = () -> {
        if (message != 0) {
            message = 0;
            render();
        }
    };

    private void renderTimer() {
        if (panel != null) {
            panel.setStatus(getString(floating ? R.string.recording_timer : R.string.recording_status,
                    seconds / 60, seconds % 60));
        }
    }

    private void openSettings(boolean requestMic) {
        if (active != null) end(true);
        Intent settings = new Intent(this, SettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(SettingsActivity.REQUEST_MIC, requestMic);
        startActivity(settings);
    }

    private static boolean canDictate(EditorInfo info) {
        return FieldMode.from(info).voice();
    }

    private void startDictation() {
        InputConnection field = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (field == null || !canDictate(info)) return;
        ModelStore.Model model = store.selected();
        if (model == null) {
            openSettings(false);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            openSettings(true);
            return;
        }

        typing.reset();
        field.finishComposingText();
        active = new EditorDictation(field, info, model, typing.voiceLanguage(model));
        state = State.STARTING;
        seconds = 0;
        message = 0;
        render();
        active.capture.start(microphone, decoder);
    }

    private void end(boolean keepText) {
        main.removeCallbacks(reconnect);
        EditorDictation job = active;
        active = null;
        if (job != null) {
            job.capture.cancel();
            if (job.canWrite()) job.composition.cancel(keepText);
        }
        state = State.IDLE;
        message = 0;
        render();
    }

    private void complete(EditorDictation job, String text) {
        active = null;
        main.removeCallbacks(reconnect);
        state = State.IDLE;
        boolean inserted = job.composition.finish(text);
        typing.selectionChanged();
        message = !inserted ? R.string.input_failed : text.isEmpty() ? R.string.no_speech : 0;
        render();
    }

    private final class EditorDictation implements LiveDictation.Listener {
        final EditorTarget editor;
        final EditorComposition composition;
        final ModelStore.Model model;
        final LiveDictation capture;
        long restoreRequestedUntil;
        String text = "";
        String finalText;

        EditorDictation(InputConnection field, EditorInfo info, ModelStore.Model model, String language) {
            editor = EditorTarget.from(info);
            composition = new EditorComposition(field);
            this.model = model;
            capture = new LiveDictation(VoiceKeyboard.this, main, store.file(model), store.vadFile(),
                    language, language.isEmpty() ? model.initialLanguage() : language, this);
        }

        boolean canWrite() {
            return composition.field() != null && composition.field() == getCurrentInputConnection()
                    && sameEditor(this, getCurrentInputEditorInfo());
        }

        @Override public void recording() {
            if (active == this && state == State.STARTING) {
                state = State.RECORDING;
                render();
            }
        }

        @Override public void elapsed(int value) {
            if (active == this && state == State.RECORDING) {
                seconds = value;
                renderTimer();
            }
        }

        @Override public void partial(String value) {
            if (active != this) return;
            text = value;
            if (canWrite()) composition.update(value);
        }

        @Override public void finishing() {
            if (active == this) {
                state = State.FINISHING;
                render();
            }
        }

        @Override public void completed(String value) {
            if (active != this) return;
            if (canWrite()) complete(this, value);
            else finalText = value;
        }

        @Override public void failed(int error) {
            if (active != this) return;
            end(true);
            message = error;
            render();
        }
    }
}
