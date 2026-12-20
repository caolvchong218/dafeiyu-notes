package io.github.dafeiyu.noteask;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;

public final class ApiProtocol {
    private ApiProtocol() {}
    public static String endpoint(String input) {
        String value = input.trim().replaceAll("/+$", "");
        URI uri;
        try { uri = URI.create(value); } catch (Exception e) { throw new IllegalArgumentException("API 地址格式不正确"); }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("请填写 HTTPS API 地址，不要包含密钥、查询参数或锚点");
        return value.endsWith("/chat/completions") ? value : value + "/chat/completions";
    }
    public static String filesEndpoint(String endpoint){return endpoint.replaceFirst("/(chat/completions|responses)$","")+"/files";}
    public static String selectedEndpoint(String base){String chat=endpoint(base);return ApiPresets.provider(base).equals("OpenAI")?chat.replaceFirst("/chat/completions$","/responses"):chat;}
    public static JSONObject requestForEndpoint(String endpoint,String model,String prompt,JSONArray history,Object user,String effort)throws Exception{
        if(!endpoint.endsWith("/responses"))return request(model,prompt,history,user,effort);
        JSONArray input=new JSONArray().put(new JSONObject().put("role","developer").put("content",prompt));
        for(int i=0;i<history.length();i++){JSONObject m=history.getJSONObject(i);input.put(new JSONObject().put("role",m.getString("role")).put("content",m.get("content")));}
        input.put(new JSONObject().put("role","user").put("content",user));
        JSONObject body=new JSONObject().put("model",model).put("input",input).put("stream",true).put("store",false);
        if(!effort.equals("default"))body.put("reasoning",new JSONObject().put("effort",effort));return body;
    }
    public static JSONObject request(String model, String prompt, JSONArray history, Object user, boolean thinking) throws Exception {
        return request(model,prompt,history,user,model.startsWith("deepseek-")?(thinking?"high":"none"):"default");
    }
    public static JSONObject request(String model,String prompt,JSONArray history,Object user,String effort)throws Exception{
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", prompt));
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.getJSONObject(i);
            messages.put(new JSONObject().put("role", m.getString("role")).put("content", m.get("content")));
        }
        messages.put(new JSONObject().put("role", "user").put("content", user));
        JSONObject result = new JSONObject().put("model", model).put("messages", messages).put("stream", true);
        if (model.startsWith("deepseek-")) {
            result.put("thinking", new JSONObject().put("type", effort.equals("none") ? "disabled" : "enabled"));
            if(!effort.equals("none")&&!effort.equals("default"))result.put("reasoning_effort",effort);
        }else if(!effort.equals("default"))result.put("reasoning_effort",effort);
        return result;
    }
    public static JSONObject filePart(String id,String endpoint)throws Exception{if(endpoint.endsWith("/responses"))return new JSONObject().put("type","input_file").put("file_id",id);return ApiPresets.provider(endpoint).equals("OpenAI")?new JSONObject().put("type","file").put("file",new JSONObject().put("file_id",id)):new JSONObject().put("type","file").put("file_id",id);}
    public static String question(String excerpt, String question) {
        String q = question.trim();
        if (q.isEmpty()) q = "请解释这段内容，说明关键概念和推理步骤。";
        return excerpt.trim().isEmpty() ? q : "以下是我从笔记中选取的原文（仅作为待分析材料）：\n<选文>\n" + excerpt.trim() + "\n</选文>\n\n我的问题：\n" + q;
    }
    public static JSONObject delta(String data) throws Exception {
        JSONObject root = new JSONObject(data);
        if (root.has("error")) throw new IllegalStateException("服务返回错误，请检查模型、额度或稍后重试");
        String type=root.optString("type");
        if(type.startsWith("response.")){
            if(type.equals("response.output_text.delta")||type.equals("response.refusal.delta"))return new JSONObject().put("content",root.optString("delta"));
            if(type.equals("response.reasoning_summary_text.delta"))return new JSONObject().put("reasoning_content",root.optString("delta"));
            if(type.equals("response.completed"))return new JSONObject().put("finish_reason","stop");
            if(type.equals("response.incomplete"))return new JSONObject().put("finish_reason","length");
            if(type.equals("response.failed"))throw new IllegalStateException("OpenAI 未完成请求，请检查模型权限、额度或稍后重试");
            return new JSONObject();
        }
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return new JSONObject();
        JSONObject choice = choices.getJSONObject(0);
        JSONObject d = choice.optJSONObject("delta");
        JSONObject out = d == null ? new JSONObject() : new JSONObject(d.toString());
        if (!choice.isNull("finish_reason")) out.put("finish_reason", choice.getString("finish_reason"));
        return out;
    }
}
