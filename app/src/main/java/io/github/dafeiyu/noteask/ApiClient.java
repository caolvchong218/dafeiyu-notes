package io.github.dafeiyu.noteask;

import org.json.JSONObject;
import org.json.JSONArray;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

class ApiClient {
    interface Listener { void chunk(String text, String thinking); }
    static final class ContextOverflow extends IllegalStateException {
        ContextOverflow(){super("本次材料超过模型可读范围，请减少本轮手动附件或缩小选区");}
    }
    private volatile HttpURLConnection connection;
    final java.util.TreeMap<Integer,JSONObject> tools=new java.util.TreeMap<>();
    final StringBuilder thinking=new StringBuilder();
    void receiveTools(JSONObject data)throws Exception{
        JSONArray calls=data.optJSONArray("tool_calls");if(calls==null)return;
        for(int i=0;i<calls.length();i++){
            JSONObject c=calls.getJSONObject(i);int index=c.optInt("index",i);
            if(index<0||index>15)throw new IllegalStateException("阅读工具请求过多");
            JSONObject tool=tools.get(index);
            if(tool==null){tool=new JSONObject().put("type","function").put("function",new JSONObject());tools.put(index,tool);}
            if(!c.isNull("id"))tool.put("id",c.getString("id"));
            JSONObject delta=c.optJSONObject("function");if(delta==null)continue;
            var function=tool.getJSONObject("function");
            for(String key:new String[]{"name","arguments"})if(!delta.isNull(key)){
                String s=function.optString(key)+delta.getString(key);
                if(s.length()>65536)throw new IllegalStateException("阅读工具参数过长");
                function.put(key,s);
            }
        }
    }
    static boolean overLimit(int code,String raw){
        if(code==413)return true;
        String s=raw.toLowerCase(java.util.Locale.ROOT);
        return (code==400||code==422)&&(s.contains("context_length")||s.contains("context length")||s.contains("input is too long")||
            s.contains("context window")||s.contains("maximum number of tokens")||s.contains("too many tokens")||s.contains("too many images")||
            s.contains("document text")||s.contains("上下文长度")||s.contains("上下文过长")||s.contains("max context"));
    }
    static String errorBody(HttpURLConnection c){
        try(var in=c.getErrorStream()){if(in==null)return "";
            byte[] b=new byte[8192];int n=in.read(b);return n<=0?"":new String(b,0,n,StandardCharsets.UTF_8);}
        catch(Exception e){return "";}
    }
    private volatile boolean cancelled;
    void cancel() { cancelled = true; HttpURLConnection c = connection; if (c != null) c.disconnect(); }
    boolean cancelled() { return cancelled; }
    String upload(String endpoint,String token,java.io.File file,String purpose)throws Exception{
        if(cancelled)throw new InterruptedException();String boundary="NoteAsk"+java.util.UUID.randomUUID().toString().replace("-","");
        HttpURLConnection c=(HttpURLConnection)new URL(endpoint).openConnection();connection=c;
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(300000);c.setRequestMethod("POST");c.setDoOutput(true);c.setChunkedStreamingMode(32768);
            c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            try(OutputStream out=c.getOutputStream()){
                field(out,boundary,"purpose",purpose);field(out,boundary,"expires_after[anchor]","created_at");field(out,boundary,"expires_after[seconds]","86400");
                String extension=file.getName().substring(file.getName().lastIndexOf('.')+1);
                out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"attachment."+extension+"\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                try(java.io.InputStream in=new java.io.FileInputStream(file)){byte[] buffer=new byte[32768];int n;while((n=in.read(buffer))!=-1){if(cancelled)throw new InterruptedException();out.write(buffer,0,n);}}
                out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
            }
            int code=c.getResponseCode();if(code!=200&&code!=201)throw new IllegalStateException("附件上传失败（HTTP "+code+"）。请检查 API 文件接口、文件格式和额度。");
            StringBuilder body=new StringBuilder();try(java.io.Reader reader=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){char[] b=new char[4096];int n;while((n=reader.read(b))!=-1){body.append(b,0,n);if(body.length()>1048576)throw new IllegalStateException("文件接口响应异常");}}
            String id=new JSONObject(body.toString()).optString("id");if(id.isEmpty())throw new IllegalStateException("文件接口未返回文件 ID");return id;
        }finally{c.disconnect();connection=null;}
    }
    private static void field(OutputStream out,String boundary,String name,String value)throws Exception{
        out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+name+"\"\r\n\r\n"+value+"\r\n").getBytes(StandardCharsets.UTF_8));
    }
    String run(String endpoint, String token, JSONObject request, Listener listener) throws Exception {
        tools.clear();thinking.setLength(0);
        if (cancelled) throw new InterruptedException();
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection(); connection = c;
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000); c.setReadTimeout(180000); c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "text/event-stream"); c.setRequestProperty("Authorization", "Bearer " + token);
            byte[] body = request.toString().getBytes(StandardCharsets.UTF_8); c.setFixedLengthStreamingMode(body.length);
            if (cancelled) throw new InterruptedException();
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int status = c.getResponseCode();
            if(status!=200&&overLimit(status,errorBody(c)))throw new ContextOverflow();
            if (status != 200) throw new IllegalStateException(switch (status) {
                case 401, 403 -> "API 鉴权失败（" + status + "），请检查密钥和权限";
                case 402 -> "API 余额不足（402），请检查平台账户";
                case 400, 404, 422 -> "请求不被接受（" + status + "），请检查地址、模型 ID 和思考选项";
                case 429 -> "请求过于频繁或额度受限（429），请稍后重试";
                default -> "API 返回 HTTP " + status + "，请检查服务状态";
            });
            String finish = "";
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line; StringBuilder event = new StringBuilder();
                while (!cancelled && (line = reader.readLine()) != null) {
                    if (line.isEmpty() && event.length() > 0) {
                        String payload = event.toString().trim(); event.setLength(0);
                        if ("[DONE]".equals(payload)) return finish;
                        JSONObject delta = ApiProtocol.delta(payload);
                        receiveTools(delta);
                        if(!delta.isNull("reasoning_content")&&thinking.length()<400000)thinking.append(delta.getString("reasoning_content"));
                        if(!delta.isNull("content")||!delta.isNull("reasoning_content"))listener.chunk(delta.isNull("content") ? "" : delta.optString("content", ""), delta.isNull("reasoning_content") ? "" : delta.optString("reasoning_content", ""));
                        if (delta.has("finish_reason")) finish = delta.getString("finish_reason");
                    } else if (line.startsWith("data:")) event.append(line.substring(5).trim()).append('\n');
                }
            }
            if (cancelled) throw new InterruptedException();
            if (finish.isEmpty()) throw new IllegalStateException("连接提前结束，回答可能不完整；请重试");
            return finish;
        } finally { c.disconnect(); connection = null; }
    }
}
