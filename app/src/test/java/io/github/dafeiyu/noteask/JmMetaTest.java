package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import static org.junit.Assert.*;

public class JmMetaTest {
    private static JSONObject sample() throws Exception {
        return new JSONObject().put("id", 123).put("name", "  小册子\n  第一卷  ");
    }

    @Test public void albumTotalIsIndependentOfChapterSelectionAndDownloadLimits() throws Exception {
        var data = sample().put("series", new JSONArray()
                .put(new JSONObject().put("id", "123").put("sort", 1))
                .put(new JSONObject().put("id", "124").put("sort", 2)))
                .put("total_photos", "2470").put("images", new JSONArray().put("001.jpg"));
        assertEquals(List.of("123"), JmSource.selection("123", data).local("123").ids);
        var result = JmMeta.fromAlbum("123", data);
        assertEquals("123", result.id);
        assertEquals("小册子 第一卷", result.title);
        assertEquals(2470, result.pages);
        data.remove("total_photos");
        assertEquals(0, JmMeta.fromAlbum("123", data).pages);
        assertThrows(IOException.class, () -> JmMeta.fromAlbum("124", data));
    }

    @Test public void onlyPositiveBoundedIntegerCountsAreDisplayed() throws Exception {
        var item = sample().put("total", 82).put("page", 3).put("chapter_count", 19);
        for (Object invalid : new Object[]{0, -1, 1.25, true, "001", "3 页", "999999999999", 10_000_001, JSONObject.NULL}) {
            assertEquals(0, JmMeta.pages(item.put("total_photos", invalid)));
        }
        assertEquals(47, JmMeta.pages(item.put("page_count", 47)));
        assertEquals(64, JmMeta.pages(item.put("total_pages", " 64 ")));
        assertEquals(135, JmMeta.pages(item.put("total_photos", 135L)));
    }

    @Test public void searchPaginationIsSeparateAndFuzzyDuplicatesSupplyMissingTotals() throws Exception {
        var first = JmSearch.parse(new JSONObject().put("total", 807).put("page_count", 11)
                .put("redirect_aid", "123").put("content", new JSONArray().put(sample())
                        .put(new JSONObject().put("id", 456).put("name", "另一卷").put("total_photos", 93))), 1);
        assertTrue(first.more);
        assertEquals("小册子 第一卷", first.hits.get(0).title);
        assertEquals(0, first.hits.get(0).pages);
        assertEquals(93, first.hits.get(1).pages);
        var later = JmSearch.parse(new JSONObject().put("content", new JSONArray()
                .put(sample().put("name", "副标题").put("total_photos", "85"))), 1);
        var results = JmSearch.merge(List.of(first, later), "小册子", false);
        assertEquals(2, results.hits.size());
        assertEquals("小册子 第一卷", results.hits.get(0).title);
        assertEquals(85, results.hits.get(0).pages);
        assertEquals(93, results.hits.get(1).pages);
    }

    @Test public void wrappedFallbackOnlyReportsMetadataForTheVerifiedAlbum() throws Exception {
        String html = "<span class='number'>编号：JM123</span><h1 id='book-name'>远山 &amp; 海</h1>"
                + "<span class=\"pagecount\">頁數： 1234 </span>";
        String wrapped = "const html = base64DecodeUtf8('" +
                Base64.getEncoder().encodeToString(html.getBytes(StandardCharsets.UTF_8)) + "');";
        var received = new ArrayList<JmMeta>();
        assertThrows(IOException.class, () -> JmSource.album("124", wrapped, received::add));
        assertTrue(received.isEmpty());
        assertEquals(List.of("123"), JmSource.album("123", wrapped, received::add));
        assertEquals(1, received.size());
        assertEquals("远山 & 海", received.get(0).title);
        assertEquals(1234, received.get(0).pages);
    }

    @Test public void malformedAndCancelledPreviewsStopBeforeConnecting() {
        assertThrows(IOException.class, () -> JmMeta.lookup("../123"));
        assertThrows(IOException.class, () -> JmMeta.lookup("0123"));
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> JmMeta.lookup("123"));
        } finally {
            Thread.interrupted();
        }
    }
}
