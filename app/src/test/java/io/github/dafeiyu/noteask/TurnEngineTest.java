package io.github.dafeiyu.noteask;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class TurnEngineTest {
    static final String URL="https://api.deepseek.com/chat/completions";
    static final String QUESTION="我的问题是求校正值。";
    static final String SELECTION="[第2页] 〔读者批注〕19，样本 BIRCH91";
    static class Wire extends ApiClient {
        final ArrayDeque<String> steps;
        final ArrayList<JSONObject> requests=new ArrayList<>();
        Wire(String... events){steps=new ArrayDeque<>(List.of(events));}
        @Override String run(String endpoint,String key,JSONObject req,Listener out)throws Exception{
            requests.add(new JSONObject(req.toString()));tools.clear();thinking.setLength(0);
            String event=steps.removeFirst();
            if(event.equals("overflow")){out.chunk("丢弃","");throw new ContextOverflow();}
            if(event.equals("cancel")){cancel();throw new InterruptedException();}
            if(event.equals("tool")){
                out.chunk("正在查资料","思路");
                thinking.append("思路");
                for(String[] d:new String[][]{{"read_","{\"pa"},{"pages","ges\":[257],\"image\":true}"}}){
                    JSONObject fn=new JSONObject().put("name",d[0]).put("arguments",d[1]);
                    var chunk=new JSONObject().put("index",0).put("function",fn);
                    if(tools.isEmpty())chunk.put("id","lookup");
                    receiveTools(new JSONObject().put("tool_calls",new JSONArray().put(chunk)));
                }
                return "tool_calls";
            }
            out.chunk(event.equals("length")?"半句":"完毕","");
            return event;
        }
    }
    static class Run {
        Wire wire;TurnEngine engine;
        StringBuilder result=new StringBuilder();AtomicInteger resets=new AtomicInteger();
        Run(ReadingPlanTest.Book source,JSONArray history,String... events){
            wire=new Wire(events);
            engine=new TurnEngine(wire,URL,"test","deepseek-flash","high","prompt",history,List.of(),
                ApiProtocol.question(SELECTION,QUESTION),QUESTION,SELECTION,()->source,x->{},
                (delta,t)->result.append(delta),()->{resets.incrementAndGet();result.setLength(0);});
        }
    }
    static JSONArray longChat()throws Exception{
        var chat=new JSONArray();
        for(int i=0;i<120;i++){
            String q=i==0?"更正，以后请用 DELTA84 的符号。":i==87?"今天提到主题 NARWHAL6":"短问题 "+i;
            var turn=new JSONObject().put("role","user").put("content",q);
            if(i==3)turn.put("attachments",new JSONArray().put(new JSONObject().put("name","EARLY-SECRET")));
            chat.put(turn);chat.put(new JSONObject().put("role","assistant").put("content","reply-"+i+" "+"先前推导".repeat(490)));
        }
        return chat;
    }
    @Test public void compactionKeepsCorrectionsAndRelevantMessagesAndDoesNotMutateLocal()throws Exception{
        var h=longChat();String original=h.toString();assertTrue(original.length()>180000);
        var compact=TurnEngine.compact(h,"还记得 NARWHAL6 吗？",17600,false).toString();
        assertTrue(compact.contains("DELTA84"));assertTrue(compact.contains("NARWHAL6"));
        assertTrue(compact.contains("reply-119"));assertFalse(compact.contains("EARLY-SECRET"));
        assertTrue(ReadingPlan.estimate(compact)<22500);
        var strict=TurnEngine.compact(h,"NARWHAL6",17600,true).toString();
        assertTrue(strict.contains("DELTA84"));assertFalse(strict.contains("NARWHAL6"));
        assertFalse(strict.contains("reply-119"));assertEquals(original,h.toString());
    }
    @Test public void overflowRetriesShrinkWhileReaderNoteAndQuestionSurvive()throws Exception{
        var src=new ReadingPlanTest.Book(600);src.heavy=true;src.scanned.add(2);
        var test=new Run(src,longChat(),"overflow","overflow","stop");
        assertEquals("stop",test.engine.run());assertEquals(2,test.engine.recoveries);assertEquals(2,test.resets.get());
        assertEquals("完毕",test.result.toString());assertEquals(1,src.closed);
        int size=Integer.MAX_VALUE;
        for(var item:test.wire.requests){
            String s=item.toString();assertTrue(s.contains("BIRCH91"));assertTrue(s.contains(QUESTION));
            assertTrue(s.contains("DELTA84"));assertTrue(s.length()<size);size=s.length();
        }
        assertTrue(test.wire.requests.get(0).has("tools"));assertFalse(test.wire.requests.get(1).has("tools"));
        assertFalse(test.wire.requests.get(2).toString().contains("image_url"));
    }
    @Test public void repeatedLimitReturnsDraftFailureWithoutLoop()throws Exception{
        var source=new ReadingPlanTest.Book(5);var t=new Run(source,new JSONArray(),"overflow","overflow","overflow");
        assertThrows(ApiClient.ContextOverflow.class,()->t.engine.run());assertEquals(1,source.closed);assertEquals(3,t.wire.requests.size());
    }
    @Test public void outputLimitHasBoundedContinuationWithoutDuplicateInitialQuestion()throws Exception{
        var t=new Run(new ReadingPlanTest.Book(5),new JSONArray(),"length","length","stop");
        assertEquals("stop",t.engine.run());assertEquals("半句半句完毕",t.result.toString());assertEquals(2,t.engine.continuations);
        assertEquals(2,t.wire.requests.get(2).toString().split(QUESTION,-1).length);
        t=new Run(new ReadingPlanTest.Book(5),new JSONArray(),"length","length","length");
        assertEquals("length",t.engine.run());assertEquals(3,t.wire.requests.size());
    }
    @Test public void streamedToolCallsAreMergedAndAnswerCitesActualPage()throws Exception{
        var src=new ReadingPlanTest.Book(308);
        var t=new Run(src,new JSONArray(),"tool","stop");assertEquals("stop",t.engine.run());
        var followup=t.wire.requests.get(1).getJSONArray("messages");
        var ask=followup.getJSONObject(followup.length()-3);
        var result=followup.getJSONObject(followup.length()-2);
        assertEquals("思路",ask.getString("reasoning_content"));assertEquals("lookup",result.getString("tool_call_id"));
        assertEquals("tool",result.getString("role"));assertTrue(result.getString("content").contains("FACT-257!"));
        assertTrue(followup.getJSONObject(followup.length()-1).toString().contains("FIXTURE257"));
        assertTrue(t.engine.evidence.contains("257"));assertEquals("完毕",t.result.toString());
    }
    @Test public void cancellationReleasesDocumentWithoutRetry()throws Exception{
        var book=new ReadingPlanTest.Book(35);var test=new Run(book,new JSONArray(),"cancel");
        assertThrows(InterruptedException.class,()->test.engine.run());
        assertTrue(test.wire.cancelled());assertEquals(1,book.closed);assertEquals(1,test.wire.requests.size());
    }
    @Test public void detectOverflowWithoutRetryingAuthenticationOrOrdinaryErrors(){
        assertTrue(ApiClient.overLimit(400,"This model's maximum context length is 1048576 tokens"));
        assertTrue(ApiClient.overLimit(422,"context_length_exceeded"));
        assertTrue(ApiClient.overLimit(413,""));assertFalse(ApiClient.overLimit(400,"unknown model"));
        assertFalse(ApiClient.overLimit(401,"context length"));assertFalse(ApiClient.overLimit(429,"too many tokens"));
    }
}
