package io.github.asrkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;

/** UI state is confined to the main thread. Model files become visible only after a verified download. */
final class ModelStore {
    private static final String TAG = "TinyASRModels";
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final long MODEL_SIZE_LIMIT = 96L * 1024 * 1024;
    private static final String AUTO = "";

    record Model(String file, long downloadBytes, String digest, List<String> languages) {
        String id() {
            return file.endsWith(".tzf") ? file.substring(0, file.length() - 4) : file;
        }

        String languageNames() {
            return String.join(", ", languages.stream()
                    .map(ModelStore::primaryLanguage)
                    .distinct()
                    .map(ModelStore::languageName)
                    .collect(java.util.stream.Collectors.toList()));
        }

        String initialLanguage() {
            String preferred = Locale.getDefault().getLanguage();
            for (String code : languages) {
                if (primaryLanguage(code).equals(preferred)) return code;
            }
            return languages.get(0);
        }
    }

    private static ModelStore instance;

    static ModelStore get(Context context) {
        if (instance == null) instance = new ModelStore(context.getApplicationContext());
        return instance;
    }

    final List<Model> models;
    private final String baseUrl;
    private final File directory;
    private final Model vad;
    private final SharedPreferences preferences;
    private final TypingOptions typing;
    private final Map<Model, Integer> failures = new LinkedHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final ExecutorService downloader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Model downloading;
    private int progress;

