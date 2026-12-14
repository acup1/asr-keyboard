package io.github.asrkeyboard;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;

final class LiveDictation {
    static final int SAMPLE_RATE = 16_000;
    static final int LIMIT_SECONDS = 60;
    private static final int CHUNK = SAMPLE_RATE / 10;
    private static final String TAG = "TinyASRDictation";

    interface Listener {
        void recording();
        void elapsed(int seconds);
        void partial(String text);
        void finishing();
        void completed(String text);
        void failed(int message);
    }

    private final Context context;
    private final Handler ui;
    private final File model;
    private final File vad;
    private final String language;
    private final String initial;
    private final Listener listener;
    private final short[] audio = new short[SAMPLE_RATE * LIMIT_SECONDS];
    private final Object buffer = new Object();
    // The recorder publishes a prefix under buffer, then writes only to the region beyond it.
    private int available;
    private boolean captureEnded;
    private volatile boolean stop;
    private volatile boolean cancelled;

    LiveDictation(Context context, Handler ui, File model, File vad, String language,
                   String initial, Listener listener) {
        this.context = context;
        this.ui = ui;
        this.model = model;
        this.vad = vad;
        this.language = language;
        this.initial = initial;
        this.listener = listener;
    }

    void start(Executor capture, Executor decoder) {
        capture.execute(this::capture);
        decoder.execute(this::decode);
    }

    void stop() {
        stop = true;
    }

    void cancel() {
        synchronized (buffer) {
            cancelled = true;
            buffer.notifyAll();
        }
    }

    private void capture() {
        try {
            if (!cancelled) record();
            post(listener::finishing);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Microphone capture failed", e);
            fail(R.string.recording_failed);
        } finally {
            synchronized (buffer) {
                captureEnded = true;
                buffer.notifyAll();
            }
        }
    }

    private void record() throws IOException {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new IOException("Microphone permission was revoked");
        }
        int channel = AudioFormat.CHANNEL_IN_MONO;
        int format = AudioFormat.ENCODING_PCM_16BIT;
        int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, format);
        if (minimum <= 0) throw new IOException("16 kHz microphone capture is unavailable");
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE, channel, format, Math.max(minimum, 4_096));
        try {
            if (cancelled) return;
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("Microphone did not start");
            }
            post(listener::recording);

            int length = 0;
            int seconds = 0;
            while (!stop && !cancelled && length < audio.length) {
                int n = recorder.read(audio, length, Math.min(640, audio.length - length),
                        AudioRecord.READ_BLOCKING);
                if (n <= 0) throw new IOException("AudioRecord.read returned " + n);
                length += n;
                synchronized (buffer) {
                    available = length;
                    if ((length % CHUNK) < n) buffer.notifyAll();
                }
                int elapsed = length / SAMPLE_RATE;
                if (elapsed != seconds) {
                    seconds = elapsed;
                    post(() -> listener.elapsed(elapsed));
                }
            }
        } finally {
            try {
                if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) recorder.stop();
            } finally {
                recorder.release();
            }
        }
    }

    private int awaitSamples(int offset) throws InterruptedException {
        synchronized (buffer) {
            while (!cancelled && !captureEnded && available - offset < CHUNK) buffer.wait();
            return cancelled ? 0 : Math.min(CHUNK, available - offset);
        }
    }

    private void decode() {
        if (cancelled) return;
        try (Recognition recognition = new Recognition(model, vad, language, initial)) {
            int offset = 0;
            String previous = "";
            for (int count; (count = awaitSamples(offset)) > 0; offset += count) {
                String partial = recognition.accept(audio, offset, count);
                if (!partial.equals(previous)) {
                    previous = partial;
                    post(() -> listener.partial(partial));
                }
            }
            if (!cancelled) {
                String text = recognition.finish();
                post(() -> listener.completed(text));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | JSONException | LinkageError | RuntimeException e) {
            Log.w(TAG, "Could not recognize audio with " + model.getName());
            fail(R.string.recognition_failed);
        }
    }

    private void post(Runnable action) {
        if (!cancelled) ui.post(() -> {
            if (!cancelled) action.run();
        });
    }

    private void fail(int message) {
        synchronized (buffer) {
            if (cancelled) return;
            cancel();
            ui.post(() -> listener.failed(message));
        }
    }
}
