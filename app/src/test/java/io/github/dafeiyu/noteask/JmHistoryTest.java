package io.github.dafeiyu.noteask;

import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class JmHistoryTest {
    private static JmQueue.Row state(JmQueue.Row row,String state)throws Exception{
        return new JmQueue.Row(row.encode(state,""));
    }

    @Test public void onlyTerminalDownloadsAndAcknowledgedDeliveriesCanBeHidden()throws Exception{
        var local=new JmQueue.Row("10",false);
        var remote=new JmQueue.Row("11",true);
        assertFalse(JmHistory.terminal(local,true));
        assertFalse(JmHistory.terminal(state(local,"future-state"),true));
        assertTrue(JmHistory.terminal(state(local,JmQueue.READY),false));
        assertTrue(JmHistory.terminal(state(local,JmQueue.FAIL),false));
        assertTrue(JmHistory.terminal(state(remote,JmQueue.CANCEL),false));
        var delivery=state(remote,JmQueue.READY);
        assertFalse(JmHistory.terminal(delivery,false));
        assertTrue(JmHistory.terminal(delivery,true));
    }

    @Test public void confirmationDoesNotSweepUpLaterWorkOrPendingDeliveries()throws Exception{
        var done=state(new JmQueue.Row("1",false),JmQueue.READY);
        var waiting=new JmQueue.Row("2",false);
        var failed=state(new JmQueue.Row("3",false),JmQueue.FAIL);
        var retry=state(new JmQueue.Row("3",false),JmQueue.READY);
        var added=state(new JmQueue.Row("4",false),JmQueue.READY);
        var pending=state(new JmQueue.Row("5",true),JmQueue.READY);
        var snapshot=List.of(done,waiting,failed,pending);
        var current=List.of(done,state(waiting,JmQueue.READY),retry,added,pending);
        var hidden=JmHistory.changes(snapshot,current,Map.of(),r->JmHistory.terminal(r,false));
        assertEquals(Map.of(done.storage(),done.token),hidden);
        assertTrue(JmHistory.changes(snapshot,current,hidden,r->JmHistory.terminal(r,false)).isEmpty());
        assertFalse(JmQueue.eligible(done,0,true));
        assertTrue(JmQueue.eligible(failed,0,true));
    }

    @Test public void hidesOnlyTheSelectedRequestAndKeepsTheSameNumberOnOtherRoutes()throws Exception{
        var group=JmRoute.parse("自己","一群","[有人@我]小王: @助手 /解析",true).route;
        var shared=state(new JmQueue.Row("321",true,group),JmQueue.READY);
        var local=state(new JmQueue.Row("321",false),JmQueue.READY);
        var all=List.of(shared,local);
        var hidden=JmHistory.changes(List.of(local),all,Map.of(),r->true);
        assertTrue(JmHistory.isHidden(hidden,state(local,JmQueue.READY)));
        assertFalse(JmHistory.isHidden(hidden,shared));
        assertFalse(JmHistory.isHidden(hidden,state(new JmQueue.Row("321",false),JmQueue.READY)));
        assertSame(local,JmHistory.ready(all,"321"));
        assertSame(shared,JmHistory.ready(List.of(shared),"321"));
        assertNull(JmHistory.ready(all,"322"));
        assertNull(JmHistory.ready(List.of(state(local,JmQueue.FAIL)),"321"));
    }
}