    private ModelStore(Context context) {
        try (BufferedReader catalog = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(R.raw.catalog), StandardCharsets.UTF_8))) {
            String revision = catalog.readLine();
            baseUrl = "https://raw.githubusercontent.com/dkaraush/tinyasr/" + revision + "/models/";
            directory = new File(context.getFilesDir(), "models/" + revision);
            vad = parse(catalog.readLine());
            List<Model> entries = new ArrayList<>();
            for (String row; (row = catalog.readLine()) != null; ) entries.add(parse(row));
            models = java.util.Collections.unmodifiableList(entries);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read bundled model catalog", e);
        }
        preferences = context.getSharedPreferences("voice_input", Context.MODE_PRIVATE);
        typing = new TypingOptions(context);
    }

    private static Model parse(String row) {
        String[] parts = row.split("\t", -1);
        return new Model(parts[0], Long.parseLong(parts[1]), parts[2],
                parts[3].isEmpty() ? java.util.Collections.emptyList()
                        : java.util.Arrays.asList(parts[3].split(",")));
    }

    private static String primaryLanguage(String code) {
        return code.split("[-_]", 2)[0];
    }

    static String languageName(String code) {
        String language = primaryLanguage(code);
        Locale russian = Locale.forLanguageTag("ru");
        String name = Locale.forLanguageTag(language).getDisplayLanguage(russian);
        name = name.substring(0, 1).toUpperCase(russian) + name.substring(1);
        if (!code.equals(language)) name += " (" + code + ")";
        return name;
    }

    File file(Model model) {
        return new File(directory, model.file());
    }

    File vadFile() {
        return file(vad);
    }

    boolean ready(Model model) {
        return model != null && vadFile().isFile() && file(model).isFile();
    }

    List<Model> installed() {
        List<Model> result = new ArrayList<>();
        for (Model model : models) if (ready(model)) result.add(model);
        return result;
    }

    Model selected() {
        String id = preferences.getString("model", "");
        for (Model model : models) {
            if (model.id().equals(id) && ready(model)) return model;
        }
        List<Model> installed = installed();
        return installed.isEmpty() ? null : installed.get(0);
    }

    void select(Model model) {
        preferences.edit().putString("model", model.id()).apply();
    }

    String language(Model model) {
        String code = preferences.getString("language." + model.id(), null);
        if (code == null) {
            String layout = typing.current().code;
            return typing.enabled(TypingOptions.Option.SYNC) && model.languages().contains(layout)
                    ? layout : model.initialLanguage();
        }
        return code.equals(AUTO) || model.languages().contains(code) ? code
                : model.initialLanguage();
    }

    void selectLanguage(Model model, String language) {
        preferences.edit().putString("language." + model.id(), language).apply();
    }

    void addListener(Runnable listener) {
        listeners.add(listener);
    }

    void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    boolean busy() {
        return downloading != null;
    }

    int progress(Model model) {
        return downloading == model ? progress : -1;
    }

    int error(Model model) {
        return failures.getOrDefault(model, 0);
    }

    void download(Model model) {
        if (busy() || ready(model)) return;
        failures.remove(model);
        downloading = model;
        progress = 0;
        notifyListeners();
        downloader.execute(() -> {
            boolean failed = false;
            try {
                Files.createDirectories(directory.toPath());
                try (var partials = Files.newDirectoryStream(directory.toPath(), "*.part")) {
                    for (var partial : partials) Files.deleteIfExists(partial);
                }
                boolean needsVad = !vadFile().isFile();
                long total = model.downloadBytes() + (needsVad ? vad.downloadBytes() : 0);
                if (needsVad) {
                    fetch(vad, bytes -> postProgress(model, bytes, total));
                }
                long offset = needsVad ? vad.downloadBytes() : 0;
                fetch(model, bytes -> postProgress(model, offset + bytes, total));
            } catch (IOException | RuntimeException e) {
                failed = true;
                Log.w(TAG, "Download failed for " + model.id(), e);
            }
            boolean finishedWithError = failed;
            main.post(() -> {
                if (finishedWithError) failures.put(model, R.string.download_failed);
                downloading = null;
                notifyListeners();
            });
        });
    }

    void delete(Model model) {
        if (downloading == model) return;
        try {
            Files.deleteIfExists(file(model).toPath());
            failures.remove(model);
        } catch (IOException e) {
            failures.put(model, R.string.delete_failed);
            Log.w(TAG, "Delete failed for " + model.id(), e);
        }
        notifyListeners();
    }

    private void postProgress(Model model, long bytes, long total) {
        int percent = (int) Math.min(99, bytes * 100 / total);
        main.post(() -> {
            if (downloading == model && percent != progress) {
                progress = percent;
                notifyListeners();
            }
        });
    }

    private void notifyListeners() {
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private void fetch(Model model, IntConsumer received) throws IOException {
        File archive = new File(directory, model.file() + ".gz.part");
        File unpacked = new File(directory, model.file() + ".part");
        try {
            downloadArchive(model, archive, received);
            try (InputStream input = new GZIPInputStream(Files.newInputStream(archive.toPath()));
                 OutputStream output = Files.newOutputStream(unpacked.toPath())) {
                byte[] buffer = new byte[BUFFER_SIZE];
                long size = 0;
                for (int n; (n = input.read(buffer)) != -1; ) {
                    size += n;
                    if (size > MODEL_SIZE_LIMIT) throw new IOException("Model is too large");
                    output.write(buffer, 0, n);
                }
            }
            Files.move(unpacked.toPath(), file(model).toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(archive.toPath());
            Files.deleteIfExists(unpacked.toPath());
        }
    }

    private void downloadArchive(Model model, File archive, IntConsumer received) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(
                baseUrl + model.file() + ".gz").openConnection();
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setInstanceFollowRedirects(false);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("Download HTTP status " + status);
            MessageDigest hash;
            try {
                hash = MessageDigest.getInstance("SHA-1");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
            // The upstream catalog provides Git blob IDs over the compressed files.
            hash.update(("blob " + model.downloadBytes() + "\0").getBytes(StandardCharsets.US_ASCII));
            int bytes = 0;
            try (InputStream input = connection.getInputStream();
                 OutputStream output = Files.newOutputStream(archive.toPath())) {
                byte[] buffer = new byte[BUFFER_SIZE];
                for (int n; (n = input.read(buffer)) != -1; ) {
                    bytes += n;
                    if (bytes > model.downloadBytes()) throw new IOException("Unexpected file size");
                    hash.update(buffer, 0, n);
                    output.write(buffer, 0, n);
                    received.accept(bytes);
                }
            }
            StringBuilder digest = new StringBuilder(40);
            for (byte b : hash.digest()) {
                digest.append(Character.forDigit((b & 0xf0) >>> 4, 16));
                digest.append(Character.forDigit(b & 0x0f, 16));
            }
            if (bytes != model.downloadBytes() || !model.digest().contentEquals(digest)) {
                throw new IOException("Model checksum failed");
            }
        } finally {
            connection.disconnect();
        }
    }
}
