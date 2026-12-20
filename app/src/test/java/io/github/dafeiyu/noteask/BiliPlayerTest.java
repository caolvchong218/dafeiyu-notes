package io.github.dafeiyu.noteask;

import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class BiliPlayerTest {
    private static final String BV = "BV1B7411m7LV";
    private static final String PLAYER = "https://player.bilibili.com/player.html?bvid=" + BV;

    @Test public void canonicalVideoAndSharedTextPreservePartAndCase() throws Exception {
        String first = PLAYER + "&p=1&autoplay=1";
        for (String input : new String[]{BV, "  bv1B7411m7LV\n", "https://b23.tv/" + BV,
                "https://www.bilibili.com/video/" + BV + "/?share_source=qq",
                "【示例】哔哩哔哩\nhttps://m.bilibili.com/video/" + BV + "。",
                "分享 https:\\/\\/www.bilibili.com\\/video\\/" + BV + "（视频）"}) {
            assertTrue(input, BiliPlayer.accepts(input));
            assertEquals(first, BiliPlayer.url(input, link -> { throw new AssertionError("unexpected request"); }));
        }
        String part = PLAYER + "&p=31&autoplay=1";
        assertEquals(part, BiliPlayer.url("http://bilibili.com/video/" + BV + "?a=1&p=31&f=2#comments"));
        assertEquals(part, BiliPlayer.url("www.bilibili.com/video/" + BV + "/?p=31"));
        assertEquals(part, BiliPlayer.url("https://www.bilibili.com/blackboard/webplayer/mbplayer.html?bvid="
                + BV + "&amp;p=31&autoplay=true"));
        assertEquals(part, BiliPlayer.url(part));
        assertEquals("https://player.bilibili.com/player.html?aid=42&p=2&autoplay=1",
                BiliPlayer.url("https://www.bilibili.com/video/av42/?p=2"));
    }

    @Test public void extractsExactlyOneSupportedTarget() {
        for (String invalid : new String[]{null, "", BV + "0", "标题 " + BV, "av42",
                "https://www.bilibili.com/read/cv42", "https://b23.tv/", "https://b23.tv/abc/d",
                "https://m.bilibili.com/video/" + BV + "?p=0", "http://b23.tv/abc?p=2&p=3",
                "http://b23.tv/abc?p=99999", "https://www.bilibili.com/video/" + BV + "/bad",
                "https://b23.tv.evil.invalid/abc", "https://evil.invalid/video/" + BV,
                "https://fake-b23.tv/abc", "https://b23.tv@evil.invalid/abc", "https://x@b23.tv/abc",
                "https://b23.tv:1234/abc", "file:///b23.tv/abc", "ftp://b23.tv/abc",
                "https://b23.tv/abc https://b23.tv/def", "https://evil.invalid/r?u=https://b23.tv/X",
                "https://b23.tv/%2f%2fevil.invalid", "b23.tv/a/../b", "https://b23.tv/abc\\"})
            assertFalse(String.valueOf(invalid), BiliPlayer.accepts(invalid));
    }

    @Test public void resolvesOnlyCanonicalShortCodesAndStripsQueries() throws Exception {
        List<String> calls = new ArrayList<>();
        String share = "【分享视频】 http://b23.tv/8CbSQFY?share_session_id=private";
        assertTrue(BiliPlayer.accepts(share));
        String playback = BiliPlayer.url(share, link -> {
            calls.add(link.toString());
            return calls.size() == 1 ? "//b23.tv/second?x=abc" :
                    "https://www.bilibili.com/video/" + BV + "/?share_source=qq&p=7";
        });
        assertEquals(Arrays.asList("https://b23.tv/8CbSQFY", "https://b23.tv/second"), calls);
        assertEquals(PLAYER + "&p=7&autoplay=1", playback);
        assertEquals(PLAYER + "&p=2&autoplay=1", BiliPlayer.url("b23.tv/xyz?p=2",
                link -> "https://m.bilibili.com/video/" + BV + "?p=1"));
    }

    @Test public void blocksUnexpectedRedirectsAndCyclesBeforeSecondRequest() {
        for (String destination : new String[]{null, "https://b23.tv/test", "https://b23.tv.evil.invalid/s",
                "https://example.org/go?u=https://www.bilibili.com/video/" + BV, "file:///tmp/abc",
                "https://www.bilibili.com:8080/video/" + BV, "//127.0.0.1/", "http://localhost/",
                "javascript:alert(1)", "https://www.bilibili.com/home", "https://b23.tv\\@evil.invalid/path"}) {
            List<String> calls = new ArrayList<>();
            assertThrows(IOException.class, () -> BiliPlayer.url("https://b23.tv/test", link -> {
                calls.add(link.toString());
                return destination;
            }));
            assertEquals(1, calls.size());
        }
    }

    @Test public void qqShortLinkRetainsOnlyItsCodeAndChecksEachRedirect()throws Exception{
        List<String> calls=new ArrayList<>();
        String out=BiliPlayer.url("bili2233.cn/C3HfHU1?session=private",link->{
            calls.add(link.toString());
            return calls.size()==1?"//b23.tv/next?q=private":"https://www.bilibili.com/video/"+BV;
        });
        assertEquals(PLAYER+"&p=1&autoplay=1",out);
        assertEquals(Arrays.asList("https://bili2233.cn/C3HfHU1","https://b23.tv/next"),calls);
        assertThrows(IOException.class,()->BiliPlayer.url("https://bili2233.cn/first",
                link->"https://bili2233.cn.evil.invalid/next"));
        assertThrows(IOException.class,()->BiliPlayer.url("https://b23.tv/first",
                link->"https://bili2233.cn:443/next"));
        assertFalse(BiliPlayer.acceptsLink("https://example.org/?dest=https://bili2233.cn/code"));
        assertFalse(BiliPlayer.acceptsLink("https://bili2233.cn/a/b"));
        assertFalse(BiliPlayer.acceptsLink("https://x@bili2233.cn/a"));
    }
}
