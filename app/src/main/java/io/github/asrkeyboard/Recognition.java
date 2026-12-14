package io.github.asrkeyboard;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class Recognition implements AutoCloseable {
    static {
        System.loadLibrary("tinyasr_jni");
    }

    private final long weights;
    private final long session;
    private final StringBuilder committed = new StringBuilder();
    private JSONArray open = new JSONArray();
    private JSONArray tail = new JSONArray();
    private String preview = "";

    Recognition(File model, File vad, String languages, String initial) throws IOException {
        weights = load(model.getAbsolutePath(), vad.getAbsolutePath());
        try {
            session = start(weights, languages, initial);
        } catch (IOException | RuntimeException | Error failure) {
            unload(weights);
            throw failure;
        }
    }

    String accept(short[] samples, int offset, int count) throws IOException, JSONException {
        apply(push(session, samples, offset, count));
        return preview;
    }

    String finish() throws IOException, JSONException {
        apply(finish(session));
        return committed.toString();
    }

    private void apply(byte[] json) throws JSONException {
        if (json.length == 2) return;
        JSONArray events = new JSONArray(new String(json, StandardCharsets.UTF_8));
        boolean changed = false;
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            switch (event.getString("type")) {
                case "replace", "commit" -> {
                    if (event.getString("type").equals("replace")) committed.setLength(0);
                    append(committed, event.getJSONArray("words"));
                    open = new JSONArray();
                    tail = new JSONArray();
                    changed = true;
                }
                case "partial" -> {
                    open = event.getJSONArray("open");
                    tail = event.getJSONArray("tail");
                    changed = true;
                }
            }
        }
        if (changed) {
            StringBuilder visible = new StringBuilder(committed);
            append(visible, open);
            append(visible, tail);
            preview = visible.toString();
        }
    }

    private static void append(StringBuilder text, JSONArray words) throws JSONException {
        for (int i = 0; i < words.length(); i++) {
            JSONObject word = words.getJSONObject(i);
            String value = word.getString("text");
            if (value.isEmpty()) continue;
            if (text.length() != 0 && !word.optBoolean("join")) text.append(' ');
            text.append(value);
        }
    }

    @Override
    public void close() {
        end(session);
        unload(weights);
    }

    private static native long load(String model, String vad) throws IOException;
    private static native long start(long weights, String languages, String initial) throws IOException;
    private static native byte[] push(long session, short[] samples, int offset, int count)
            throws IOException;
    private static native byte[] finish(long session) throws IOException;
    private static native void end(long session);
    private static native void unload(long weights);
}
