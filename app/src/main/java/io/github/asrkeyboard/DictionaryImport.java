package io.github.asrkeyboard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads the tab-separated personal dictionary exported by Gboard, without extracting files. */
final class DictionaryImport {
    static final int MAX_ENTRIES = 10000;
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    static Set<String> read(InputStream input) throws IOException {
        byte[] bytes = readBounded(input, MAX_BYTES);
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K') {
            try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                int remaining = MAX_BYTES;
                for (int i = 0; i < 32; i++) {
                    ZipEntry item = zip.getNextEntry();
                    if (item == null) break;
                    byte[] data = readBounded(zip, remaining);
                    remaining -= data.length;
                    String name = item.getName();
                    if ("dictionary.txt".equalsIgnoreCase(name.substring(name.lastIndexOf('/') + 1))) {
                        return parse(data);
                    }
                }
                throw new IOException("Missing dictionary.txt");
            }
        }
        return parse(bytes);
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        var buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = input.read(chunk)) != -1) {
            if (buffer.size() + n > limit) throw new IOException("Dictionary too large");
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }

    private static Set<String> parse(byte[] bytes) throws IOException {
        String data = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (data.startsWith("\ufeff")) data = data.substring(1);
        Set<String> entries = new LinkedHashSet<>();
        try (var reader = new java.io.BufferedReader(new java.io.StringReader(data))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("# ")) continue;
                PersonalWords.Entry entry = PersonalWords.Entry.parse(line);
                if (entry == null) continue;
                entries.add(entry.encode());
                if (entries.size() > MAX_ENTRIES) throw new IOException("Too many entries");
            }
        }
        if (entries.isEmpty()) throw new IOException("No supported dictionary entries");
        return entries;
    }
}
