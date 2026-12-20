package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.io.*;
import java.util.*;
import org.json.*;

/** A dock and a floating window share this single editor, WebView and document-bound session. */
final class DeskAi {
    final DeskActivity ui;
    final LinearLayout root,header,chips,composer;
    final FrameLayout chat,sendBox;
    final HorizontalScrollView attachments;
    final WebView web;
    final EditText input;
    final ImageView empty;
    final TextView scopeButton,model;
    final Symbol more,detach;
    final Handler main=new Handler(Looper.getMainLooper());
    final Runnable listener=this::renderSoon;
    final Runnable renderNow=this::render;
    final Runnable draft=this::save;
    PaperViewport paper;
    Session session;
    boolean ready,writing,busy,closed,refreshing;
    String lastChips="",lastIssue="",scope="auto";
    String pickerOwner;
    int contentEpoch;
    boolean resetting;
    int lastCount;
    RectF crop;int cropPage=-1;
    static final int PHOTO=770,FILE=771;
    int d(float n){return ui.dp(n);}
    DeskAi(DeskActivity host){
        ui=host;root=ui.col();root.setBackgroundColor(ui.white);
        header=ui.pad(ui.row(),10,5,5,5);root.addView(header,-1,d(50));
        ImageView emblem=new ImageView(ui);emblem.setImageResource(R.drawable.ic_deepseek_whale);emblem.setColorFilter(ui.blue);
        header.addView(emblem,d(26),d(26));ui.gap(header,7);
        model=ui.shortText(ui.text("伴读",15,ui.ink,true));ui.flex(header,model);ui.tap(model,()->{if(ui.conversationOnly)ui.chooseConversation();else modelSettings();});
        more=ui.icon("ellipsis","对话选项",ui.muted,20,this::menu);header.addView(more,d(33),d(39));
        detach=ui.icon("maximize-2","切换悬浮和分栏",ui.muted,17,ui::toggleFloat);header.addView(detach,d(33),d(39));
        header.addView(ui.icon("x","关闭伴读",ui.muted,19,ui::hideAi),d(35),d(39));
        ui.line(root);chat=new FrameLayout(ui);root.addView(chat,new LinearLayout.LayoutParams(-1,0,1));
        web=new WebView(ui);web.setBackgroundColor(Color.TRANSPARENT);web.setVerticalScrollBarEnabled(false);
        var prefs=web.getSettings();prefs.setJavaScriptEnabled(true);prefs.setAllowFileAccess(false);prefs.setAllowContentAccess(false);
        prefs.setBlockNetworkLoads(true);prefs.setDomStorageEnabled(false);prefs.setTextZoom(ui.options.getInt("aiFont",100));
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest request){
                Uri uri=request.getUrl();String path=uri.getPath();
                if("https".equals(uri.getScheme())&&"app.noteask.local".equals(uri.getHost())&&path!=null&&!path.contains("..")&&(path.equals("/chat.html")||path.startsWith("/vendor/"))){
                    String mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":path.endsWith(".woff2")?"font/woff2":path.endsWith(".woff")?"font/woff":path.endsWith(".ttf")?"font/ttf":"text/html";
                    try{return new WebResourceResponse(mime,"utf-8",ui.getAssets().open(path.substring(1)));}catch(Exception ignored){}
                }
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView v,String url){ready=true;renderSoon();}
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                if(r.hasGesture()&&"noteask".equals(r.getUrl().getScheme()))go(r.getUrl());return true;
            }
        });
        chat.addView(web,new FrameLayout.LayoutParams(-1,-1));
        empty=new ImageView(ui);empty.setImageResource(R.drawable.ic_deepseek_whale);empty.setColorFilter(ui.dark?0xff31476d:0xffdee8fc);
        empty.setContentDescription("伴读");chat.addView(empty,new FrameLayout.LayoutParams(d(90),d(80),Gravity.CENTER));
        web.loadUrl("https://app.noteask.local/chat.html");
        var dock=ui.pad(ui.col(),12,5,12,12);root.addView(dock,-1,-2);
        attachments=new HorizontalScrollView(ui);attachments.setHorizontalScrollBarEnabled(false);chips=ui.row();attachments.addView(chips);
        dock.addView(attachments,-1,-2);attachments.setVisibility(View.GONE);
        composer=ui.pad(ui.col(),7,5);composer.setBackground(ui.panel(ui.rail,20));dock.addView(composer,-1,-2);
        input=ui.editor("发消息","");input.setSingleLine(false);input.setMinLines(1);input.setMaxLines(5);input.setGravity(Gravity.START|Gravity.TOP);
        input.setTextSize(15.5f);input.setHintTextColor(ui.muted);input.setContentDescription("给伴读发送消息");input.setBackgroundColor(Color.TRANSPARENT);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_SEND);ui.pad(input,9,8,9,5);
        composer.addView(input,-1,-2);
        var buttons=ui.row();composer.addView(buttons,-1,d(40));
        buttons.addView(ui.icon("plus","添加图片或文件",ui.ink,21,this::add),d(38),d(38));ui.gap(buttons,1);
        scopeButton=ui.text("",12,ui.blue,true);
        var scopeRow=ui.row();scopeRow.addView(ui.icon("book-open","阅读范围",ui.blue,18,null),d(28),d(36));scopeRow.addView(scopeButton);
        scopeRow.setContentDescription("阅读范围");ui.tap(scopeRow,this::scopeOptions);buttons.addView(scopeRow);ui.gap(buttons,3);
        buttons.addView(ui.icon("brain-circuit","思考强度",ui.muted,19,this::effort),d(37),d(38));ui.spring(buttons);
        sendBox=new FrameLayout(ui);buttons.addView(sendBox,d(38),d(38));ui.gap(buttons,2);
        input.setOnKeyListener((v,key,event)->{
            if(key==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN&&!event.isShiftPressed()&&(event.isCtrlPressed()||event.getDeviceId()>0)){
                send();return true;}return false;
        });
        input.setOnEditorActionListener((v,action,event)->{if(action==EditorInfo.IME_ACTION_SEND){send();return true;}return false;});
        WhaleUi.changed(input,value->{if(!writing&&session!=null){session.questionDraft=value;main.removeCallbacks(draft);main.postDelayed(draft,540);updateSend();}});
    }
    void bind(PaperViewport view){
        if(paper==view&&session!=null){renderSoon();return;}
        save();if(session!=null&&session.listener==listener)session.listener=null;
        paper=view;session=session(view);session.listener=listener;view.words.syncClips(session);
        scope=ui.getSharedPreferences(session.storageKey,0).getString("range",ui.options.getString("scope","auto"));
        crop=null;cropPage=-1;lastChips="";lastIssue=session.status;
        writing=true;input.setText(session.editableDraft());input.setSelection(input.length());writing=false;
        contentEpoch++;resetting=true;web.setAlpha(0);
        busy=session.busy;lastCount=session.history.length();render();
    }
    static Session session(PaperViewport view){return Session.forDocument(view.ui,"笔记-"+view.doc.book.id);}
    void save(){if(session!=null){main.removeCallbacks(draft);session.save();}}
    void resume(){
        if(session==null||closed)return;
        session.listener=listener;
        if(!session.editableDraft().contentEquals(input.getText())){
            writing=true;input.setText(session.editableDraft());input.setSelection(input.length());writing=false;
        }
        paper.words.syncClips(session);renderSoon();
    }
    void scope(String choice){
        scope=choice;var edit=ui.getSharedPreferences(session.storageKey,0).edit();
        if(choice.equals(ui.options.getString("scope","auto")))edit.remove("range");else edit.putString("range",choice);
        edit.apply();render();
    }
    void submitQuote(PaperViewport v,boolean translate){
        if(!v.words.has())return;String s=v.words.quote();
        if(session.busy||session.importing){ui.info("请等本次回答结束");return;}
        crop=v.words.crop();cropPage=v.words.p;session.addExcerpt(s);
        if(session.excerpts.contains(s)){v.words.temporary();v.words.clear();}
        render();
        if(translate){
            String draftText=input.getText().toString();
            if(draftText.isEmpty()&&session.excerpts.size()==1){input.setText("翻译选文，保留公式和术语。外语译为中文，中文译为英文。");send();}
            else{input.setText((draftText.isEmpty()?"":draftText+"\n")+"翻译暂存选文，保留公式和术语。");input.setSelection(input.length());ui.showKeyboard(input);}
        }else ui.showKeyboard(input);
    }
    void go(Uri link){
        if(session==null||paper==null||paper.closed)return;
        try{
            int n=Integer.parseInt(link.getLastPathSegment());String op=link.getHost();
            if("page".equals(op)){if(n>0&&n<=paper.size()){ui.returnToPage();paper.jump(n-1,true);}else ui.info("页码超出当前文档");return;}
            var m=session.display().optJSONObject(n);if(m==null||!"assistant".equals(m.optString("role")))return;
            String s=m.getString("content");
            if("copy".equals(op))ui.copyText(s);
            else if("into".equals(op)){ui.returnToPage();ui.insertText(paper,paper.page(),paper.center(),"quote",s,null);}
            else if("retry".equals(op)&&!session.busy&&n>=1&&n==session.history.length()-1){
                var q=session.history.optJSONObject(n-1);if(q==null)return;
                String text=q.optString("content");String phrase=TurnEngine.coreQuestion(text);
                int a=text.indexOf("<选文>\n"),z=text.lastIndexOf("\n</选文>");
                if(a>=0&&z>a)session.addExcerpt(text.substring(a+5,z));
                if(session.attachments.isEmpty())session.attachments.addAll(Attachment.readList(q.optJSONArray("attachments")));
                if(input.length()==0){input.setText(phrase);send();}else ui.info("已保留当前草稿");
            }
        }catch(Exception ignored){}
    }
    void renderSoon(){if(closed||refreshing)return;refreshing=true;main.postDelayed(renderNow,session!=null&&session.busy?95:8);}
    void render(){
        refreshing=false;if(closed||session==null||paper==null||paper.closed)return;
        Config config=new Config(ui);String type=ApiPresets.label(config.model()).replace("DeepSeek V4.1 Flash","DeepSeek Flash");
        model.setText(ui.conversationOnly?paper.doc.book.title()+"  ﹀":type);
        model.setContentDescription(ui.conversationOnly?"切换文档对话 "+paper.doc.book.title():"模型设置 "+type);
        detach.setVisibility(ui.conversationOnly?View.GONE:View.VISIBLE);
        var close=header.getChildAt(header.getChildCount()-1);
        close.setContentDescription(ui.conversationOnly?"回到原文":"关闭伴读");
        scopeButton.setText(scope.equals("auto")?"":ReadingPlan.cut(NotebookSettings.scopeName(scope),6));
        if(busy&&!session.busy&&session.history.length()>lastCount&&session.excerpts.isEmpty()){
            paper.words.syncClips(session);crop=null;cropPage=-1;scope=ui.options.getString("scope","auto");
            writing=true;input.setText(session.questionDraft);input.setSelection(input.length());writing=false;
        }
        if(busy&&!session.busy&&session.history.length()==lastCount&&input.length()==0&&!session.questionDraft.isEmpty()){
            writing=true;input.setText(session.questionDraft);input.setSelection(input.length());writing=false;
        }
        busy=session.busy;lastCount=session.history.length();
        if(!session.status.equals(lastIssue)){
            lastIssue=session.status;
            if(!session.busy&&!session.importing&&!lastIssue.isEmpty()&&!lastIssue.matches("^(已暂存|已恢复|附件已就绪|这段选文已经暂存).*"))ui.info(lastIssue);
        }
        empty.setVisibility(session.history.length()==0&&!session.busy&&session.pendingQuestion.isEmpty()&&session.answer.isEmpty()?View.VISIBLE:View.GONE);
        chips();updateSend();
        if(ready){
            String progress=busy?ReadingPlan.cut(session.status.replace("…",""),15):"";
            int stamp=contentEpoch;
            String reset=resetting?"window.renderChat([], '', false);window.scrollTo(0,0);":"";
            String bottom=resetting?"window.scrollTo(0,document.documentElement.scrollHeight);":"";
            resetting=false;
            web.evaluateJavascript(reset+"window.bookMode=true;document.body.classList.toggle('night',"+ui.dark+");window.progressLabel="+JSONObject.quote(progress)+";window.renderChat("+session.display()+","+JSONObject.quote(session.reasoning)+","+busy+");"+bottom,
                    ignored->{if(stamp==contentEpoch&&!closed)web.setAlpha(1);});
        }
    }
    void updateSend(){
        if(session==null)return;boolean running=session.busy;
        boolean ready=running||!session.importing&&(input.length()>0||!session.attachments.isEmpty()||!session.excerpts.isEmpty());
        String state=running?"stop":ready?"send":"none";if(state.equals(sendBox.getTag()))return;
        sendBox.setTag(state);sendBox.removeAllViews();sendBox.setBackground(ui.bg(ready?0xff3468e8:ui.dark?0xff364258:0xffd8e1f1,21));
        var button=ui.icon(running?"square":"arrow-up",running?"停止":"发送",Color.WHITE,running?15:21,()->{if(session.busy)session.cancel();else send();});
        if(running)button.solid(true);button.setEnabled(ready);sendBox.addView(button,-1,-1);
    }
    void send(){
        if(paper==null||session==null||session.busy||session.importing||paper.closed)return;
        String q=input.getText().toString().trim();if(q.isEmpty()&&session.excerpts.isEmpty()&&session.attachments.isEmpty())return;
        var cfg=new Config(ui);if(!cfg.hasToken(cfg.base())){modelSettings();return;}
        ui.hideKeyboard();var index=paper.doc.index;int focus=paper.page()+1;String requested=scope;
        RectF clip=cropPage==focus-1&&crop!=null?new RectF(crop):null;
        boolean attached=false;for(Attachment f:session.attachments)if(f.path.equals(paper.doc.book.pdf().getPath())||f.path.equals(paper.doc.book.original().getPath()))attached=true;
        // Lease the original page index before the worker starts. A quick tab change
        // can close the viewport while the request is still queued.
        ReadingPlan.Source source=attached?null:index.source(focus,requested,clip);
        session.send("",q,source==null?null:()->source);
        if(!session.busy&&source!=null)source.close();
        if(session.busy){writing=true;input.setText("");writing=false;busy=true;render();}
    }
    void chips(){
        String sig=session.excerpts.toString()+"/"+session.importing;for(var a:session.attachments)sig+=a.path;
        if(sig.equals(lastChips))return;lastChips=sig;chips.removeAllViews();
        for(var quote:new ArrayList<>(session.excerpts)){
            var refs=ReadingRange.explicitlyQuoted(quote);
            String title=refs.isEmpty()?ReadingPlan.cut(quote.replace('\n',' '),15):"第 "+refs.iterator().next()+" 页 · "+(quote.contains("〔读者批注")?"批注":"选文");
            chip(title,null,()->previewQuote(quote),()->{
                session.excerpts.remove(quote);paper.words.syncClips(session);
                if(session.excerpts.isEmpty()){crop=null;cropPage=-1;}session.save();render();
            });
        }
        for(Attachment file:new ArrayList<>(session.attachments)){
            chip(file.name,file.image?file.path:null,()->preview(file),()->{session.attachments.remove(file);session.save();render();});
        }
        if(session.importing)chips.addView(new ProgressBar(ui),d(28),d(28));
        attachments.setVisibility(chips.getChildCount()==0?View.GONE:View.VISIBLE);
        if(chips.getChildCount()>0)attachments.post(()->attachments.fullScroll(View.FOCUS_RIGHT));
    }
    void chip(String label,String picture,Runnable show,Runnable remove){
        var line=ui.pad(ui.row(),5,4,2,4);line.setBackground(ui.bg(ui.soft,12));
        if(picture!=null){
            ImageView thumb=new ImageView(ui);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);thumb.setBackground(ui.bg(ui.base,8));thumb.setClipToOutline(true);
            thumb.setContentDescription("预览 "+label);line.addView(thumb,d(54),d(47));ui.tap(thumb,show);
            Shelf.PREVIEWS.execute(()->{Bitmap bmp=decode(picture,240);thumb.post(()->{if(!closed&&bmp!=null)thumb.setImageBitmap(bmp);});});
        }else{
            var title=ui.shortText(ui.pad(ui.text(label,12,ui.ink,false),5,6));title.setMaxWidth(d(159));line.addView(title);ui.tap(title,show);
        }
        var x=ui.icon("x","移除 "+label,ui.muted,15,()->{if(!session.busy)remove.run();});
        line.addView(x,d(28),d(31));var lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(0,0,d(7),d(7));chips.addView(line,lp);
    }
    static Bitmap decode(String path,int lim){
        try{BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeFile(path,opt);
            opt.inSampleSize=1;while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>lim)opt.inSampleSize*=2;
            opt.inJustDecodeBounds=false;return BitmapFactory.decodeFile(path,opt);
        }catch(Exception|OutOfMemoryError e){return null;}
    }
    void previewQuote(String q){
        String pretty=q.replace("〔读者批注，可能是疑问或假设，非教材结论〕","\n我的批注\n").replace("〔原文前后〕","\n上下文\n").replace("〔批注所指原文〕","\n原句\n");
        var t=ui.pad(ui.label(pretty),20,18);t.setTextIsSelectable(true);
        var dialog=new AlertDialog.Builder(ui).setView(ui.scroll(t)).setPositiveButton("完成",null).create();ui.showDialog(dialog,460);
    }
    void preview(Attachment f){
        if(!f.image){ui.info(f.name);return;}
        var image=new ImageView(ui);image.setAdjustViewBounds(true);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ui.work(()->decode(f.path,2260),bmp->{if(bmp==null){ui.info("图片暂时无法读取");return;}image.setImageBitmap(bmp);
            var dialog=new AlertDialog.Builder(ui).setView(image).setNegativeButton("关闭",null).setPositiveButton("移除",(d,w)->{
                if(!session.busy){session.attachments.remove(f);session.save();render();}
            }).create();ui.showDialog(dialog,624);});
    }
    void add(){
        if(session.busy||session.importing)return;
        var m=ui.menu("添加").option("image","相册",()->pick(true)).option("file-plus","文件",()->pick(false))
            .option("scan","当前页图片",this::attachPage);
        if(paper.doc.book.pdf().isFile())m.option("file-text","原 PDF",this::original);
        m.option("book-open","阅读范围",this::scopeOptions).show();
    }
    void attachPage(){
        if(session.attachments.size()>=4){ui.info("请先移除一个附件");return;}
        var b=paper.doc.book;int page=paper.page();Session target=session;target.importing=true;target.changed();
        Shelf.IO.execute(()->{
            Attachment a=null;
            try{
                InkStore.barrier();Bitmap image=PageOutput.snapshot(b,page,1900);File folder=new File(ui.getFilesDir(),"attachments");folder.mkdirs();File f=new File(folder,Book.uuid()+".jpg");
                try(OutputStream out=new FileOutputStream(f)){image.compress(Bitmap.CompressFormat.JPEG,92,out);}finally{image.recycle();}
                a=new Attachment();a.image=true;a.path=f.getPath();a.name="第"+(page+1)+"页.jpg";a.size=f.length();a.mime="image/jpeg";
            }catch(Exception ignored){}
            Attachment result=a;target.main.post(()->{target.importing=false;if(result!=null)target.attachments.add(result);else target.status="当前页生成失败";target.save();target.changed();});
        });
    }
    void original(){
        var b=paper.doc.book;if(!b.pdf().isFile())return;
        if(session.attachments.size()>=4){ui.info("附件已满");return;}
        for(Attachment a:session.attachments)if(b.pdf().getPath().equals(a.path))return;
        Attachment a=new Attachment();a.image=false;a.mime="application/pdf";a.path=b.pdf().getPath();a.name=b.title()+".pdf";a.size=b.pdf().length();
        if(a.size>100L*1024*1024){ui.info("原件过大，可以指定页码范围");scopeOptions();return;}
        session.attachments.add(a);session.save();render();
    }
    void pick(boolean photos){
        pickerOwner=session.documentTitle;
        Intent i=new Intent(photos?Intent.ACTION_PICK:Intent.ACTION_OPEN_DOCUMENT);
        if(photos)i.setDataAndType(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*");
        else i.addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{ui.startActivityForResult(i,photos?PHOTO:FILE);}catch(Exception e){if(photos)pick(false);else ui.info("文件选择器不可用");}
    }
    void receive(Intent data){
        Session target=pickerOwner==null?session:Session.forDocument(ui,pickerOwner);pickerOwner=null;
        ui.guarded(()->target.importUris(IntakeFormats.uris(data)));
    }
    void scopeOptions(){
        var m=ui.menu("阅读范围");
        for(String choice:new String[]{"auto","selection","current","all","off"})
            m.option(scope.equals(choice)?"check":"book-open",NotebookSettings.scopeName(choice),()->scope(choice));
        m.option("files","指定页码",()->ui.ask("指定页码","例如 12-18",String.valueOf(paper.page()+1),v->ui.guarded(()->{
            List<Integer> range=PageOutput.range(v,paper.size());
            if(!v.trim().matches("\\d+\\s*[-~～—]?\\s*\\d*")){ui.info("请选择一段连续页码");return;}
            scope((range.get(0)+1)+"-"+(range.get(range.size()-1)+1));
        })));
        if(session.evidence!=null&&!session.evidence.isEmpty())m.divider().option("history","上次阅读",session.evidence,()->previewQuote(session.evidence));
        m.show();
    }
    void effort(){
        var m=ui.menu("思考强度");var c=new Config(ui);for(String id:ApiPresets.efforts(c.model()))m.option(id.equals(c.effort())?"check":"brain-circuit",ApiPresets.effortLabel(id),()->{
            ui.guarded(()->{c.saveProfile(ApiPresets.provider(c.base()),c.base(),c.model(),c.prompt(),id,c.token(),true);render();});
        });m.show();
    }
    void menu(){
        var actions=ui.menu("本篇对话")
            .option(ui.conversationOnly?"book-open":"maximize-2",ui.conversationOnly?"回到原文":"全屏对话",()->{if(ui.conversationOnly)ui.returnToPage();else ui.expandConversation();})
            .option("history","切换文档对话",ui::chooseConversation);
        if(ui.conversationOnly&&ReadingBridge.installed(ui,ReadingBridge.COMPANION)){
            actions.option("message-circle","伴读首页",()->openCompanion("home"))
                .option("download","本地下载",()->openCompanion("downloads"));
        }
        actions.option("book-open","阅读范围",this::scopeOptions)
            .option("settings-2","模型与连接",this::modelSettings)
            .option("a-large-small","回答字号",()->{var m=ui.menu("回答字号");for(int size:new int[]{90,100,110,120,135})m.option("type",size+"%",()->{
                ui.options.edit().putInt("aiFont",size).apply();web.getSettings().setTextZoom(size);});m.show();})
            .option("archive-restore","恢复本篇旧对话",this::restore)
            .option("trash-2","清空本篇对话",()->ui.confirm("移入对话回收站？","笔记和批注保持不变。","移入",()->ui.guarded(()->{
                session.archive();input.setText("");paper.words.temporary.clear();paper.invalidate();render();
            }))).show();
    }
    void openCompanion(String page){
        save();ui.hideKeyboard();
        if(!ReadingBridge.showCompanion(ui,page))ui.info("请检查大肥鱼伴读是否已安装");
    }
    void restore(){
        var trash=ui.getSharedPreferences("conversation_trash",0);var m=ui.menu("对话回收站");int n=0;
        for(String id:trash.getAll().keySet())try{
            var entry=new JSONObject(trash.getString(id,""));
            if(!entry.optBoolean("restored")&&session.documentTitle.equals(entry.optString("title"))){
                String label="以前的对话 "+(++n);m.option("history",label,()->ui.guarded(()->{Session.restore(ui,id);input.setText(session.questionDraft);render();}));
            }
        }catch(Exception ignored){}if(n==0)ui.info("暂无可恢复的对话");else m.show();
    }
    void modelSettings(){ui.startActivity(new Intent(ui,SettingsActivity.class).putExtra("settings",true));}
    void close(){
        if(closed)return;closed=true;save();if(session!=null&&session.listener==listener)session.listener=null;
        main.removeCallbacksAndMessages(null);chat.removeView(web);web.stopLoading();web.destroy();
    }
}
