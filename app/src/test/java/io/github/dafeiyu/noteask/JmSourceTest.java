package io.github.dafeiyu.noteask;

import org.junit.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import static org.junit.Assert.*;

public class JmSourceTest {
    private static final String ALBUM = "<span class=\"number\">编号：JM456</span>";
    private static final String PHOTO = "var series_id = 456; var scramble_id=220980;\n"
            + "var page_arr = [\"00002.webp\",\"00001.jpg\"];"
            + "<img data-original='https://cdn-msp2.18comic.vip/media/photos/789/00002.webp?v=9012' "
            + "id='album_photo_1' data-page='0'>";

    @Test public void onlyBareIdsCanStartNetworkWork() {
        for (String id : new String[] {null, "", "-1", "0", "012", "1234567891234", "/photo/1", "https://example.org/"}) {
            IOException e = assertThrows(IOException.class, () -> JmSource.download(id, null, null));
            assertTrue(e.getMessage().contains("编号"));
        }
    }

    @Test public void singleOrNumberedChaptersInPublicReaderOrder() throws Exception {
        assertEquals(List.of("456"), JmSource.album("456", ALBUM));
        String first = "<a data-album='789'>第1話</a>";
        String second = "<a data-album=\"123\"> <span>第 2 话</span></a>";
        String book = ALBUM + second + first + second;
        assertEquals(List.of("789","123"), JmSource.album("456", book));
        String wrapped = "const html = base64DecodeUtf8(\""
                + Base64.getEncoder().encodeToString(book.getBytes(StandardCharsets.UTF_8)) + "\")";
        assertEquals(List.of("789","123"), JmSource.album("456", wrapped));
        assertThrows(IOException.class, () -> JmSource.album("456", book + first.replace("789","42")));
        assertThrows(IOException.class, () -> JmSource.album("789", ALBUM));
        assertThrows(IOException.class, () -> JmSource.album("456", "<title>Login</title>"));
    }

    @Test public void preservesManifestOrderAndVersion() throws Exception {
        JmSource.Chapter chapter = JmSource.chapter("456","789", PHOTO);
        assertEquals("789", chapter.id);
        assertEquals(220980L, chapter.layout);
        assertEquals(List.of("00002.webp", "00001.jpg"), chapter.names);
        assertEquals("https://cdn-msp2.18comic.vip/media/photos/789/00001.jpg?v=9012", chapter.imageUrl(1));
        assertEquals("https://cdn-msp2.18comic.vip/media/photos/789/00002.webp",
                JmSource.chapter("789", "789", PHOTO.replace("456", "0").replace("?v=9012", "")).imageUrl(0));
    }

    @Test public void rejectsConflictingIdsExternalHostsPathsAndMalformedPages() {
        for (String bad : new String[]{
                PHOTO.replace("456", "32"), PHOTO.replace("789", "32"),
                PHOTO.replace("cdn-msp2.18comic.vip", "127.0.0.1"),
                PHOTO.replace(".vip/", ".vip.example.org/"),
                PHOTO.replace("https://", "http://"), PHOTO.replace(".vip/", ".vip@bad.example/"),
                PHOTO.replace("00001.jpg", "../00001.jpg"), PHOTO.replace("00001.jpg", "00002.webp"),
                PHOTO.replace("00001.jpg", "00001.svg"), PHOTO.replace("v=9012", "v=1&key=TEST"),
                PHOTO.replace("scramble_id", "unrelated"), PHOTO.replace("00002.webp", "")
        }) {
            IOException e = assertThrows(IOException.class, () -> JmSource.chapter("456", "789", bad));
            assertFalse(e.getMessage().contains("http"));
            assertFalse(e.getMessage().contains("TEST"));
        }
    }

    @Test public void knownLayoutChecksumsAndStripRemainder() throws Exception {
        assertEquals(1, JmImage.bands("220979", "00001.webp", 220980));
        assertEquals(10, JmImage.bands("220980", "00001.webp", 220980));
        assertEquals(6, JmImage.bands("268850", "00001.webp", 220980));
        assertEquals(18, JmImage.bands("421925", "00001.webp", 220980));
        assertEquals(14, JmImage.bands("421926", "00001.webp", 220980));
        assertEquals(1, JmImage.bands("421926", "00001.gif", 220980));
        assertArrayEquals(new int[]{0, 3, 6, 9, 13}, JmImage.boundaries(13, 13, 4));
        assertArrayEquals(new int[]{0, 2, 3, 5, 7}, JmImage.boundaries(13, 7, 4));
        assertThrows(IOException.class, () -> JmImage.boundaries(30, 10, 20));
    }

    @Test public void boundsAllocationBeforeImageDecode() throws Exception {
        assertEquals(1, JmImage.sample(1200, 1920));
        assertEquals(4, JmImage.sample(4000, 8000));
        assertThrows(IOException.class, () -> JmImage.sample(8000, 8000));
        assertThrows(IOException.class, () -> JmImage.sample(Integer.MAX_VALUE, 1));
        assertThrows(IOException.class, () -> JmImage.sample(-1, 2000));
    }

    @Test public void canonicalRedirectsCannotChangeOriginOrRequestedWork() throws Exception {
        String item = "https://18comic.vip/album/456";
        assertEquals(item + "/", JmSource.canonical(item, "/album/456/"));
        assertEquals(item + "/some-title", JmSource.canonical(item, item + "/some-title"));
        for (String bad : new String[]{null, "/login", "//example.org/album/456/", "/album/456/a/b",
                "https://18comic.vip@evil.example/album/456/", "http://18comic.vip/album/456/",
                "/album/456/%2E%2E", "/album/789/", "/photo/456/", "/album/456/a?secret=1",
                "/album/456/%2fabc", "/album/456/%5Cabc", "/album/456/%0D"}) {
            assertThrows(IOException.class, () -> JmSource.canonical(item, bad));
        }
    }
}
