package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;

public class ApiResponsesTest {
    @Test public void officialOpenAiUsesResponsesAndMatchingFileEndpoint(){String e=ApiProtocol.selectedEndpoint("https://api.openai.com/v1");assertEquals("https://api.openai.com/v1/responses",e);assertEquals("https://api.openai.com/v1/files",ApiProtocol.filesEndpoint(e));assertEquals("https://api.deepseek.com/chat/completions",ApiProtocol.selectedEndpoint("https://api.deepseek.com"));}
    @Test public void responsesPreservesHistoryAndMultimodalPartsWithoutDeepseekFields()throws Exception{
        JSONArray history=new JSONArray().put(new JSONObject().put("role","user").put("content","q1")).put(new JSONObject().put("role","assistant").put("content","a1"));
        JSONArray parts=new JSONArray().put(new JSONObject().put("type","input_text").put("text","q2")).put(ApiProtocol.filePart("file-test","https://api.openai.com/v1/responses"));
        JSONObject r=ApiProtocol.requestForEndpoint("https://api.openai.com/v1/responses","gpt-6.2-astra","system",history,parts,"max");
        assertFalse(r.has("thinking"));assertFalse(r.has("messages"));assertFalse(r.getBoolean("store"));assertEquals("max",r.getJSONObject("reasoning").getString("effort"));assertEquals(4,r.getJSONArray("input").length());assertEquals("input_file",r.getJSONArray("input").getJSONObject(3).getJSONArray("content").getJSONObject(1).getString("type"));
    }
    @Test public void reasoningChoiceAffectsDeepseekRequest()throws Exception{JSONObject r=ApiProtocol.request("deepseek-flash","s",new JSONArray(),"q","low");assertEquals("low",r.getString("reasoning_effort"));r=ApiProtocol.request("deepseek-flash","s",new JSONArray(),"q","none");assertEquals("disabled",r.getJSONObject("thinking").getString("type"));assertFalse(r.has("reasoning_effort"));}
    @Test public void parsesResponsesTextAndTerminalStatus()throws Exception{assertEquals("hello",ApiProtocol.delta("{\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}").getString("content"));assertEquals("stop",ApiProtocol.delta("{\"type\":\"response.completed\"}").getString("finish_reason"));assertEquals("length",ApiProtocol.delta("{\"type\":\"response.incomplete\"}").getString("finish_reason"));}
    @Test public void failedResponseCannotBeAcceptedAsComplete()throws Exception{try{ApiProtocol.delta("{\"type\":\"response.failed\",\"response\":{\"status\":\"failed\"}}");fail();}catch(IllegalStateException expected){}}
}
