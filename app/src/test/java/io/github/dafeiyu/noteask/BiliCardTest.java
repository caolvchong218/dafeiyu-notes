package io.github.dafeiyu.noteask;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public final class BiliCardTest {
    private static final String BV="BV1B7411m7LV",OTHER="BV17m421j7ad";
    private static final String URL="https://www.bilibili.com/video/"+BV;
    private static final String TITLE="零门槛看懂《复联5》！两万字讲透《复联4》后33部影视剧！进影院前必看！";
    private static BiliSearch.Page page(BiliSearch.Hit... hits){return new BiliSearch.Page(Arrays.asList(hits),false);}
    private static final BiliCard.Lookup NEVER=(q,p)->{throw new AssertionError("unexpected network search");};
    private static final BiliCard.Player NONE=url->{throw new AssertionError("unexpected video resolution");};

    @Test public void genericPreviewIsRecognizedLocallyButNeverSearched(){
        for(String prefix:new String[]{"[QQ小程序]","[小程序]","【QQ小程序】"}){
            assertTrue(BiliCard.accepts(prefix+TITLE));
            assertEquals(TITLE,BiliCard.genericTitle(prefix+TITLE));
            assertTrue(BiliCard.reply(prefix+TITLE,NEVER,NONE).contains("补发"));
            assertTrue(BiliCard.reply(prefix+"某游戏：新的关卡",NEVER,NONE).contains("补发"));
        }
        assertEquals("",BiliCard.genericTitle("[哔哩哔哩]"+TITLE));
        for(String ordinary:new String[]{null,"","[QQ小程序]","[小程序]   ","仅供示例","哔哩哔哩很有趣",
                "看看这个[QQ小程序]标题","[小程序]任意\n附加信息","[QQ小程序]https://example.org/private",
                "未分享的标题","BV1B7411m7LV",URL})
            assertFalse(String.valueOf(ordinary),BiliCard.accepts(ordinary));
    }

    @Test public void confirmedTitleNeedsExactlyOneNormalizedMatch()throws Exception{
        for(String text:new String[]{"[哔哩哔哩]"+TITLE,"哔哩哔哩分享："+TITLE,"【"+TITLE+"】哔哩哔哩",
                "[QQ小程序]哔哩哔哩："+TITLE}){
            AtomicInteger calls=new AtomicInteger();
            assertEquals(BiliPlayer.url(BV),BiliCard.reply(text,(q,p)->{
                calls.incrementAndGet();assertEquals(TITLE,q);assertEquals(1,p);
                return page(new BiliSearch.Hit(OTHER,"不同的视频"),new BiliSearch.Hit(BV,
                        "零门槛看懂复联５ 两万字讲透复联４后３３部影视剧，进影院前必看"));
            },BiliPlayer::url));
            assertEquals(1,calls.get());
        }
    }

    @Test public void noGuessingOnNoMatchMultipleMatchesOrFailure(){
        String text="[哔哩哔哩]"+TITLE;
        assertTrue(BiliCard.reply(text,(q,p)->page(new BiliSearch.Hit(BV,TITLE+"番外")),NONE).contains("补发"));
        assertTrue(BiliCard.reply(text,(q,p)->page(new BiliSearch.Hit(BV,TITLE),new BiliSearch.Hit(OTHER,TITLE)),NONE).contains("补发"));
        assertTrue(BiliCard.reply(text,(q,p)->{throw new IOException("internal");},NONE).contains("补发"));
        for(String s:new String[]{"好友口令：1234","a@b.cn","查询电话 13800000000","未知分享…","省略的标题...",
                "作品\u202e标题","标题".repeat(41),"未知网站 https://example.org/video"})
            assertTrue(BiliCard.reply("[哔哩哔哩]"+s,NEVER,NONE).contains("补发"));
    }

    @Test public void acceptsOnlyKnownJsonLinkFieldsAndDirectLinks()throws Exception{
        for(String value:new String[]{
                "{\"meta\":{\"detail_1\":{\"title\":\"哔哩哔哩\",\"qqdocurl\":\""+URL.replace("/","\\/")+"\"}}}",
                "{\"meta\":{\"news\":{\"jumpUrl\":\""+URL+"\"}}}",
                "{\"tag\":\"哔哩哔哩\",\"jump_url\":\""+URL+"\"}",
                "[QQ小程序]"+URL,"[小程序]"+BV,"[哔哩哔哩]视频标题 "+URL}){
            assertTrue(value,BiliCard.accepts(value));
            assertEquals(BiliPlayer.url(BV),BiliCard.reply(value,NEVER,BiliPlayer::url));
        }
        String redirected=BiliCard.reply("{\"jump_url\":\"https://bili2233.cn/sample\"}",NEVER,
                value->BiliPlayer.url(value,link->URL+"?p=2"));
        assertEquals(BiliPlayer.url(URL+"?p=2"),redirected);
    }

    @Test public void refusesHiddenUrlsUnsupportedFieldsAndConflictingLinks(){
        for(String value:new String[]{"{\"url\":\""+URL+"\"}","{\"title\":\""+URL+"\"}",
                "[QQ小程序]{\"irrelevant\":\""+URL+"\"}","{\"meta\":{\"news\":{\"desc\":\""+URL+"\"}}}",
                "{\"jump_url\":\"https://bili2233.cn.evil.invalid/code\"}",
                "{\"jump_url\":\"text "+URL+"\"}","{\"jump_url\":\""+URL+"\",\"meta\":{\"news\":{\"jumpUrl\":\"https://b23.tv/test\"}}}",
                "{\"jump_url\":\""+URL+"\"} trailing", "{\"nested\":{\"jump_url\":\""+URL+"\"}}",
                "{\"x\":"+"[".repeat(200)+"0"+"]".repeat(200)+"}"}){
            assertFalse(value,BiliCard.accepts(value));
            assertFalse(value,BiliPlayer.accepts(value));
            assertTrue(BiliCard.reply(value,NEVER,NONE).contains("补发"));
        }
    }
}
