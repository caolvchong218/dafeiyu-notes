package io.github.dafeiyu.noteask;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Base64;

import static org.junit.Assert.*;

public class JmPdfTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    // Offline synthetic JPEG fixtures, generated with solid RGB and grayscale fills.
    private static final String RGB = "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAA8AHgDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAAAAb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCUBZpsAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB//2Q==";
    private static final String GRAY = "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAAyAB4BAREA/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/9oACAEBAAA/AKwAAAAAAAAD/9k=";

    private File image(String fixture) throws IOException {
        File file = folder.newFile();
        Files.write(file.toPath(), Base64.getDecoder().decode(fixture));
        return file;
    }

    private static String contents(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
    }

    @Test public void preservesImageBytesAndPageOrderAndObjectOffsets() throws Exception {
        File wide = image(RGB);
        File tall = image(GRAY);
        File output = folder.newFile();
        List<Integer> ticks = new ArrayList<>();
        JmPdf.write(Arrays.asList(wide, tall), output, (done, total) -> {
            assertEquals(2, total);
            ticks.add(done);
        });
        assertEquals(Arrays.asList(0, 1, 2), ticks);
        String pdf = contents(output);
        assertTrue(pdf.startsWith("%PDF-1.4"));
        assertTrue(pdf.endsWith("%%EOF\n"));
        assertTrue(pdf.contains("/Count 2 /Kids [3 0 R 7 0 R "));
        assertTrue(pdf.contains("/MediaBox [0 0 120 60]"));
        assertTrue(pdf.contains("/MediaBox [0 0 30 50]"));
        assertTrue(pdf.contains("/DeviceGray"));
        assertTrue(pdf.contains("/DeviceRGB"));
        int rgb = pdf.indexOf(contents(wide));
        int gray = pdf.indexOf(contents(tall));
        assertTrue(rgb > 0 && gray > rgb);
        int xref = Integer.parseInt(pdf.substring(pdf.lastIndexOf("startxref\n") + 10).split("\n")[0]);
        String[] lines = pdf.substring(xref).split("\n");
        assertEquals("xref", lines[0]);
        assertEquals("0 11", lines[1]);
        for (int id = 1; id <= 10; id++) {
            int at = Integer.parseInt(lines[id + 2].substring(0, 10));
            assertTrue(pdf.startsWith(id + " 0 obj\n", at));
        }
    }

    @Test public void propagatesCancellationAndNeverPublishesTrailer() throws Exception {
        File input = image(RGB);
        File output = folder.newFile();
        IOException stop = new IOException("stop");
        IOException result = assertThrows(IOException.class, () ->
            JmPdf.write(Arrays.asList(input, input), output, (done, total) -> {
                if (done == 1) throw stop;
            }));
        assertSame(stop, result);
        assertFalse(contents(output).endsWith("%%EOF\n"));
    }

    @Test public void rejectsBrokenOversizeAndMissingInputs() throws Exception {
        File output = folder.newFile();
        File input = image(RGB);
        JmPdf.Progress ignore = (done, total) -> {};
        List<File> images = Collections.singletonList(input);
        assertThrows(IOException.class, () -> JmPdf.write(Collections.emptyList(), output, ignore));
        assertThrows(IOException.class, () -> JmPdf.write(images, input, ignore));
        try (RandomAccessFile file = new RandomAccessFile(input, "rw")) {
            file.setLength(file.length() - 2);
        }
        assertThrows(IOException.class, () -> JmPdf.write(images, output, ignore));
        Files.write(input.toPath(), new byte[]{(byte)255, (byte)216, (byte)255, (byte)192,
                0, 17, 8, 0x40, 0, 0x40, 0, 3});
        assertThrows(IOException.class, () -> JmPdf.write(images, output, ignore));
        try (RandomAccessFile file = new RandomAccessFile(input, "rw")) {
            file.setLength(32L * 1024 * 1024 + 1);
        }
        assertThrows(IOException.class, () -> JmPdf.write(images, output, ignore));
    }
}
