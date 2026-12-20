package io.github.dafeiyu.noteask;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Converts one public reader page at a time. See JmSource for source attribution. */
final class JmImage {
    private JmImage() {}

    static int sample(int width, int height) throws IOException {
        if (width < 1 || height < 1 || width > 16384 || height > 16384
                || (long) width * height > 32_000_000L) {
            throw new IOException("图片尺寸异常或超过 3200 万像素。");
        }
        int n = 1;
        while ((long) ((width + n - 1) / n) * ((height + n - 1) / n) > 5_000_000L
                || (Math.max(width, height) + n - 1) / n > 8192) n *= 2;
        return n;
    }

    /** The public reader uses the final hexadecimal character as a layout selector. */
    static int bands(String chapter, String filename, long firstTiled) {
        long id = Long.parseLong(chapter);
        if (id < firstTiled || filename.toLowerCase(Locale.ROOT).endsWith(".gif")) return 1;
        if (id < 268850) return 10;
        try {
            String key = chapter + filename.substring(0, filename.lastIndexOf('.'));
            // This checksum selects a layout, never authenticates or protects data.
            byte[] hash = MessageDigest.getInstance("MD5").digest(key.getBytes(StandardCharsets.US_ASCII));
            char digit = Character.forDigit(hash[hash.length - 1] & 15, 16);
            return 2 + 2 * (digit % (id < 421926 ? 10 : 8));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("设备无法识别页面布局。");
        }
    }

    /** Original first strip owns the remainder. Scale the original boundaries only once. */
    static int[] boundaries(int originalHeight, int height, int count) throws IOException {
        if (count < 1 || count > 20 || originalHeight < count || height < count) {
            throw new IOException("图片尺寸与页面布局不匹配。");
        }
        int[] cuts = new int[count + 1];
        for (int i = 0; i < count; i++) {
            cuts[i] = (int) Math.round((double) (originalHeight / count) * i * height / originalHeight);
        }
        cuts[count] = height;
        return cuts;
    }

    static void write(byte[] data, File target, String chapter, String name, long firstTiled)
            throws IOException {
        BitmapFactory.Options check = new BitmapFactory.Options();
        check.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, check);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample(check.outWidth, check.outHeight);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        int count = bands(chapter, name, firstTiled);
        Bitmap src = null, page = null;
        try {
            src = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (src == null) throw new IOException("无法读取图片。");
            int width = src.getWidth(), height = src.getHeight();
            int[] cuts = boundaries(check.outHeight, height, count);
            if (count == 1 && !src.hasAlpha()) {
                page = src;
            } else {
                page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(page);
                canvas.drawColor(Color.WHITE);
                for (int i = 0; i < count; i++) {
                    int start = cuts[i], end = cuts[i + 1];
                    canvas.drawBitmap(src, new Rect(0, start, width, end),
                            new Rect(0, height - end, width, height - start), null);
                }
            }
            if (Thread.currentThread().isInterrupted()) throw new IOException("下载已停止。");
            try (FileOutputStream out = new FileOutputStream(target)) {
                if (!page.compress(Bitmap.CompressFormat.JPEG, 93, out)) {
                    throw new IOException("无法保存图片，请检查剩余空间。");
                }
            }
        } finally {
            if (page != null && page != src) page.recycle();
            if (src != null) src.recycle();
        }
    }
}
