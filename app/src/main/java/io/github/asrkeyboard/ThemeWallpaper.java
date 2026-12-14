package io.github.asrkeyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class ThemeWallpaper {
    private static final int MAX_SIDE = 960;
    private static final String IMAGE_CHANGED = "wallpaper_revision";
    private static Bitmap cached;
    private static boolean loaded;

    private ThemeWallpaper() {}

    static synchronized Bitmap current(Context context) {
        if (!loaded) {
            File file = file(context);
            cached = file.isFile() ? BitmapFactory.decodeFile(file.getAbsolutePath()) : null;
            loaded = true;
        }
        return cached;
    }

    static void importImage(Context context, Uri uri) throws IOException {
        Bitmap image = decode(context, uri);
        if (image == null) throw new IOException("Cannot read selected image");
        File target = file(context);
        File temp = File.createTempFile("keyboard-image-", ".part", context.getFilesDir());
        try {
            try (var stream = Files.newOutputStream(temp.toPath())) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    throw new IOException("Cannot save selected image");
                }
            }
            Files.move(temp.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
        publish(context, image);
    }

    static void remove(Context context) throws IOException {
        Files.deleteIfExists(file(context).toPath());
        publish(context, null);
    }

    private static Bitmap decode(Context context, Uri uri) throws IOException {
        var resolver = context.getContentResolver();
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri),
                    (decoder, info, source) -> {
                        int width = info.getSize().getWidth();
                        int height = info.getSize().getHeight();
                        float scale = Math.min(1f, (float) MAX_SIDE / Math.max(width, height));
                        if (scale < 1f) decoder.setTargetSize(Math.max(1, Math.round(width * scale)),
                                Math.max(1, Math.round(height * scale)));
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_SIDE) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        try (InputStream input = resolver.openInputStream(uri)) {
            return BitmapFactory.decodeStream(input, null, options);
        }
    }

    private static synchronized void publish(Context context, Bitmap image) {
        cached = image;
        loaded = true;
        KeyboardTheme.preferences(context).edit().putLong(IMAGE_CHANGED, System.nanoTime()).apply();
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), "keyboard-wallpaper.png");
    }
}
