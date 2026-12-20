package io.github.dafeiyu.noteask;

import org.junit.Test;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.junit.Assert.*;

public class ApiProtocolTest {
    @Test public void supportsBaseAndFullEndpoint(){
        assertEquals("https://api.deepseek.com/chat/completions",ApiProtocol.endpoint(" https://api.deepseek.com/ "));
        assertEquals("https://example.com/v1/chat/completions",ApiProtocol.endpoint("https://example.com/v1"));
        assertEquals("https://example.com/v1/chat/completions",ApiProtocol.endpoint("https://example.com/v1/chat/completions"));
    }
    @Test public void rejectsCredentialsAndInsecureEndpoints(){
        for(String url:new String[]{"http://example.com","https://key@example.com","https://example.com?key=secret","file:///tmp","https://example.com/#key"}) {
            try {ApiProtocol.endpoint(url);fail(url);}catch(IllegalArgumentException expected){}
        }
    }
    @Test public void keepsMultiTurnContextAndThinkingOutOfHistory()throws Exception{
        JSONArray history=new JSONArray("[{\"role\":\"user\",\"content\":\"q1\"},{\"role\":\"assistant\",\"content\":\"a1\",\"reasoning_content\":\"private thought\"}]");
        JSONObject body=ApiProtocol.request("deepseek-v4-pro","system",history,"q2",true);
        assertEquals(4,body.getJSONArray("messages").length());
        assertEquals("q2",body.getJSONArray("messages").getJSONObject(3).getString("content"));
        assertFalse(body.getJSONArray("messages").getJSONObject(2).has("reasoning_content"));
        assertEquals("enabled",body.getJSONObject("thinking").getString("type"));
        assertFalse(ApiProtocol.request("custom-model","s",new JSONArray(),"q",true).has("thinking"));
    }
    @Test public void separatesContentReasoningAndCompletion()throws Exception{
        JSONObject d=ApiProtocol.delta("{\"choices\":[{\"delta\":{\"content\":\"答案\",\"reasoning_content\":\"思考\"},\"finish_reason\":null}]}");
        assertEquals("答案",d.getString("content"));assertEquals("思考",d.getString("reasoning_content"));assertFalse(d.has("finish_reason"));
        assertEquals("stop",ApiProtocol.delta("{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}").getString("finish_reason"));
        assertEquals(0,ApiProtocol.delta("{\"choices\":[],\"usage\":{}}").length());
    }
    @Test public void preservesMathInExcerpt(){String q=ApiProtocol.question("q:X→X/∼; \\frac{1}{2}","为何满射？");assertTrue(q.contains("\\frac{1}{2}"));assertTrue(q.endsWith("为何满射？"));}
    @Test public void preservesFileAndImageContentAcrossFollowups()throws Exception{
        JSONArray parts=new JSONArray("[{\"type\":\"text\",\"text\":\"question\"},{\"type\":\"file\",\"file_id\":\"file-api-test\"},{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/png;base64,AAA\"}}]");
        JSONObject request=ApiProtocol.request("deepseek-flash","s",new JSONArray().put(new JSONObject().put("role","user").put("content",parts)),"followup",true);
        JSONArray preserved=request.getJSONArray("messages").getJSONObject(1).getJSONArray("content");
        assertEquals("file-api-test",preserved.getJSONObject(1).getString("file_id"));assertFalse(preserved.getJSONObject(1).has("file"));
        assertEquals("data:image/png;base64,AAA",preserved.getJSONObject(2).getJSONObject("image_url").getString("url"));
        assertEquals("https://api.deepseek.com/files",ApiProtocol.filesEndpoint("https://api.deepseek.com/chat/completions"));
    }
}
