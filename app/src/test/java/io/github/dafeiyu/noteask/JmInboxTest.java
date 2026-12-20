package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
public class JmInboxTest {
    @Test public void precise(){
        assertEquals("123",JmInbox.code("JM123",false));
        assertEquals("123",JmInbox.code("/jm 123",false));
        assertEquals("test",JmInbox.code("JM测试",false));
        assertEquals("123",JmInbox.code("123",true));
        for(String s:new String[]{"123","你好 JM123","JM 001","JM123，谢谢","JM12\nJM13","JM/123","JM１","JM0","JM1234567890123","JM123.pdf","https://example.org","JM../1",null})
            assertEquals("",JmInbox.code(s,false));
    }
    @Test public void notices(){
        assertEquals("99",JmInbox.parse("大号","大号","JM99",null,false));
        assertEquals("99",JmInbox.parse("大号","大号(2条新消息)","大号: JM99","JM99",false));
        assertEquals("test",JmInbox.parse("大号","大号（3条消息）","","JM测试",false));
        assertEquals("",JmInbox.parse("大号","大号","JM99","JM98",false));
        assertEquals("",JmInbox.parse("大号","大号","JM99","消息已隐藏",false));
        assertEquals("",JmInbox.parse("大号","大号","JM99",null,true));
        assertEquals("",JmInbox.parse("大号","大号","小号: JM99",null,false));
        assertEquals("",JmInbox.parse("大号","其他","JM99",null,false));
    }
    @Test public void times(){
        assertTrue(JmInbox.fresh(5000,4000,5000));
        assertFalse(JmInbox.fresh(4000,4000,5000));
        assertFalse(JmInbox.fresh(5000,4000,140000));
        assertFalse(JmInbox.fresh(9000,4000,5000));
    }
    @Test public void persistenceAndLimits()throws Exception{
        var r=new JmQueue.Row("123",true);
        assertTrue(JmQueue.eligible(null,0,false));
        assertFalse(JmQueue.eligible(null,JmQueue.LIMIT,true));
        assertFalse(JmQueue.eligible(r,0,true));
        var published=new JmQueue.Row(r.encode(JmQueue.READY,""));
        assertFalse(JmQueue.eligible(published,0,true));
        var failed=new JmQueue.Row(r.encode(JmQueue.FAIL,"错"));
        assertFalse(JmQueue.eligible(failed,0,false));
        assertTrue(JmQueue.eligible(failed,0,true));
        assertTrue(failed.remote);assertEquals(r.token,failed.token);
        assertThrows(IllegalArgumentException.class,()->new JmQueue.Row("../ab",true));
        assertThrows(Exception.class,()->new JmQueue.Row(r.encode("","").replace(r.token,"../../test")));
    }
    @Test public void noReplay(){
        assertFalse(JmDelivery.retryable("已完成"));
        assertFalse(JmDelivery.retryable("等待桌面空闲"));
        assertTrue(JmDelivery.retryable("待核对"));
    }
}
