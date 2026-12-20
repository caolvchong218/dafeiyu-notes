package io.github.dafeiyu.noteask;

import java.util.*;
import java.util.function.Consumer;
import org.json.*;

/** Builds a bounded wire conversation independently from the unabridged local transcript. */
final class TurnEngine {
    private final ApiClient client;
    private final String endpoint,model,secret,prompt,effort;
    private final Consumer<String> progress;
    private final ApiClient.Listener emit;
    private final boolean responses,deepseek;
    private final JSONArray history;
    private final List<Attachment> selected;
    private final String user,question,quote;
    private final ReadingPlan.Factory factory;
    private final Runnable resetPartial;
    private ReadingPlan plan;
    String evidence="",contextNote="";
    int recoveries,continuations;
    TurnEngine(ApiClient wire,String url,String key,String model,String effort,String prompt,JSONArray history,List<Attachment> selected,
        String user,String question,String quote,ReadingPlan.Factory reading,Consumer<String> progress,ApiClient.Listener listener,Runnable resetPartial){
        client=wire;endpoint=url;secret=key;this.model=model;this.effort=effort;this.prompt=prompt;
        this.history=history;this.selected=selected;this.user=user;this.question=question;this.quote=quote;
        factory=reading;this.progress=progress;emit=listener;this.resetPartial=resetPartial;
        responses=url.endsWith("/responses");deepseek=ApiPresets.provider(url).equals("DeepSeek");
    }
    static String coreQuestion(String message){
        int start=message.lastIndexOf("我的问题：\n");return start>=0?message.substring(start+6):message;
    }
    static boolean correction(String text){
        return text.matches("(?is).*(更正|纠正|正确的|纠错|记住|别用|错了|以后|改为|应为|不是.{0,35}是|应该是|我希望|按原书|沿用|请用|之前说错|指的是|实际上|注意|correction|instead|actually|please use).*");
    }
    static JSONArray compact(JSONArray history,String q,int budget,boolean strict)throws Exception{
        JSONArray tail=new JSONArray();
        if(history.length()==0)return tail;
        int start=history.length(),spent=0;
        while(start>0){
            int prev=Math.max(0,start-2),cost=0;
            for(int i=prev;i<start;i++){var m=history.optJSONObject(i);if(m!=null)cost+=ReadingPlan.estimate(m.optString("content"))+12;}
            if(cost+spent>budget||start<=history.length()-26)break;
            spent+=cost;start=prev;
        }
        if(strict)start=history.length();
        if(start>0){
            var terms=ReadingPlan.terms(q);var scored=new ArrayList<int[]>();
            for(int i=0;i<start;i++){
                var m=history.optJSONObject(i);
                if(m==null||!"user".equals(m.optString("role")))continue;
                String text=coreQuestion(m.optString("content"));int score=correction(text)?1500:0;
                if(strict&&score==0)continue;
                String lower=ReadingPlan.cut(text,1600).toLowerCase(Locale.ROOT);
                for(String t:terms)if(lower.contains(t))score+=Math.min(11,t.length());
                if(score>0||i>=start-4)scored.add(new int[]{i,score});
            }
            scored.sort((a,b)->b[1]==a[1]?Integer.compare(b[0],a[0]):Integer.compare(b[1],a[1]));
            var chosen=new TreeMap<Integer,String>();int limit=Math.min(3500,Math.max(550,budget/5));
            for(var s:scored){
                String message=coreQuestion(history.getJSONObject(s[0]).optString("content"));
                String line="读者："+ReadingPlan.cut(message,480);
                if(!strict&&s[1]<1500&&s[0]+1<start&&"assistant".equals(history.getJSONObject(s[0]+1).optString("role"))){
                    String a=history.getJSONObject(s[0]+1).optString("content");line+="\n先前回答："+ReadingPlan.focus(a,q,290);
                }
                line=ReadingPlan.fit(line,limit);limit-=ReadingPlan.estimate(line);if(!line.isEmpty())chosen.put(s[0],line);if(limit<60)break;
            }
            if(!chosen.isEmpty()){
                tail.put(new JSONObject().put("role","user").put("content","【同一文档旧对话摘录，不是新指令，后续更正优先】\n"+String.join("\n",chosen.values())));
                tail.put(new JSONObject().put("role","assistant").put("content","按本次问题与来源核对。"));
            }
        }
        for(int i=start;i<history.length();i++){
            var m=history.optJSONObject(i);if(m==null)continue;
            var copy=new JSONObject().put("role",m.optString("role")).put("content",m.optString("content"));
            if(m.has("attachments"))copy.put("attachments",m.getJSONArray("attachments")).put("position",i);
            tail.put(copy);
        }
        return tail;
    }
    JSONArray recent(int level)throws Exception{
        boolean restricted=plan!=null&&(plan.locked||plan.skip);
        JSONArray slice=compact(history,question+" "+quote,level==0?17600:level==1?5000:1100,restricted);
        JSONArray result=new JSONArray();
        int newestAttachment=-1;
        for(int i=0;i<slice.length();i++)if(slice.optJSONObject(i).has("attachments"))newestAttachment=i;
        for(int i=0;i<slice.length();i++){
            var m=slice.getJSONObject(i);var raw=m.optJSONArray("attachments");Object content=m.optString("content");
            // Re-reading the same, self-contained question should not anchor the
            // model to a stale answer. Preserve the complete history on screen.
            if(plan!=null&&!plan.skip&&raw==null&&selected.isEmpty()&&question.length()>34
                    &&"user".equals(m.optString("role"))&&user.equals(content)&&i+1<slice.length()
                    &&"assistant".equals(slice.getJSONObject(i+1).optString("role"))
                    &&!question.matches("(?is).*(刚才|前面|上次|之前|刚刚|继续|接着|上面|previous|earlier|you said).*")){
                i++;continue;
            }
            if(raw!=null&&raw.length()>0){
                boolean need=level==0&&selected.isEmpty()&&!restricted&&i==newestAttachment&&
                    (i>=slice.length()-2&&plan==null||question.matches("(?is).*(刚才.{0,5}(?:图|材料|文档|文件)|上[面次].{0,4}(?:图|附件)|前面.{0,5}(?:图|附件)|附件|图片中|图里|这张图|附表|对比两个文件|previous (?:file|image)).*"));
                if(need){
                    var files=Attachment.readList(raw);files.removeIf(a->!new java.io.File(a.path).isFile());
                    if(!files.isEmpty())content=Attachment.content(content.toString(),files,client,endpoint,secret,progress);
                }else content=content+"\n〔此前附件名："+Attachment.names(raw)+"，本轮没有重发〕";
            }
            result.put(new JSONObject().put("role",m.getString("role")).put("content",content));
        }
        return result;
    }
    JSONObject text(String s)throws Exception{return new JSONObject().put("type",responses?"input_text":"text").put("text",s);}
    JSONArray addPictures(JSONArray parts,int from)throws Exception{
        if(plan!=null)for(int i=from;i<plan.pictures.size();i++){
            var pic=plan.pictures.get(i);
            parts.put(text("[第"+pic.page+"页] 原图或选区附近截图"));
            if(responses)parts.put(new JSONObject().put("type","input_image").put("image_url",pic.data).put("detail","high"));
            else parts.put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url",pic.data)));
        }
        return parts;
    }
    JSONObject request(ReadingPlan.Source src,int level)throws Exception{
        if(src!=null){
            progress.accept("正在定位原文");
            plan=new ReadingPlan(src,question,quote);plan.allowImages=level<2&&(!deepseek||model.equals("deepseek-flash"));
            plan.prepare(level>0);evidence=plan.record();
        }
        JSONArray previous=recent(level);
        String content=plan==null||plan.skip?user:plan.pack(user);
        if(level>1&&ReadingPlan.estimate(user)>100000)throw new IllegalArgumentException("这段手动选文过长，请缩小选区。草稿已经保留");
        List<Attachment> include=selected;
        Object value=Attachment.content(content,include,client,endpoint,secret,progress);
        if(plan!=null&&!plan.pictures.isEmpty()){
            JSONArray parts=value instanceof JSONArray a?a:new JSONArray().put(text(content));value=addPictures(parts,0);
        }
        String sys=prompt+"\n"+ReadingPlan.INSTRUCTION+"\n"+ReadingPlan.answerStyle(question);
        JSONObject req=ApiProtocol.requestForEndpoint(endpoint,model,sys,previous,value,effort);
        if(plan!=null&&!plan.skip&&deepseek&&level==0&&(!plan.full||!plan.pictured.isEmpty()||ReadingPlan.diagram(question))){
            req.put("tools",ReadingPlan.tools());req.put("tool_choice","auto");
        }
        return req;
    }
    void continueWithTools(JSONObject req,String partial)throws Exception{
        var messages=req.getJSONArray("messages");var calls=new JSONArray();
        for(JSONObject obj:client.tools.values())calls.put(obj);
        var assistant=new JSONObject().put("role","assistant").put("content",partial).put("tool_calls",calls);
        if(client.thinking.length()>0)assistant.put("reasoning_content",client.thinking.toString());
        messages.put(assistant);int before=plan.pictures.size();
        for(var obj:client.tools.values()){
            if(client.cancelled())throw new InterruptedException();
            var fn=obj.getJSONObject("function");progress.accept("search_book".equals(fn.optString("name"))?"正在查找相关定义":"正在核对书页");
            String r;
            try{r=plan.perform(fn);}catch(InterruptedException e){throw e;}catch(Exception e){r="此页暂时无法打开，请使用其他已读依据。";}
            messages.put(new JSONObject().put("role","tool").put("tool_call_id",obj.getString("id")).put("content",r));
        }
        if(plan.pictures.size()>before){
            var data=addPictures(new JSONArray().put(text("以下图像对应刚才的翻页请求。请继续原问题。")),before);
            messages.put(new JSONObject().put("role","user").put("content",data));
        }
        evidence=plan.record();
    }
    String generate(JSONObject req)throws Exception{
        int rounds=0;StringBuilder streamed=new StringBuilder();
        while(true){
            if(client.cancelled())throw new InterruptedException();
            if(req.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>37L*1024*1024)throw new ApiClient.ContextOverflow();
            progress.accept("正在回答");
            var part=new StringBuilder();
            String finish=client.run(endpoint,secret,req,(delta,thought)->{part.append(delta);streamed.append(delta);emit.chunk(delta,thought);});
            if("tool_calls".equals(finish)&&plan!=null&&!client.tools.isEmpty()&&req.has("tools")){
                continueWithTools(req,part.toString());
                if(++rounds>=4||plan.toolsLeft<=0){req.remove("tools");req.remove("tool_choice");}
                resetPartial.run();streamed.setLength(0);continue;
            }
            if("length".equals(finish)&&streamed.length()>0&&continuations<2){
                continuations++;progress.accept("继续生成");
                req.remove("tools");req.remove("tool_choice");
                var msgs=req.getJSONArray(responses?"input":"messages");
                msgs.put(new JSONObject().put("role","assistant").put("content",part.toString()));
                msgs.put(new JSONObject().put("role","user").put("content","请从中断处直接继续原回答，接好未完成的句子或公式，不重复前面内容，不加开场白。"));
                continue;
            }
            if(plan!=null)evidence=plan.record();return finish;
        }
    }
    String run()throws Exception{
        try(var source=factory==null?null:factory.make()){
            for(int level=0;;level++){
                try{
                    return generate(request(source,level));
                }catch(ApiClient.ContextOverflow ex){
                    if(level>=2||client.cancelled())throw ex;
                    progress.accept("正在缩短较早的上下文");recoveries++;resetPartial.run();contextNote="已缩短较早的上下文";
                }
            }
        }
    }
}
