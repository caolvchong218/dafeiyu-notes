package io.github.dafeiyu.noteask;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class BiliSearchTest {
    private static JSONObject row(String id,String title)throws Exception{
        return new JSONObject().put("type","video").put("bvid",id).put("title",title);
    }
    private static JSONObject page(int number,JSONArray rows)throws Exception{
        return new JSONObject().put("code",0).put("data",new JSONObject().put("page",number)
                .put("pagesize",20).put("numPages",2).put("result",rows));
    }

    @Test public void parsesPublicMetadataAndKeepsOnlyVideos()throws Exception{
        JSONArray rows=new JSONArray()
                .put(row("BV1B7411m7LV","《<em class=\"keyword\">高等数学</em>》教学视频｜3.0版｜宋浩老师"))
                .put(row("BV1B7411m7LV","同一视频"))
                .put(row("BV17m421j7ad","直播间").put("type","live_room"))
                .put(row("BV12#","不可用"))
                .put(row("BV17m421j7ad","基础&nbsp;课&amp;例题&#x1f4d6; &#39;1&#39;\n\u202e练习"));
        BiliSearch.Page first=BiliSearch.parse(page(1,rows),1);
        assertTrue(first.more);assertEquals(2,first.hits.size());
        assertEquals("BV1B7411m7LV",first.hits.get(0).id);
        assertEquals("《高等数学》教学视频｜3.0版｜宋浩老师",first.hits.get(0).title);
        assertEquals("基础 课&例题📖 '1' 练习",first.hits.get(1).title);
        assertFalse(BiliSearch.parse(page(2,rows),2).more);
        assertFalse(BiliSearch.parse(page(1,new JSONArray()),1).more);
    }

    @Test public void honorsTotalsAndNoResults()throws Exception{
        JSONArray rows=new JSONArray().put(row("BV1B7411m7LV","高等数学"));
        JSONObject root=page(2,rows),data=root.getJSONObject("data");
        data.remove("numPages");
        data.put("numResults",41);assertTrue(BiliSearch.parse(root,2).more);
        data.put("numResults",40);assertFalse(BiliSearch.parse(root,2).more);
        data.put("numResults",0).put("result",JSONObject.NULL);
        assertTrue(BiliSearch.parse(root,2).hits.isEmpty());
    }

    @Test public void refusesLoginChallengesAndUnexpectedResults()throws Exception{
        for(int status:new int[]{-101,-352,-403,-412,-509,403,412,429}){
            JSONObject root=new JSONObject().put("code",status).put("message","raw query and data");
            IOException error=assertThrows(IOException.class,()->BiliSearch.parse(root,1));
            assertFalse(error.getMessage().contains("raw"));
            assertTrue(error.getMessage().contains("登录")||error.getMessage().contains("验证"));
        }
        JSONObject challenge=page(1,new JSONArray());
        challenge.getJSONObject("data").put("v_voucher","untrusted");
        assertThrows(IOException.class,()->BiliSearch.parse(challenge,1));
        assertThrows(IOException.class,()->BiliSearch.parse(new JSONObject(),1));
        assertThrows(IOException.class,()->BiliSearch.parse(page(2,new JSONArray()),1));
        assertThrows(IOException.class,()->BiliSearch.parse(page(1,new JSONArray().put(row("invalid","一"))),1));
    }

    @Test public void queryCannotInjectAHostOrPage()throws Exception{
        URI link=URI.create(BiliSearch.url("高等数学 &page=10#2",3));
        assertEquals("api.bilibili.com",link.getHost());assertEquals("https",link.getScheme());
        assertEquals("/x/web-interface/search/type",link.getPath());
        assertNull(link.getFragment());assertTrue(link.getRawQuery().endsWith("&page=3&search_type=video"));
        assertFalse(link.getRawQuery().contains("&page=10"));
        assertEquals(3,link.getRawQuery().split("&").length);
        for(String q:Arrays.asList(null,"","　","a\nb","a\u2028b","a\u0000","字".repeat(81),"\ud800"))
            assertThrows(IOException.class,()->BiliSearch.url(q,1));
        assertThrows(IOException.class,()->BiliSearch.url("查询",0));
        assertThrows(IOException.class,()->BiliSearch.url("查询",1001));
    }

    @Test public void longTitlesRetainDecodedUnicodeAndLastCharacters()throws Exception{
        String body="🌙".repeat(300);
        String raw="<em>导读</em>&nbsp;"+body+"\n\u202e终章&#x1f4d6;";
        BiliSearch.Page result=BiliSearch.parse(page(1,new JSONArray().put(row("BV1B7411m7LV",raw))),1);
        assertEquals("BV1B7411m7LV",result.hits.get(0).id);
        assertEquals("导读 "+body+" 终章📖",result.hits.get(0).title);
    }

    @Test public void oversizedResponsesAndInvalidTitlesAreStillRejected()throws Exception{
        String max="长".repeat(4094)+"🌙";
        JSONArray rows=new JSONArray().put(row("BV1B7411m7LV",max))
                .put(row("BV17m421j7ad",max+"尾")).put(row("BV1000000000","异常\ud800"));
        BiliSearch.Page result=BiliSearch.parse(page(1,rows),1);
        assertEquals(1,result.hits.size());assertEquals(max,result.hits.get(0).title);
        assertEquals("课程",BiliSearch.read(new ByteArrayInputStream("课程".getBytes(StandardCharsets.UTF_8))));
        assertThrows(IOException.class,()->BiliSearch.read(new ByteArrayInputStream(new byte[1024*1024+1])));
    }
}
