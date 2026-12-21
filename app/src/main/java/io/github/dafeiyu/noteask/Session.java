package io.github.dafeiyu.noteask;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

final class Session {
    private static final java.util.Map<String,java.lang.ref.WeakReference<Session>> sessions=new java.util.HashMap<>();
    private static final ExecutorService executor=Executors.newFixedThreadPool(4);
    static synchronized Session get(Context context) {
        var p=new Config(context).p;
        String title=p.getString("activeDocument",p.getString("noteinTitle",HomeThreads.DEFAULT));
        return forDocument(context,HomeThreads.visible(title)?title:HomeThreads.DEFAULT);
    }
    static synchronized Session forDocument(Context context,String title) {
        String name=DocumentThreads.title(title),key=DocumentThreads.key(name);
        var reference=sessions.get(key);
        Session session=reference==null?null:reference.get();
        if(session==null){
            if(sessions.size()>28)sessions.entrySet().removeIf(e->e.getValue().get()==null);
            session=new Session(context.getApplicationContext(),name,key);
            sessions.put(key,new java.lang.ref.WeakReference<>(session));
        }
        return session;
    }
    static void selectDocument(Context context,String title){var p=new Config(context).p;String name=DocumentThreads.title(title);if(HomeThreads.visible(name)&&!name.equals(p.getString("activeDocument",""))){p.edit().putString("activeDocument",name).apply();DocumentCatalog.remember(context,name);}}
    final Context context;
    final String documentTitle,storageKey;
    final java.util.ArrayList<String> excerpts=new java.util.ArrayList<>();
    final Handler main = new Handler(Looper.getMainLooper());
    JSONArray history;
    private JSONArray stored,rendered,visible;
    private int storedSize=-1,renderedSize=-1;
    private String serialized="";
    private String sentDraft="";
    String editableDraft(){return busy&&questionDraft.equals(sentDraft)?"":questionDraft;}
    final java.util.ArrayList<Attachment> attachments=new java.util.ArrayList<>();
    boolean importing;
    String answer = "", reasoning = "", pendingQuestion = "", status = "", sourceDraft = "", questionDraft = "", lastClip = "";
    boolean busy;
    Runnable listener;
    private ApiClient client;
    private Session(Context context,String title,String key) {
        this.context = context;documentTitle=title;storageKey=key;
        DocumentCatalog.remember(context,title);
        var config=new Config(context).p;
        if(!config.getBoolean("threadsMigrated",false)){
            var legacy=context.getSharedPreferences("conversation",0);String legacyTitle="旧版对话";
            try{JSONArray messages=new JSONArray(legacy.getString("history","[]"));
                outer:for(int i=0;i<messages.length();i++)for(Attachment a:Attachment.readList(messages.getJSONObject(i).optJSONArray("attachments")))if(!a.sourceUri.isEmpty()){
                    legacyTitle=a.name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")?a.name.substring(0,a.name.length()-4):a.name;break outer;
                }
            }catch(Exception ignored){}
            var target=context.getSharedPreferences(DocumentThreads.key(legacyTitle),0).edit();
            for(var entry:legacy.getAll().entrySet())if(entry.getValue() instanceof String)target.putString(entry.getKey(),(String)entry.getValue());
            target.commit();config.edit().putBoolean("threadsMigrated",true).commit();
        }
        try { history = new JSONArray(context.getSharedPreferences(storageKey, 0).getString("history", "[]")); }
        catch (Exception e) { history = new JSONArray(); }
        var p = context.getSharedPreferences(storageKey, 0);
        sourceDraft = p.getString("source", ""); questionDraft = p.getString("question", ""); lastClip = p.getString("lastClip", "");
        try{attachments.addAll(Attachment.readList(new JSONArray(p.getString("attachments","[]"))));}catch(Exception ignored){}
        try{JSONArray list=new JSONArray(p.getString("excerpts","[]"));for(int i=0;i<list.length();i++)DocumentThreads.add(excerpts,list.getString(i));}catch(Exception ignored){}
        if(history.length()>0)status="已恢复上次对话 · 可以继续追问";
    }
    void changed() { if (listener != null) listener.run(); }
    void save() {try{
        if(stored!=history||storedSize!=history.length()){
            int first=stored==history&&storedSize<=history.length()?Math.max(0,storedSize):0;
            serialized=history.toString();
            for(int i=first;i<history.length();i++)for(Attachment a:Attachment.readList(history.getJSONObject(i).optJSONArray("attachments")))CurrentDocument.remember(context,a);
            stored=history;storedSize=history.length();
        }
        context.getSharedPreferences(storageKey, 0).edit().putString("history",serialized)
        .putString("source", sourceDraft).putString("question", questionDraft).putString("lastClip", lastClip).putString("excerpts",new JSONArray(excerpts).toString()).putString("attachments",Attachment.jsonList(attachments).toString()).apply();
        for(Attachment a:attachments)CurrentDocument.remember(context,a);
        }catch(Exception ignored){} }
    void addExcerpt(String text){
        if(busy){status="请等当前回答完成，再添加选文。";changed();return;}
        DocumentCatalog.revive(context,documentTitle);
        try{boolean added=DocumentThreads.add(excerpts,text);status=added?"已暂存 "+excerpts.size()+" 段 · 可继续选取，发送成功后清空":"这段选文已经暂存";save();}
        catch(IllegalArgumentException e){status=e.getMessage();}changed();
    }
    void attachCurrentDocument(String title,boolean silent){
        if(silent&&DocumentCatalog.hidden(context,documentTitle))return;
        if(busy||importing)return;if(title==null||title.isEmpty()){if(!silent){status="请先在 Notein 中打开笔记，并在设置里开启文档关联辅助服务。";changed();}return;}
        if(silent&&new Config(context).p.getString("libraryTree","").isEmpty()&&!CurrentDocument.hasReceivedCandidate(context,title))return;
        importing=true;status="正在匹配当前笔记的原 PDF…";changed();
        executor.execute(()->{
            try{Attachment a=CurrentDocument.load(context,CurrentDocument.find(context,title));
                main.post(()->{importing=false;try{
                    if(CurrentDocument.present(history,attachments,a))status="当前原 PDF 已在对话中 · 可直接追问";
                    else if(attachments.size()>=4)status="附件已满，请先移除一个再关联当前原 PDF。";
                    else{attachments.add(a);status="已关联原 PDF（不含 Notein 新增批注）· 点发送才上传";save();}
                }catch(Exception e){status="关联文件失败，请重试。";}changed();});
            }catch(Exception e){main.post(()->{importing=false;status=e instanceof IllegalArgumentException||e instanceof IllegalStateException?e.getMessage():"无法读取已授权文件夹，请在设置中重新授权。";changed();});}
        });
    }
    void importUris(java.util.List<android.net.Uri> uris){
        if(busy||importing){status="请等当前操作完成，再添加附件。";changed();return;}
        if(uris.size()+attachments.size()>4){status="每条问题最多添加 4 个附件。";changed();return;}
        DocumentCatalog.revive(context,documentTitle);
        importing=true;status="正在读取附件到本机…";changed();
        executor.execute(()->{
            java.util.ArrayList<Attachment> loaded=new java.util.ArrayList<>();String error="";
            try{for(var uri:uris)loaded.add(Attachment.importUri(context,uri));}catch(Exception e){error=e instanceof IllegalArgumentException?e.getMessage():"无法读取文件，请重新选择或从 Notein 导出 PDF。";}
            final String message=error;
            main.post(()->{attachments.addAll(loaded);importing=false;status=message.isEmpty()?"附件已就绪 · 点发送后才会上传到 API":message;save();changed();});
        });
    }
    void reset() {
        if (busy||importing) return;
        history = new JSONArray(); answer = ""; reasoning = ""; pendingQuestion = ""; questionDraft = "";
        status = "已开始新对话。"; save(); changed();
    }
    void archive()throws Exception{
        if(busy||importing)throw new IllegalStateException("请等当前回答或文件读取完成");
        save();JSONObject record=ConversationArchive.pack(documentTitle,context.getSharedPreferences(storageKey,0).getAll());
        String id=java.util.UUID.randomUUID().toString();
        if(!context.getSharedPreferences("conversation_trash",0).edit().putString(id,record.toString()).commit())throw new java.io.IOException("Cannot archive");
        // Only clear active state after the complete recovery copy is durably stored.
        history=new JSONArray();attachments.clear();excerpts.clear();answer="";reasoning="";pendingQuestion="";sourceDraft="";questionDraft="";lastClip="";status="";
        save();DocumentCatalog.hide(context,documentTitle);changed();
    }
    static String restore(Context context,String id)throws Exception{
        var trash=context.getSharedPreferences("conversation_trash",0);JSONObject record=new JSONObject(trash.getString(id,""));JSONObject data=ConversationArchive.state(record);
        Session target=forDocument(context,record.getString("title"));
        if(target.busy||target.importing||target.history.length()>0||!target.answer.isEmpty()||!target.pendingQuestion.isEmpty()||!target.questionDraft.isEmpty()||!target.sourceDraft.isEmpty()||!target.excerpts.isEmpty()||!target.attachments.isEmpty())throw new IllegalStateException("这份文档已有新对话或附件，请先将新对话移入回收站再恢复旧记录");
        JSONArray messages=new JSONArray(data.getString("history"));var files=Attachment.readList(new JSONArray(data.getString("attachments")));JSONArray selected=new JSONArray(data.getString("excerpts"));
        java.util.ArrayList<String> restoredExcerpts=new java.util.ArrayList<>();for(int i=0;i<selected.length();i++)restoredExcerpts.add(selected.getString(i));
        target.history=messages;target.attachments.addAll(files);target.excerpts.addAll(restoredExcerpts);
        target.sourceDraft=data.getString("source");target.questionDraft=data.getString("question");target.lastClip=data.getString("lastClip");target.status="已恢复上次对话 · 可以继续追问";
        target.save();if(!context.getSharedPreferences(target.storageKey,0).edit().commit())throw new java.io.IOException("Cannot persist restored conversation");DocumentCatalog.revive(context,target.documentTitle);
        // Keep the backup; mark it restored instead of permanently deleting data.
        record.put("restored",true);trash.edit().putString(id,record.toString()).commit();target.changed();return target.documentTitle;
    }
    void cancel() { if (client != null) client.cancel(); status = "正在停止…"; changed(); }
    String evidence="";
    void send(String excerpt,String question){send(excerpt,question,CompanionReader.factory(this,DocumentThreads.combine(excerpts,excerpt)));}
    void send(String excerpt, String question,ReadingPlan.Factory reader) {
        if (busy||importing) return;
        Config config = new Config(context);
        final String chosenModel=config.model(),chosenPrompt=config.prompt(),chosenEffort=config.effort();
        final String token, endpoint;final JSONArray snapshot;
        final java.util.ArrayList<Attachment> selected=new java.util.ArrayList<>(attachments);
        final String combined=DocumentThreads.combine(excerpts,excerpt);
        final String user = ApiProtocol.question(combined,question.trim().isEmpty()&&!selected.isEmpty()&&combined.isEmpty()?"请阅读所附图片或文件，用中文解释主要内容与关键推理。":question);
        try {
            token = config.token(); if (token.isEmpty()) throw new IllegalArgumentException("请先在设置中填写 API 密钥。");
            endpoint = ApiProtocol.selectedEndpoint(config.base());ApiPresets.validateEffort(chosenModel,chosenEffort);
            snapshot=history;
            if(ApiPresets.provider(endpoint).equals("OpenAI")){
                long total=0;for(Attachment a:selected)if(!a.image)total+=a.size;
                if(total>=50L*1000*1000)throw new IllegalArgumentException("本次附件合计过大，请分次添加");
            }
        } catch (Exception e) { status = e instanceof IllegalArgumentException ? e.getMessage() : "无法读取配置，请重新保存 API 设置。"; changed(); return; }
        answer = ""; reasoning = ""; pendingQuestion = user; busy = true; status = "正在连接 " + config.model() + "…";
        DocumentCatalog.revive(context,documentTitle);
        HomeThreads.firstMessage(context,documentTitle,question.isBlank()?(combined.isBlank()?"附件问答":combined):question);
        sourceDraft = excerpt; questionDraft = question;sentDraft=question; save(); changed();
        client = new ApiClient(); final ApiClient call = client;
        executor.execute(() -> {
            try {
                java.util.function.Consumer<String> progress=s->main.post(()->{status=s;changed();});
                var engine=new TurnEngine(call,endpoint,token,chosenModel,chosenEffort,chosenPrompt,snapshot,selected,user,question,combined,reader,
                    progress,(text,thought)->main.post(()->{
                        answer+=text;reasoning+=thought;
                        status=answer.isEmpty()?"正在思考…":"正在回答…";
                        if(answer.length()+reasoning.length()>500000)call.cancel();
                        changed();
                    }),()->main.post(()->{answer="";reasoning="";changed();}));
                String finish=engine.run();
                main.post(() -> {
                    busy = false;
                    evidence=engine.evidence;
                    history=snapshot;save();
                    if (answer.isEmpty()) { status = "服务未返回正文，请检查模型或重试。"; changed(); return; }
                    if (!"stop".equals(finish)) {
                        status = "回答未正常结束（" + (finish.isEmpty() ? "缺少结束标记" : finish) + "），未加入追问上下文。"; changed(); return;
                    }
                    try {
                        JSONObject userMessage=new JSONObject().put("role", "user").put("content", user);
                        if(!selected.isEmpty())userMessage.put("attachments",Attachment.jsonList(selected));
                        history.put(userMessage);
                        var response=new JSONObject().put("role", "assistant").put("content", answer);
                        if(!evidence.isEmpty())response.put("sourcePages",evidence);
                        if(engine.recoveries>0)response.put("recoveries",engine.recoveries);
                        history.put(response);
                        answer = ""; pendingQuestion = ""; sourceDraft = "";
                        if(questionDraft.equals(sentDraft))questionDraft="";
                        sentDraft="";
                        attachments.clear();
                        excerpts.clear();
                        if(BuildConfig.NOTES_EDITION)context.getSharedPreferences(storageKey,0).edit().remove("range").remove("clipRects").apply();
                        status = ""; save();
                    } catch (Exception e) { status = "回答已收到，但保存失败。"; }
                    changed();
                });
            } catch (Exception e) {
                main.post(() -> {
                    busy = false;
                    history=snapshot;save();
                    if (call.cancelled()) status = "已停止，草稿已保留";
                    else if (e instanceof java.net.SocketTimeoutException) status = "连接超时，请检查网络或稍后重试。";
                    else if (e instanceof IllegalStateException||e instanceof IllegalArgumentException) status = e.getMessage();
                    else status = "网络或响应异常，请检查网络、API 地址与模型后重试。";
                    changed();
                });
            }
        });
    }
    String latestAnswer() {
        if (!answer.isEmpty()) return answer;
        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject m = history.optJSONObject(i);
            if (m != null && "assistant".equals(m.optString("role"))) return m.optString("content");
        }
        return "";
    }
    JSONArray display() {
        try {
            if(rendered!=history||renderedSize!=history.length()){
                visible=new JSONArray();
                for(int i=0;i<history.length();i++){
                    var original=history.getJSONObject(i);
                    var m=new JSONObject().put("role",original.optString("role"));
                    String names=Attachment.names(original.optJSONArray("attachments"));
                    m.put("content",original.optString("content")+(names.isEmpty()?"":"\n\n附件："+names));
                    if(original.has("sourcePages"))m.put("sourcePages",original.get("sourcePages"));
                    visible.put(m);
                }
                rendered=history;renderedSize=history.length();
            }
            if(pendingQuestion.isEmpty()&&answer.isEmpty())return visible;
            JSONArray result=new JSONArray();
            for(int i=0;i<visible.length();i++)result.put(visible.get(i));
            if (!pendingQuestion.isEmpty()) result.put(new JSONObject().put("role", "user").put("content", pendingQuestion));
            if (!answer.isEmpty()) result.put(new JSONObject().put("role", "assistant").put("content", answer));
            return result;
        } catch (Exception e) { return history; }
    }
}
