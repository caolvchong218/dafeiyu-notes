package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;

public final class JmRouteTest {
    @Test public void onlyDirectOwnerImports() throws Exception{
        JmRoute.Request mine=JmRoute.parse("自己","自己","JM4321",false);
        JmRoute.Request guest=JmRoute.parse("自己","访客","JM4321",false);
        assertTrue(mine.route.owner); assertFalse(guest.route.owner); assertFalse(guest.route.group);
        JmQueue.Row first=new JmQueue.Row("4321",true,mine.route);
        JmQueue.Row second=new JmQueue.Row("4321",true,guest.route);
        assertNotEquals(first.storage(),second.storage());
        JmQueue.Row restored=new JmQueue.Row(second.encode(JmQueue.READY,""));
        assertEquals("访客",restored.route.title); assertFalse(restored.route.owner);
        assertEquals(second.storage(),restored.storage());
    }
    @Test public void groupNeedsRealFlag(){
        for(String raw:new String[]{"小王: JM4","小王: @助手 JM4","小王: https://www.bilibili.com/video/BV1B7411m7LV",
                "小王: /搜BV 音乐","小王: [QQ小程序]视频标题","小王: @其他 /解析","小王:https://b23.tv/example"})
            assertNull(JmRoute.parse("自己","一群",raw,false));
        JmRoute.Request r=JmRoute.parse("自己","一群","[有人@我]小王: @助手 BV1B7411m7LV",false);
        assertEquals("BV1B7411m7LV",r.cmd);assertTrue(r.route.group);assertFalse(r.route.owner);
        assertEquals("一群",r.route.title);
        assertNull(JmRoute.parse("自己","自己","JM12",true));
        assertNull(JmRoute.parse("自己","一群","[有人@我]小王: /解析",true));
        assertEquals("https://b23.tv/abc",JmRoute.parse("自己","友人","https://b23.tv/abc",false).cmd);
    }
    @Test public void groupSessionsSeparateAndNeverUseOwnerRoute() throws Exception{
        JmRoute a=JmRoute.parse("自己","自己","[有人@我]小王: @助手 /搜BV 音乐",true).route;
        JmRoute b=JmRoute.parse("自己","自己","[有人@我]小李: @助手 /解析",true).route;
        assertFalse(a.owner); assertTrue(a.group);assertEquals(a.key(),b.key());assertNotEquals(a.session("bind"),b.session("bind"));
        JmQueue.Row r=new JmQueue.Row("321",true,b);
        JmQueue.Row restored=new JmQueue.Row(r.encode(JmQueue.READY,""));
        assertTrue(restored.route.group);assertFalse(restored.route.owner);
        assertEquals(r.storage(),restored.storage());
    }
}
