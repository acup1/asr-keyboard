package io.github.asrkeyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

record FieldMode(int type, int action, boolean sensitive, boolean email, boolean url,
                 boolean prose, int caps) {
    static FieldMode from(EditorInfo info) {
        int type = info == null ? InputType.TYPE_NULL : info.inputType;
        int kind = type & InputType.TYPE_MASK_CLASS;
        int variant = type & InputType.TYPE_MASK_VARIATION;
        boolean text = kind == InputType.TYPE_CLASS_TEXT;
        boolean sensitive = (text && (variant == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variant == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variant == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
                || (kind == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        boolean email = text && (variant == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variant == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        boolean url = text && variant == InputType.TYPE_TEXT_VARIATION_URI;
        boolean prose = text && !sensitive && !email && !url
                && (type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0;
        int caps = text && !sensitive && !email && !url ? type & (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) : 0;
        int action = info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
                ? EditorInfo.IME_ACTION_NONE : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        return new FieldMode(type, action, sensitive, email, url, prose, caps);
    }

    boolean pad() {
        int kind = type & InputType.TYPE_MASK_CLASS;
        return kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_NUMBER
                || kind == InputType.TYPE_CLASS_DATETIME;
    }

    boolean voice() {
        return !sensitive && type != InputType.TYPE_NULL;
    }
}
