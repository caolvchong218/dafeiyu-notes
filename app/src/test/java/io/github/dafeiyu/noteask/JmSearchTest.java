package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.util.List;
import static org.junit.Assert.*;

public class JmSearchTest {
    private static JmSearch.Hit hit(String id, String title) { return new JmSearch.Hit(id, title); }

    @Test public void literalAndFuzzyTermsAreBoundedAndDistinct() throws Exception {
        assertEquals(List.of("ABC 春天"), JmSearch.queries(" \tＡＢＣ   春天 ", false));
        List<String> parts = JmSearch.queries("春天 绿色 森林 风景", true);
        assertEquals("春天 绿色 森林 风景", parts.get(0));
        assertTrue(parts.contains("春天"));
        assertTrue(parts.size() <= 4);
        assertEquals(parts.size(), new java.util.HashSet<>(parts).size());
        assertTrue(JmSearch.queries("春天的绿色森林", true).size() >= 2);
        assertThrows(IOException.class, () -> JmSearch.queries(" ", false));
        assertThrows(IOException.class, () -> JmSearch.queries("a".repeat(81), false));
        assertThrows(IOException.class, () -> JmSearch.search("test", 0, true));
    }

    @Test public void allHitsKeptAndLastPageRecognized() throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 1; i <= 80; i++) rows.put(new JSONObject().put("id", i).put("name", "第 "+i+" 页"));
        JSONObject data = new JSONObject().put("content", rows).put("total", "165");
        assertEquals(80, JmSearch.parse(data, 1).hits.size());
        assertEquals("80", JmSearch.parse(data, 1).hits.get(79).id);
        assertTrue(JmSearch.parse(data, 1).more);
        assertTrue(JmSearch.parse(data, 2).more);
        assertFalse(JmSearch.parse(data, 3).more);
        assertFalse(JmSearch.parse(data.put("content", new JSONArray()), 4).more);
    }

    @Test public void handlesNumericRedirectEmptyAndInvalidResults() throws Exception {
        JSONObject data = new JSONObject().put("content", new JSONArray()).put("total", "0");
        assertTrue(JmSearch.parse(data, 1).hits.isEmpty());
        data.put("redirect_aid", "421");
        assertEquals("421", JmSearch.parse(data, 1).hits.get(0).id);
        assertThrows(IOException.class, () -> JmSearch.parse(new JSONObject(), 1));
        data.put("content", new JSONArray().put(new JSONObject().put("id", "../123").put("name", "test")));
        assertThrows(IOException.class, () -> JmSearch.parse(data, 1));
    }

    @Test public void mergingRanksExactBeforePartialAndPreservesSiteOrderWhenRequested() {
        JmSearch.Page a = new JmSearch.Page(List.of(hit("1","Coast"), hit("2","Blue Sky 2")), false);
        JmSearch.Page b = new JmSearch.Page(List.of(hit("2","Blue Sky 2"), hit("3","BLUE SKY")), true);
        JmSearch.Page joined = JmSearch.merge(List.of(a, b), "blue sky", true);
        assertTrue(joined.more);
        assertEquals(3, joined.hits.size());
        assertEquals("3", joined.hits.get(0).id);
        assertEquals("2", joined.hits.get(1).id);
        assertEquals("1", JmSearch.merge(List.of(a,b), "blue sky", false).hits.get(0).id);
        assertThrows(UnsupportedOperationException.class, () -> joined.hits.add(hit("4", "Sky")));
    }

    @Test public void metadataKeepsChapterAndPageOrderAndChecksOrigin() throws Exception {
        JSONObject album = new JSONObject().put("id", 456).put("name", "Samples");
        album.put("series", new JSONArray()
                .put(new JSONObject().put("sort","2").put("id","302"))
                .put(new JSONObject().put("sort","1").put("id","301")));
        assertEquals(List.of("301", "302"), JmSource.mobileAlbum("456", album));
        assertThrows(IOException.class, () -> JmSource.mobileAlbum("999", album));
        JSONObject chapter = new JSONObject().put("id", 301).put("series_id", "456")
                .put("images", new JSONArray().put("00002.jpg").put("00001.webp"));
        JmSource.Chapter parsed = JmSource.mobileChapter("456", "301", chapter, "cdn-msp2.jmapiproxy3.cc");
        assertEquals("https://cdn-msp2.jmapiproxy3.cc/media/photos/301/00002.jpg", parsed.imageUrl(0));
        assertThrows(IOException.class, () -> JmSource.mobileChapter("456","301",chapter,"127.0.0.1"));
        assertThrows(IOException.class, () -> JmSource.mobileChapter("456","302",chapter,"cdn-msp2.jmapiproxy3.cc"));
        assertThrows(IOException.class, () -> JmSource.mobileChapter("457","301",chapter,"cdn-msp2.jmapiproxy3.cc"));
        chapter.put("images", new JSONArray().put("bad/00001.jpg"));
        assertThrows(IOException.class, () -> JmSource.mobileChapter("456","301",chapter,"cdn-msp2.jmapiproxy3.cc"));
    }
}
