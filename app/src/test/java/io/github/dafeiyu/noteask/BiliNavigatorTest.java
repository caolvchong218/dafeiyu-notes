package io.github.dafeiyu.noteask;

import org.junit.Test;
import static org.junit.Assert.*;

public final class BiliNavigatorTest {
    @Test public void partialPageKeepsPaginationWhenMoreResultsWereObserved(){
        assertTrue(BiliNavigator.hasLaterPage(false,1,4,false));
        assertTrue(BiliNavigator.hasLaterPage(false,2,6,true));
        assertFalse(BiliNavigator.hasLaterPage(false,2,6,false));
        assertFalse(BiliNavigator.hasLaterPage(false,1000,3003,true));
        assertFalse(BiliNavigator.hasLaterPage(true,1,4,true));
    }

    @Test public void queryIsSingleLineAndCountsUnicodeCodePoints(){
        assertTrue(BiliNavigator.validQuery("高等数学 教学视频"));
        assertTrue(BiliNavigator.validQuery("鱼".repeat(80)));
        assertTrue(BiliNavigator.validQuery("🐟".repeat(80)));
        assertFalse(BiliNavigator.validQuery("🐟".repeat(81)));
        assertFalse(BiliNavigator.validQuery("  "));
        assertFalse(BiliNavigator.validQuery(null));
        assertFalse(BiliNavigator.validQuery("词\n第二行"));
        assertFalse(BiliNavigator.validQuery("词\u2028第二行"));
        assertFalse(BiliNavigator.validQuery("词\ud800"));
    }
    @Test public void normalizeMatchesWhitespacePunctuationAndFullWidthCharacters(){
        assertEquals(BiliNavigator.normalize("《高等数学》教学视频｜３.０版"),
                BiliNavigator.normalize("高等数学 教学视频|3.0 版"));
        assertNotEquals(BiliNavigator.normalize("高等数学 上"),
                BiliNavigator.normalize("高等数学 下"));
    }
    @Test public void videoCodeMustBeginTheDescriptionAndBeDelimited(){
        String id="BV1a2b3c4D5E";
        assertEquals(id,BiliNavigator.videoId(id+" 视频简介"));
        assertEquals(id,BiliNavigator.videoId(id+"\n第二行"));
        assertEquals(id,BiliNavigator.videoId(id+"\u3000简介"));
        for(String unsafe:new String[]{null,"",id," "+id+" 标题","其他视频 "+id+" 相关链接",
                id+"X 伪造",id+"，文字","BV1a2b3c4D5 短","bv1a2b3c4D5E 小写"})
            assertNull(BiliNavigator.videoId(unsafe));
    }
    @Test public void onlyExpandTheCurrentFullVideoTitle(){
        String title="《公开课》3.0";
        assertTrue(BiliNavigator.expander("互动视频，"+title+"，展开",title));
        assertTrue(BiliNavigator.expander(title+"，展开",title));
        assertFalse(BiliNavigator.expander("其他"+title+"，展开",title));
        assertFalse(BiliNavigator.expander(title+"，收起",title));
        assertFalse(BiliNavigator.expander(title+"（下），展开",title));
    }
}
