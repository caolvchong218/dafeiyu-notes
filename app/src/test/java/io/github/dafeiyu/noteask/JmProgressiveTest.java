package io.github.dafeiyu.noteask;

import org.json.*;
import org.junit.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class JmProgressiveTest {
    private JSONObject many(int size,String number)throws Exception{
        var refs=new JSONArray();for(int n=0;n<size;n++)refs.put(new JSONObject().put("id",String.valueOf(20000+n)).put("sort",n==27?26:n));
        return new JSONObject().put("id",number).put("series_id","20000").put("name","fixture").put("series",refs);
    }
    @Test public void bookAndChildrenShareOneStableDirectory()throws Exception{
        var root=JmSource.selection("20000",many(48,"20000"));
        assertEquals(48,root.ids.size());assertEquals("20027",root.ids.get(27));
        var part=root.local("20000");assertEquals(List.of("20000"),part.ids);
        JmSeries d=part.directory("20000");assertEquals(48,d.ids.size());
        var child=JmSource.selection("20027",many(48,"20027")).local("20027");
        assertEquals(List.of("20027"),child.ids);assertEquals(d.ids,child.directory("20027").ids);
        assertThrows(IOException.class,()->child.local("50001"));
        assertEquals(2,JmSeries.DEFAULT_INITIAL);
        assertEquals(List.of("20001"),d.initialExtras("20000",JmSeries.MANUAL,JmSeries.DEFAULT_INITIAL));
        assertTrue(d.initialExtras("20027",JmSeries.MANUAL,5).isEmpty());
        assertTrue(d.initialExtras("20000",JmSeries.AUTO,5).isEmpty());
        assertTrue(d.initialExtras("20000",JmSeries.REQUESTED,5).isEmpty());
    }
    @Test public void independentInitialBatchAndReadingSwitch(){
        var d=new JmSeries("1",List.of("1","2","3","4","5","6"));
        assertTrue(d.initialExtras("1",JmSeries.MANUAL,0).isEmpty());
        assertEquals(List.of("2","3"),d.initialExtras("1",JmSeries.MANUAL,3));
        assertEquals(List.of("2","3","4","5"),d.initialExtras("1",JmSeries.MANUAL,50));
        assertTrue(new JmSeries("1",List.of("1")).initialExtras("1",JmSeries.MANUAL,5).isEmpty());
        assertEquals("3",d.preload("2",0,240,true));
        assertEquals("",d.preload("2",239,240,false));
        assertEquals("",d.preload("6",0,40,true));
        assertEquals("5",d.preload("4",0,1,true));
    }
    @Test public void readAheadOnOpenHasOneSuccessor(){
        var d=new JmSeries("10",List.of("10","42","2"));
        assertEquals("42",d.preload("10",0,104,true));assertEquals("42",d.preload("10",50,104,true));assertEquals("42",d.preload("10",51,104,true));
        assertEquals("",d.preload("10",51,104,false));assertEquals("2",d.preload("42",1,3,true));
        assertEquals("",d.preload("2",31,32,true));assertEquals("",d.preload("99",1,3,true));
        assertEquals("",d.preload("10",0,0,true));assertEquals("",d.preload("10",5,5,true));
        assertEquals("10",d.adjacent("42",-1));assertEquals("",d.adjacent("10",-1));
        assertEquals("2",d.adjacent("42",1));assertEquals("",d.adjacent("2",1));
    }
    @Test public void placeholdersDoNotHitWholeBookTaskLimits()throws Exception{
        var s=JmSource.selection("20000",many(900,"20000")).local("20000");
        assertEquals(900,s.all.size());assertEquals(1,s.ids.size());
        assertEquals(s.all,JmSeries.decode(s.owner,JmSeries.join(s.all)).ids);
        assertThrows(UnsupportedOperationException.class,()->s.all.add("5"));
        assertThrows(IOException.class,()->JmSource.selection("20000",many(5001,"20000")));
        for(String broken:List.of("abc","123,123","1,","0","12,34,-3","1 2"))assertNull(JmSeries.decode("1",broken));
    }
    @Test public void orderedPageReadsOverlapAndEndCleanly()throws Exception{
        var second=new CountDownLatch(1);
        try(var stream=new JmPageStream(104,n->{
            try{
                if(n==0&&!second.await(4,TimeUnit.SECONDS))throw new IOException();
                if(n==1)second.countDown();
            }catch(InterruptedException e){throw new InterruptedIOException();}
            return new byte[]{(byte)n};
        })){
            for(int i=0;i<104;i++)assertEquals(i,stream.next()[0]);
            assertThrows(EOFException.class,stream::next);
        }
    }
    @Test public void failuresStopAtTheirPage()throws Exception{
        try(var stream=new JmPageStream(10,n->{if(n==1)throw new IOException("page2");return new byte[1];})){
            assertEquals(1,stream.next().length);
            assertEquals("page2",assertThrows(IOException.class,stream::next).getMessage());
        }
    }
    @Test public void directRedirectAndMixedRowsStillResolve()throws Exception{
        assertEquals("123",JmSearch.parse(new JSONObject().put("redirect_aid","123"),1).hits.get(0).id);
        var rows=new JSONArray().put(JSONObject.NULL).put(new JSONObject().put("id","432").put("name","示例"));
        assertEquals(1,JmSearch.parse(new JSONObject().put("content",rows),1).hits.size());
        assertThrows(IOException.class,()->JmSearch.parse(new JSONObject().put("content",new JSONArray().put(new JSONObject())),1));
    }
    @Test public void queuePrioritySurvivesTheProcess(){
        var root=new JmQueue.Row("1",false);
        var manual=new JmQueue.Row("2",false);manual.origin=JmSeries.REQUESTED;
        var auto=new JmQueue.Row("3",false);auto.origin=JmSeries.AUTO;
        assertTrue(JmQueue.priority(manual)<JmQueue.priority(root));
        assertTrue(JmQueue.priority(root)<JmQueue.priority(auto));
        try{assertEquals(JmSeries.AUTO,new JmQueue.Row(auto.encode(JmQueue.WAIT,"")).origin);}
        catch(Exception e){throw new AssertionError(e);}
    }
}
