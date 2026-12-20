package io.github.dafeiyu.noteask;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** One image per page. Only the PDF offsets and the current page are held in memory. */
final class JmPdf {
    interface Progress { void update(int done, int total) throws IOException; }
    private static final long MAX_BYTES = 200L * 1024 * 1024;
    private static final int MAX_PAGES = 2000;

    private JmPdf() {}

    /** The caller publishes the temporary file only after a successful return. */
    static void write(List<File> images, File output, Progress progress) throws IOException {
        if (images == null || images.isEmpty() || images.size() > MAX_PAGES)
            throw new IOException("合成 PDF 需要 1 至 2000 张图片");
        int count = images.size();
        long totalBytes = 0;
        File dest = output.getCanonicalFile();
        for (File image : images) {
            if (image == null || !image.isFile() || image.getCanonicalFile().equals(dest))
                throw new IOException("图片文件不可用");
            long size = image.length();
            if (size <= 0 || size > 32L * 1024 * 1024 || (totalBytes += size) > MAX_BYTES)
                throw new IOException("图片为空或超出大小限制");
        }
        progress.update(0, count);
        try (BufferedOutputStream bytes = new BufferedOutputStream(new FileOutputStream(output), 65536)) {
            Pdf pdf = new Pdf(bytes, count);
            byte[] buffer = new byte[65536];
            for (int i = 0; i < count; i++) {
                File image = images.get(i);
                try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(image)))) {
                    int magic = in.readUnsignedShort();
                    if (magic == 0xffd8) {
                        jpeg(pdf, image, in, buffer);
                    } else if (magic == 0x8950 || magic == 0x5249) {
                        transcode(pdf, image);
                    } else {
                        throw new IOException("不支持的图片格式");
                    }
                }
                progress.update(i + 1, count);
            }
            pdf.finish();
        } catch (OutOfMemoryError exhausted) {
            throw new IOException("合成 PDF 时内存不足", exhausted);
        }
    }

    private static void dimensions(int w, int h) throws IOException {
        if (w < 1 || h < 1 || w > 16384 || h > 16384 || (long) w * h > 32_000_000L)
            throw new IOException("图片尺寸无效或过大");
    }

    /** Read the JPEG frame header, then copy the original DCT stream without recompressing. */
    private static void jpeg(Pdf pdf, File image, DataInputStream in, byte[] buffer) throws IOException {
        int w = 0, h = 0, channels = 0;
        while (true) {
            if (in.readUnsignedByte() != 0xff) throw new IOException("JPEG 标记无效");
            int marker;
            do { marker = in.readUnsignedByte(); } while (marker == 0xff);
            if (marker == 0xda && channels != 0) break;
            if (marker == 0xd9 || marker == 0xda) throw new IOException("JPEG 缺少有效图像");
            int length = in.readUnsignedShort() - 2;
            if (length < 0) throw new IOException("JPEG 数据不完整");
            if (marker == 0xc0 || marker == 0xc1 || marker == 0xc2) {
                if (channels != 0 || length < 6 || in.readUnsignedByte() != 8)
                    throw new IOException("不支持此 JPEG 编码");
                h = in.readUnsignedShort();
                w = in.readUnsignedShort();
                dimensions(w, h);
                channels = in.readUnsignedByte();
                if ((channels != 1 && channels != 3) || length != 6 + 3 * channels)
                    throw new IOException("不支持此 JPEG 色彩格式");
                length -= 6;
            }
            in.readFully(buffer, 0, length);
        }
        pdf.startImage(w, h, channels == 1);
        long remaining = image.length();
        int tail = 0;
        try (FileInputStream data = new FileInputStream(image)) {
            int n;
            while ((n = data.read(buffer)) != -1) {
                remaining -= n;
                tail = n >= 2 ? ((buffer[n-2] & 255) << 8) | (buffer[n-1] & 255)
                              : ((tail & 255) << 8) | (buffer[0] & 255);
                pdf.write(buffer, 0, n);
            }
        }
        if (remaining != 0 || tail != 0xffd9) throw new IOException("JPEG 文件不完整");
        pdf.endImage();
    }

    /** Bound fallback bitmap memory even for long PNG or WebP pages. */
    private static void transcode(Pdf pdf, File image) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(image.getPath(), opts);
        dimensions(opts.outWidth, opts.outHeight);
        opts.inJustDecodeBounds = false;
        opts.inSampleSize = 1;
        while ((long) opts.outWidth * opts.outHeight > 6_000_000L * opts.inSampleSize * opts.inSampleSize)
            opts.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeFile(image.getPath(), opts);
        if (bitmap == null) throw new IOException("无法解码图片");
        Bitmap flat = null;
        try {
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            if (bitmap.hasAlpha()) {
                flat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(flat);
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(bitmap, 0, 0, null);
            }
            pdf.startImage(w, h, false);
            if (!(flat == null ? bitmap : flat).compress(Bitmap.CompressFormat.JPEG, 95, pdf))
                throw new IOException("无法转码图片");
            pdf.endImage();
        } finally {
            if (flat != null) flat.recycle();
            bitmap.recycle();
        }
    }

    /** Catalog and page tree, then four objects per page: page, drawing, image, image length. */
    private static final class Pdf extends OutputStream {
        private final OutputStream bytes;
        private final long[] offsets;
        private int next = 1;
        private long position, imageStart;

        Pdf(OutputStream bytes, int pages) throws IOException {
            this.bytes = bytes;
            offsets = new long[3 + pages * 4];
            text("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
            object();
            text("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
            object();
            text("<< /Type /Pages /Count " + pages + " /Kids [");
            for (int i = 0; i < pages; i++) text((3 + 4 * i) + " 0 R ");
            text("] >>\nendobj\n");
        }

        private void check(int len) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消合成");
            if (position + len > MAX_BYTES) throw new IOException("PDF 超过 200 MiB");
        }
        @Override public void write(int value) throws IOException {
            check(1);
            bytes.write(value);
            position++;
        }
        @Override public void write(byte[] data, int off, int len) throws IOException {
            check(len);
            bytes.write(data, off, len);
            position += len;
        }
        private void text(String s) throws IOException {
            write(s.getBytes(StandardCharsets.ISO_8859_1));
        }
        private void object() throws IOException {
            offsets[next] = position;
            text(next++ + " 0 obj\n");
        }

        void startImage(int w, int h, boolean gray) throws IOException {
            double scale = Math.min(1d, 1440d / Math.max(w, h));
            long pageW = Math.max(1, Math.round(w * scale)), pageH = Math.max(1, Math.round(h * scale));
            object();
            text("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + pageW + " " + pageH + "]"
                    + " /Contents " + next + " 0 R /Resources << /XObject << /Im " + (next+1)
                    + " 0 R >> >> >>\nendobj\n");
            object();
            String draw = "q\n" + pageW + " 0 0 " + pageH + " 0 0 cm\n/Im Do\nQ\n";
            text("<< /Length " + draw.length() + " >>\nstream\n" + draw + "endstream\nendobj\n");
            object();
            text("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                    + " /ColorSpace /" + (gray ? "DeviceGray" : "DeviceRGB")
                    + " /BitsPerComponent 8 /Filter /DCTDecode /Length " + next + " 0 R >>\nstream\n");
            imageStart = position;
        }

        void endImage() throws IOException {
            long length = position - imageStart;
            if (length == 0) throw new IOException("图片内容为空");
            text("\nendstream\nendobj\n");
            object();
            text(length + "\nendobj\n");
        }

        void finish() throws IOException {
            long xref = position;
            text("xref\n0 " + next + "\n0000000000 65535 f \n");
            for (int id = 1; id < next; id++)
                text(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[id]));
            text("trailer\n<< /Size " + next + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        }
    }
}
