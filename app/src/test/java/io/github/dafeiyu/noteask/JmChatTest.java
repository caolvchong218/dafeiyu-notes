package io.github.dafeiyu.noteask;

import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public final class JmChatTest {
    private static JmSearch.Page page(int start,int count,boolean more){
        List<JmSearch.Hit> hits=new ArrayList<>();
        for(int i=0;i<count;i++)hits.add(new JmSearch.Hit(String.valueOf(start+i),"第 "+(start+i)+" 项"));
        return new JmSearch.Page(hits,more);
    }

    @Test public void syntaxAndVideo(){
        for(String s:Arrays.asList("/搜 关键词","/搜索 名称","/模糊搜　山水","/换一批","BV1abcd12345",
                "https://www.bilibili.com/video/BV1abcd12345?p=3","https://b23.tv/test"))
            assertTrue(s,JmChat.accepts(s));
        for(String s:Arrays.asList(null,"","/搜","/搜 字","/搜 a\nb","/换一批\n/搜 中文",
                "随口一说 /搜 名称","/搜 https://invalid.example/","/换一批 x","JM12345","/搜 "+"a".repeat(81)))
            assertFalse(s,JmChat.accepts(s));
        assertEquals("https://player.bilibili.com/player.html?bvid=BV1abcd12345&p=3&autoplay=1",
                JmChat.respond("one","https://www.bilibili.com/video/BV1abcd12345?p=3"));
    }

    @Test public void continuationKeepsExtraRowsAndDeduplicates(){
        AtomicInteger calls=new AtomicInteger();
        JmChat.Conversation c=new JmChat.Conversation((q,p,fuzzy)->{
            assertEquals("测试名称",q);assertTrue(fuzzy);assertEquals(calls.incrementAndGet(),p);
            return p==1?page(100,18,true):page(116,10,false);
        },()->1L);
        String a=c.reply("a","/模糊搜 测试名称");
        assertTrue(a.contains("JM100 "));assertTrue(a.contains("JM107 "));assertFalse(a.contains("JM108 "));
        assertTrue(c.reply("a","/换一批").contains("JM115 "));assertEquals(1,calls.get());
        String b=c.reply("a","/换一批");
        assertTrue(b.contains("JM116 "));assertTrue(b.contains("JM123 "));assertFalse(b.contains("JM124 "));
        assertEquals(2,calls.get());
        String last=c.reply("a","/换一批");
        assertTrue(last.contains("JM125 "));assertFalse(last.contains("/换一批"));
        assertTrue(c.reply("a","/换一批").contains("最后一批"));assertEquals(2,calls.get());
    }

    @Test public void onlyOneBindingAndTenMinuteLifetime(){
        AtomicLong clock=new AtomicLong(100);
        JmChat.Conversation c=new JmChat.Conversation((q,p,fuzzy)->page(100,24,false),clock::get);
        c.reply("a","/搜 示例");clock.addAndGet(599999);
        assertTrue(c.reply("a","/换一批").contains("JM108 "));
        clock.addAndGet(600000);
        assertTrue(c.reply("a","/换一批").contains("请先"));
        c.reply("a","/搜 示例");assertTrue(c.reply("b","/换一批").contains("请先"));
        assertTrue(c.reply("a","/换一批").contains("请先"));
        assertTrue(c.reply("","/搜 示例").contains("确认接收账号"));
    }

    @Test public void replacementFailureDoesNotExposeEarlierResultsOrException(){
        JmChat.Conversation c=new JmChat.Conversation((q,p,fuzzy)->{
            if(q.equals("隐私消息"))throw new IOException("隐私消息 https://invalid.example/");
            if(q.equals("格式错误"))throw new IllegalStateException("隐私消息");
            return page(100,20,false);
        },()->1L);
        c.reply("a","/搜 正常");
        assertEquals("搜索暂时不可用，请稍后重试。",c.reply("a","/搜 隐私消息"));
        assertTrue(c.reply("a","/换一批").contains("请先"));
        assertFalse(c.reply("a","/搜 格式错误").contains("隐私消息"));
    }

    @Test public void allEightLongTitlesRetainIdsUnicodeAndEndingsAcrossBatches(){
        String body="字".repeat(16)+"🎨"+"长".repeat(1000);
        JmChat.Conversation c=new JmChat.Conversation((q,p,fuzzy)->{
            List<JmSearch.Hit> hits=new ArrayList<>();
            for(int i=0;i<9;i++)hits.add(new JmSearch.Hit("12345678901"+i,
                    "甲\n乙\u202e"+body+" 结尾"+i+"🌙"));
            return new JmSearch.Page(hits,false);
        },()->1L);
        String reply=c.reply("a","/搜 名称");
        String[] lines=reply.split("\n");
        assertEquals(10,lines.length);assertEquals("搜索结果 · 第 1 批",lines[0]);
        for(int i=0;i<8;i++)assertEquals("JM12345678901"+i+" 甲 乙 "+body+" 结尾"+i+"🌙",lines[i+1]);
        assertTrue(lines[9].endsWith("/换一批"));assertFalse(reply.contains("JM123456789018"));
        assertFalse(reply.contains("\u202e"));
        assertFalse(reply.codePoints().anyMatch(n->n>=0xd800&&n<=0xdfff));
        String[] next=c.reply("a","/换一批").split("\n");
        assertEquals(3,next.length);assertEquals("搜索结果 · 第 2 批",next[0]);
        assertEquals("JM123456789018 甲 乙 "+body+" 结尾8🌙",next[1]);
        assertFalse(next[2].contains("/换一批"));
    }

    @Test public void videoTitlesAreAlsoCompleteBeforeTransportSplitsMessages(){
        String body="数学题".repeat(100)+"🧮";
        List<BiliSearch.Hit> hits=new ArrayList<>();
        for(int i=0;i<9;i++)hits.add(new BiliSearch.Hit("BV"+(1000000000L+i),body+"\r\n第"+i+"讲📚"));
        JmChat.Conversation c=new JmChat.Conversation((q,p,f)->page(1,0,false),
                (q,p)->new BiliSearch.Page(hits,false),()->1L);
        String[] first=c.reply("a","/搜BV 数学").split("\n");
        assertEquals(10,first.length);
        for(int i=0;i<8;i++)assertEquals("BV"+(1000000000L+i)+" "+body+" 第"+i+"讲📚",first[i+1]);
        assertTrue(first[9].endsWith("/BV换一批"));
        String[] second=c.reply("a","/BV换一批").split("\n");
        assertEquals(3,second.length);assertEquals("BV1000000008 "+body+" 第8讲📚",second[1]);
        assertFalse(second[2].contains("/BV换一批"));
    }

    @Test public void boundedCallsWhenPagesRepeat(){
        AtomicInteger calls=new AtomicInteger();
        JmChat.Conversation c=new JmChat.Conversation((q,p,fuzzy)->{
            calls.incrementAndGet();return page(100,1,true);
        },()->1L);
        assertTrue(c.reply("a","/搜 示例").contains("JM100 "));assertEquals(2,calls.get());
        assertFalse(c.reply("a","/换一批").contains("JM100 "));assertEquals(4,calls.get());
    }

    private static BiliSearch.Page videos(int start,int count,boolean more){
        List<BiliSearch.Hit> hits=new ArrayList<>();
        for(int i=start;i<start+count;i++)hits.add(new BiliSearch.Hit("BV"+(1000000000L+i),"视频 "+i));
        return new BiliSearch.Page(hits,more);
    }

    @Test public void sourceAliasesAndCaseAreUnambiguous(){
        for(String s:Arrays.asList("/搜BV 高等数学","/搜bv 高数","/搜B站 高数","/搜b站 高等数学",
                "/BV换一批","/bv换一批","/B站换一批","/b站换一批","/搜jm 作品","/搜JM　作品","/jM换一批"))
            assertTrue(s,JmChat.accepts(s));
        for(String s:Arrays.asList("/搜BV","/搜BV  ","/搜BV 高","/搜BV https://invalid.example/",
                "/换一批BV","/B站换一批 热门","/JM换一批\n/搜BV 标题","/搜BVJM 测试"))
            assertFalse(s,JmChat.accepts(s));
        assertEquals(JmChat.respond("old","BV1abcd12345"),JmChat.respond(null,"new","BV1abcd12345"));
    }

    @Test public void privateAndGroupCursorsRemainSeparateAcrossBothSources(){
        AtomicInteger jm=new AtomicInteger(),bv=new AtomicInteger();
        JmChat.Sessions conversations=new JmChat.Sessions((q,p,f)->{
            jm.incrementAndGet();return page(q.equals("甲方")?100:200,16,false);
        },(q,p)->{
            bv.incrementAndGet();return videos((q.equals("甲方")?0:100)+(p-1)*20,20,p<2);
        },()->100L);
        for(String key:Arrays.asList("private","group:user")){
            String q=key.equals("private")?"甲方":"乙方";
            assertTrue(conversations.reply(key,"/搜JM "+q,null).contains(key.equals("private")?"JM100 ":"JM200 "));
            assertTrue(conversations.reply(key,"/搜b站 "+q,null).contains(key.equals("private")?"BV1000000000 ":"BV1000000100 "));
        }
        assertTrue(conversations.reply("private","/bv换一批",null).contains("BV1000000008 "));
        assertTrue(conversations.reply("group:user","/B站换一批",null).contains("BV1000000108 "));
        assertTrue(conversations.reply("group:user","/换一批",null).contains("JM208 "));
        assertTrue(conversations.reply("private","/jm换一批",null).contains("JM108 "));
        assertEquals(2,jm.get());assertEquals(2,bv.get());
        String cross=conversations.reply("private","/BV换一批",null);
        assertTrue(cross.contains("BV1000000016 "));assertTrue(cross.contains("BV1000000023 "));
        assertFalse(cross.contains("BV1000000024 "));assertEquals(3,bv.get());
        assertTrue(conversations.reply("group:other","/BV换一批",null).contains("请先"));
        conversations.clear();assertTrue(conversations.reply("private","/BV换一批",null).contains("请先"));
    }

    @Test public void translateOnlyDisplayedTitlesAndPreserveFullTranslationOrOriginal(){
        List<JmSearch.Hit> items=new ArrayList<>();
        items.add(new JmSearch.Hit("100","高等数学"));
        for(int i=1;i<12;i++)items.add(new JmSearch.Hit(String.valueOf(100+i),"星の歌 "+i+"あ".repeat(24)));
        JmChat.Sessions s=new JmChat.Sessions((q,p,f)->new JmSearch.Page(items,false),
                (q,p)->videos(0,8,false),()->0L);
        String result=s.reply("one","/搜 示例",titles->{
            assertEquals(7,titles.size());assertTrue(titles.get(6).contains("あ".repeat(24)));
            List<String> mapped=new ArrayList<>();
            for(int i=1;i<8;i++)mapped.add("星辰之歌 "+i+"歌".repeat(80)+"🎨\t\u202e译名尾"+i);
            return mapped;
        });
        String[] lines=result.split("\n");
        assertEquals(10,lines.length);assertEquals("JM100 高等数学",lines[1]);
        for(int i=1;i<8;i++)assertEquals("JM"+(100+i)+" 星辰之歌 "+i+"歌".repeat(80)+"🎨 译名尾"+i,lines[i+1]);
        assertFalse(result.contains("JM108"));
        String next=s.reply("one","/换一批",titles->{assertEquals(4,titles.size());throw new IllegalStateException();});
        String[] originals=next.split("\n");
        assertEquals(6,originals.length);
        for(int i=8;i<12;i++)assertEquals("JM"+(100+i)+" 星の歌 "+i+"あ".repeat(24),originals[i-7]);
        String chinese=s.reply("one","/搜bv 示例",titles->{fail("Chinese video titles should skip translation");return titles;});
        assertTrue(chinese.contains("BV1000000000 视频 0"));
    }

    @Test public void oneSourceCanExpireOrBeReplacedWithoutAffectingTheOther(){
        AtomicLong time=new AtomicLong(100);
        JmChat.Sessions s=new JmChat.Sessions((q,p,f)->page(100,25,false),(q,p)->{
            if("失败".equals(q))throw new IOException("secret text");
            return videos(0,17,false);
        },time::get);
        s.reply("key","/搜BV 课程",null);time.addAndGet(500000);
        s.reply("key","/搜 作品",null);time.addAndGet(100000);
        assertTrue(s.reply("key","/BV换一批",null).contains("请先"));
        assertTrue(s.reply("key","/换一批",null).contains("JM108 "));
        s.reply("key","/搜BV 课程",null);
        assertFalse(s.reply("key","/搜BV 失败",null).contains("secret"));
        assertTrue(s.reply("key","/BV换一批",null).contains("请先"));
        assertTrue(s.reply("key","/换一批",null).contains("JM116 "));
    }

    @Test public void fiveRecentBindingsOnlyAndNoGlobalNetworkLock()throws Exception{
        java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch released=new java.util.concurrent.CountDownLatch(1);
        JmChat.Sessions s=new JmChat.Sessions((q,p,f)->{
            if("等待".equals(q)){
                entered.countDown();
                try{if(!released.await(4,java.util.concurrent.TimeUnit.SECONDS))throw new IOException();}
                catch(InterruptedException e){throw new IOException();}
            }
            return page(100,24,false);
        },(q,p)->videos(10,20,false),()->0L);
        java.util.concurrent.ExecutorService workers=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            var first=workers.submit(()->s.reply("one","/搜 等待",null));
            assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
            var second=workers.submit(()->s.reply("two","/搜BV 课程",null));
            assertTrue(second.get(2,java.util.concurrent.TimeUnit.SECONDS).contains("BV1000000010 "));
            released.countDown();
            assertTrue(first.get(2,java.util.concurrent.TimeUnit.SECONDS).contains("JM100 "));
        }finally{released.countDown();workers.shutdownNow();}
        for(int i=3;i<=6;i++)s.reply("user"+i,"/搜 示例",null);
        assertTrue(s.reply("two","/B站换一批",null).contains("BV1000000018 "));
        assertTrue(s.reply("one","/换一批",null).contains("请先"));
    }
}
