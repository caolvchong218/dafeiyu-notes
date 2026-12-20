package io.github.dafeiyu.noteask;
import static org.junit.Assert.*;
import org.junit.Test;

public final class JmGroupAiTest {
    private final JmRoute chat=JmRoute.parse("自己","测试群","[有人@我]同学: @伴读 早上好",false).route;
    @Test public void onlyPlainMentionedQuestions(){
        assertTrue(JmGroupAi.accepts(chat,"如何理解定积分？"));
        assertFalse(JmGroupAi.accepts(JmRoute.OWNER,"如何理解定积分？"));
        assertFalse(JmGroupAi.accepts(JmRoute.parse("自己","朋友","早上好",false).route,"早上好"));
        for(String s:new String[]{"JM12345","/解析","BV17m421j7ad","/搜BV 题目","[QQ小程序]标题",
                "我的验证码：123456","密码=example","https://b23.tv/example","/换一批","/unknown",""})
            assertFalse(s,JmGroupAi.accepts(chat,s));
    }
    @Test public void noHistoryOrToolAccess()throws Exception{
        var payload=JmGroupAi.payload("deepseek-chat"," 简要介绍极限 ");
        var m=payload.getJSONArray("messages");
        assertEquals(2,m.length());assertEquals("简要介绍极限",m.getJSONObject(1).getString("content"));
        assertFalse(payload.has("tools"));assertFalse(payload.getBoolean("stream"));
        assertFalse(payload.toString().contains("测试群"));
    }
    @Test public void onlyGroupQuestionsCarryTheBeastflyPersona()throws Exception{
        var request=JmGroupAi.payload("deepseek-chat","你是谁");
        var system=request.getJSONArray("messages").getJSONObject(0);
        assertEquals("system",system.getString("role"));
        assertTrue(system.getString("content").contains("冲锋的兽蝇"));
        assertFalse(system.getString("content").contains("大肥鱼伴读"));
        assertEquals("disabled",request.getJSONObject("thinking").getString("type"));
        assertFalse(JmTranslation.body("deepseek-chat",new org.json.JSONObject()).toString().contains("兽蝇"));
        assertFalse(ApiProtocol.question("我的笔记","请解释").contains("兽蝇"));
    }
    @Test public void capAndFilterOutput(){
        assertEquals("五",JmGroupAi.compact("  五  "));
        assertEquals("",JmGroupAi.compact("密码：example"));
        assertTrue(JmGroupAi.compact("好".repeat(319)+"🎼").length()<=320);
        assertFalse(JmGroupAi.compact("测试[CQ:at,qq=12]").contains("[CQ:"));
    }
}
