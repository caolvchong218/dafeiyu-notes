package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;

/** Full-screen chat home; configuration stays behind the settings entry. */
public final class HomeActivity extends AppCompatActivity {
    private boolean dark;
    private int ink,muted,blue,surface,pale;
    private TextView text(String label,int size){TextView v=Ui.label(this,label,size);v.setTextColor(ink);return v;}
    private OverlayChat chat;
    private FrameLayout screen,drawer;
    private TextView document;
    private String pickerDocument;
    private LinkedBooks linked;
    private LinearLayout linkedRows;
    private int resumeTicket;
    private boolean resumed;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int dp(int n){return Ui.dp(this,n);}
    @Override public void onCreate(Bundle state){
        dark=FishTheme.dark(this);if(dark)setTheme(R.style.FishNight);
        super.onCreate(state);ink=FishTheme.ink(this);muted=FishTheme.muted(this);blue=FishTheme.blue(this);surface=FishTheme.surface(this);pale=FishTheme.pale(this);
        getWindow().getDecorView().setForceDarkAllowed(false);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        BackgroundControl.hideOwnCards(this);BubbleService.closePanel();BubbleService.ensure(this);
        if(state!=null)pickerDocument=state.getString("pickerDocument");
        screen=new FrameLayout(this);screen.setBackgroundColor(surface);
        LinearLayout page=Ui.column(this);screen.addView(page,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout bar=Ui.row(this);bar.setPadding(dp(Ui.compact(this)?8:16),dp(6),dp(Ui.compact(this)?8:16),dp(6));
        bar.addView(new Symbol(this,"panel-left","打开对话列表",ink,22,v->showDocuments()),new LinearLayout.LayoutParams(dp(46),dp(47)));
        LinearLayout captions=Ui.column(this);TextView brand=text("大肥鱼伴读",18);brand.setTypeface(null,android.graphics.Typeface.BOLD);brand.setSingleLine();brand.setEllipsize(android.text.TextUtils.TruncateAt.END);captions.addView(brand);
        document=text("",12);document.setTextColor(muted);document.setSingleLine();document.setEllipsize(android.text.TextUtils.TruncateAt.END);captions.addView(document);
        captions.setOnClickListener(v->showDocuments());bar.addView(captions,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(new Symbol(this,"square-pen","新对话",blue,21,v->newConversation()),dp(45),dp(46));
        if(BuildConfig.NOTES_EDITION)bar.addView(new Symbol(this,"book-open","返回书库",ink,21,v->openPreferred()),dp(45),dp(46));
        if(!Ui.compact(this)){
        if(!BuildConfig.PHONE_EDITION){
            bar.addView(new Symbol(this,"download","本地下载",ink,21,v->startActivity(new Intent(this,JmActivity.class))),dp(45),dp(46));
            bar.addView(new Symbol(this,"file-up","批量导入",ink,21,v->startActivity(new Intent(this,FileInboxActivity.class))),dp(45),dp(46));
        }
        if(!BuildConfig.NOTES_EDITION)bar.addView(new Symbol(this,"book-open","打开笔记",ink,21,v->openPreferred()),dp(45),dp(46));
        bar.addView(new Symbol(this,"power","阅读助手开关",ink,21,v->startActivity(new Intent(this,BackgroundControlActivity.class))),dp(45),dp(46));
        }
        bar.addView(new Symbol(this,"settings","打开设置",ink,21,v->startActivity(new Intent(this,SettingsActivity.class).putExtra("settings",true))),dp(45),dp(46));page.addView(bar);
        FrameLayout body=new FrameLayout(this);page.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        chat=new OverlayChat(this);chat.show();body.addView(chat.content(),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{int width=Math.min(r-l,dp(760));if(chat.content()!=null&&chat.content().getLayoutParams().width!=width){var lp=(FrameLayout.LayoutParams)chat.content().getLayoutParams();lp.width=width;chat.content().setLayoutParams(lp);}});
        setContentView(screen);Ui.phoneInsets(this,screen);updateTitle();
    }
    private TextView control(String label,String description,View.OnClickListener click){TextView v=text(label,23);v.setGravity(Gravity.CENTER);v.setMinimumHeight(dp(48));v.setContentDescription(description);v.setOnClickListener(click);return v;}
    void openSettings(){startActivity(new Intent(this,SettingsActivity.class).putExtra("settings",true));}
    void updateTitle(){
        if(chat==null||document==null)return;
        String label=HomeThreads.display(this,chat.document());
        document.setVisibility(HomeThreads.DEFAULT.equals(chat.document())?View.GONE:View.VISIBLE);
        if(!label.contentEquals(document.getText()))document.setText(label);
    }
    private void newConversation(){
        Session s=Session.forDocument(this,chat.document());
        if(!HomeThreads.standalone(s.documentTitle)||s.busy||s.importing||s.history.length()!=0||!s.attachments.isEmpty()
            ||!s.excerpts.isEmpty()||!s.questionDraft.isBlank()||!s.sourceDraft.isBlank()||chat.hasDraft())
            chooseThread(HomeThreads.create(this));
        else hideDocuments();
        chat.focusQuestion();
    }
    private void chooseThread(String id){
        if(!HomeThreads.visible(id))return;
        chat.switchDocument(id);HomeThreads.remember(this,id);updateTitle();hideDocuments();
    }
    private void showDocuments(){
        if(drawer!=null)return;chat.pauseEmbedded();
        drawer=new FrameLayout(this);View shade=new View(this);shade.setBackgroundColor(0x33000000);shade.setOnClickListener(v->hideDocuments());drawer.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout panel=Ui.column(this);panel.setBackgroundColor(dark?0xff151b26:0xfff7f9fd);panel.setPadding(dp(18),dp(26),dp(18),dp(20));panel.setClickable(true);
        LinearLayout identity=Ui.row(this);ImageView avatar=new ImageView(this);avatar.setImageResource(R.drawable.whale_girl_icon);avatar.setBackground(Ui.bg(Color.WHITE,22,this));avatar.setClipToOutline(true);
        identity.addView(avatar,new LinearLayout.LayoutParams(dp(44),dp(44)));TextView name=text("  大肥鱼伴读",17);name.setTypeface(null,android.graphics.Typeface.BOLD);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);identity.addView(name,new LinearLayout.LayoutParams(0,-2,1));panel.addView(identity);Ui.gap(panel,24);
        ScrollView scroll=new ScrollView(this);LinearLayout list=Ui.column(this);scroll.addView(list);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        var create=control("＋  新对话","新对话",v->newConversation());create.setTextSize(15);create.setBackground(Ui.bg(pale,14,this));create.setTextColor(blue);
        list.addView(create,new LinearLayout.LayoutParams(-1,-2));Ui.gap(list,18);
        TextView section=text("最近对话",12);section.setTextColor(muted);list.addView(section);Ui.gap(list,10);
        int topRows=list.getChildCount();
        for(String title:HomeThreads.titles(this)){
            String display=HomeThreads.display(this,title);TextView row=text(display,14);row.setMaxLines(2);row.setEllipsize(android.text.TextUtils.TruncateAt.END);row.setPadding(dp(14),dp(14),dp(14),dp(14));
            if(title.equals(chat.document())){row.setTextColor(blue);row.setBackground(Ui.bg(pale,12,this));}
            row.setOnClickListener(v->chooseThread(title));
            LinearLayout entry=Ui.row(this);entry.addView(row,new LinearLayout.LayoutParams(0,-2,1));
            ImageView trash=new ImageView(this);trash.setImageResource(R.drawable.ic_trash);trash.setColorFilter(muted);trash.setContentDescription("删除聊天："+display);trash.setPadding(dp(12),dp(12),dp(12),dp(12));trash.setOnClickListener(v->archiveDocument(title));entry.addView(trash,new LinearLayout.LayoutParams(dp(44),dp(44)));list.addView(entry,new LinearLayout.LayoutParams(-1,-2));Ui.gap(list,6);
        }
        if(list.getChildCount()==topRows){TextView empty=text("还没有对话",14);empty.setTextColor(muted);list.addView(empty);}
        Ui.gap(list,14);linkedRows=Ui.column(this);list.addView(linkedRows);showLinked(false);
        if(!BuildConfig.PHONE_EDITION){TextView resources=control("本地下载","本地下载",v->{hideDocuments();startActivity(new Intent(this,JmActivity.class));});resources.setTextSize(15);panel.addView(resources,new LinearLayout.LayoutParams(-1,-2));}
        TextView trash=control("回收站","恢复已删除的聊天记录",v->{hideDocuments();showTrash();});trash.setTextSize(14);trash.setTextColor(muted);panel.addView(trash,new LinearLayout.LayoutParams(-1,-2));
        if(BuildConfig.NOTES_EDITION){
            TextView library=control("返回书库","返回书库",v->{hideDocuments();openPreferred();});library.setTextSize(15);panel.addView(library,new LinearLayout.LayoutParams(-1,-2));
        }
        if(Ui.compact(this)){
            if(!BuildConfig.NOTES_EDITION){TextView notebook=control("返回笔记","返回 Notein 阅读",v->{hideDocuments();openNotebook(false);});notebook.setTextSize(15);panel.addView(notebook,new LinearLayout.LayoutParams(-1,-2));}
            TextView background=control("阅读助手","阅读助手开关",v->{hideDocuments();startActivity(new Intent(this,BackgroundControlActivity.class));});background.setTextSize(15);panel.addView(background,new LinearLayout.LayoutParams(-1,-2));
            if(!BuildConfig.PHONE_EDITION){TextView intake=control("导入到笔记","批量导入到笔记",v->{hideDocuments();startActivity(new Intent(this,FileInboxActivity.class));});intake.setTextSize(15);panel.addView(intake,new LinearLayout.LayoutParams(-1,-2));}
        }
        TextView settings=control("设置","API、模型与联动设置",v->{hideDocuments();startActivity(new Intent(this,SettingsActivity.class).putExtra("settings",true));});settings.setTextSize(15);panel.addView(settings,new LinearLayout.LayoutParams(-1,-2));
        drawer.addView(panel,new FrameLayout.LayoutParams(Math.min(dp(320),getResources().getDisplayMetrics().widthPixels-dp(48)),-1,Gravity.LEFT));screen.addView(drawer,new FrameLayout.LayoutParams(-1,-1));
    }
    private void showLinked(boolean expanded){
        if(linkedRows==null)return;
        linkedRows.removeAllViews();
        if(linked==null||linked.rows.isEmpty())return;
        LinearLayout bar=Ui.row(this);TextView label=text("在笔记中继续阅读",12);label.setTextColor(muted);
        bar.addView(label,new LinearLayout.LayoutParams(0,-2,1));bar.setGravity(Gravity.CENTER_VERTICAL);
        if(linked.rows.size()>4){
            TextView all=text(expanded?"收起":"全部",12);all.setTextColor(blue);all.setGravity(Gravity.CENTER);
            all.setOnClickListener(v->showLinked(!expanded));bar.addView(all,dp(48),dp(35));
        }
        linkedRows.addView(bar);Ui.gap(linkedRows,5);
        int count=0;
        for(var entry:linked.rows){
            if(!expanded&&count++>=4)break;
            LinearLayout item=Ui.column(this);item.setPadding(dp(12),dp(9),dp(10),dp(9));
            TextView title=text(entry.name,14);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);item.addView(title);
            Ui.gap(item,3);
            TextView meta=text((entry.folder.isEmpty()?"":entry.folder+"  ·  ")+"第 "+entry.page+" 页",12);
            meta.setTextColor(muted);meta.setSingleLine();meta.setEllipsize(android.text.TextUtils.TruncateAt.START);item.addView(meta);
            if(entry.current){item.setBackground(Ui.bg(pale,12,this));title.setTextColor(blue);}
            item.setOnClickListener(v->{hideDocuments();continueBook(entry);});
            linkedRows.addView(item,new LinearLayout.LayoutParams(-1,-2));Ui.gap(linkedRows,3);
        }
        Ui.gap(linkedRows,17);
    }
    private void continueBook(LinkedBooks.Entry entry){
        if(!resumed||linked==null)return;
        if(!linked.open(this,entry)){
            Toast.makeText(this,"请在大肥鱼笔记里重新打开文档",Toast.LENGTH_SHORT).show();
        }
    }
    private void hideDocuments(){if(drawer!=null){screen.removeView(drawer);drawer=null;linkedRows=null;chat.resumeEmbedded();}}
    private void archiveDocument(String title){
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("删除这份聊天？").setMessage(HomeThreads.display(this,title)+"\n\n聊天、草稿和待发送附件将移入回收站，随时可恢复。原文档和相册原图不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("移入回收站",(dialog,which)->{
                chat.pauseEmbedded();try{Session.forDocument(this,title).archive();chat.refreshDocument(title);
                    if(title.equals(chat.document())){String next=HomeThreads.current(this);chat.switchDocument(next);HomeThreads.remember(this,next);updateTitle();}
                    hideDocuments();showDocuments();Toast.makeText(this,"已移入回收站",Toast.LENGTH_SHORT).show();}
                catch(Exception e){chat.resumeEmbedded();Toast.makeText(this,e instanceof IllegalStateException?e.getMessage():"未能保存回收站备份，聊天已保留",Toast.LENGTH_LONG).show();}
            }).show();
    }
    private void showTrash(){
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();ArrayList<org.json.JSONObject> records=new ArrayList<>();
        for(var e:getSharedPreferences("conversation_trash",0).getAll().entrySet())try{var record=new org.json.JSONObject((String)e.getValue());if(!record.optBoolean("restored")&&HomeThreads.visible(record.optString("title"))){record.put("id",e.getKey());records.add(record);}}catch(Exception ignored){}
        records.sort((a,b)->Long.compare(b.optLong("time"),a.optLong("time")));
        for(var r:records){ids.add(r.optString("id"));labels.add(HomeThreads.display(this,r.optString("title"))+"\n"+new java.text.SimpleDateFormat("MM-dd HH:mm",java.util.Locale.CHINA).format(new java.util.Date(r.optLong("time"))));}
        if(ids.isEmpty()){new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("回收站").setMessage("没有待恢复的聊天").setPositiveButton("关闭",null).show();return;}
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("回收站 · 点击恢复").setItems(labels.toArray(new String[0]),(d,which)->{
            chat.pauseEmbedded();try{String title=Session.restore(this,ids.get(which));chat.refreshDocument(title);chooseThread(title);Toast.makeText(this,"聊天已恢复",Toast.LENGTH_SHORT).show();}
            catch(Exception e){Toast.makeText(this,e instanceof IllegalStateException?e.getMessage():"恢复失败，备份仍保留在回收站",Toast.LENGTH_LONG).show();}finally{chat.resumeEmbedded();}
        }).setNegativeButton("关闭",null).show();
    }
    void attachment(String label,Session target){
        if(label.equals("从书库添加 PDF")){pickPaper(target);return;}
        if(label.equals("从剪贴板暂存选文")){ClipboardManager cm=getSystemService(ClipboardManager.class);if(cm.hasPrimaryClip()){CharSequence s=cm.getPrimaryClip().getItemAt(0).getText();if(s!=null)target.addExcerpt(s.toString());}return;}
        if(label.equals("截取当前页")){openNotebook(true);return;}
        pickerDocument=target.documentTitle;
        if(label.equals("图片")){try{PhotoSelection.open(this,10);}catch(ActivityNotFoundException e){Toast.makeText(this,"没有可用的相册，请安装或启用系统图库",Toast.LENGTH_SHORT).show();}return;}
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(label.equals("图片")?"image/*":"*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(label.equals("文件"))i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","text/plain","text/markdown","text/csv","application/json","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/vnd.ms-powerpoint","application/vnd.openxmlformats-officedocument.presentationml.presentation"});
        try{startActivityForResult(i,10);}catch(ActivityNotFoundException e){Toast.makeText(this,"系统没有可用的文件选择器",Toast.LENGTH_SHORT).show();}
    }
    private void pickPaper(Session target){
        LinkedBooks.papers(this,papers->{
            if(!resumed||isFinishing()||isDestroyed()||!target.documentTitle.equals(chat.document()))return;
            if(papers==null||papers.isEmpty()){
                Toast.makeText(this,papers==null?"书库读取失败，请重试":"书库还没有 PDF",Toast.LENGTH_SHORT).show();return;
            }
            EditText search=new EditText(this);search.setHint("搜索标题或文件夹");search.setSingleLine();
            search.setPadding(dp(20),dp(12),dp(20),dp(12));
            var adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>(papers));
            search.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){
                    String key=s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                    adapter.setNotifyOnChange(false);adapter.clear();
                    for(var p:papers)if(p.toString().toLowerCase(java.util.Locale.ROOT).contains(key))adapter.add(p);
                    adapter.notifyDataSetChanged();
                }
                public void afterTextChanged(android.text.Editable s){}
            });
            new androidx.appcompat.app.AlertDialog.Builder(this).setCustomTitle(search)
                .setAdapter(adapter,(d,which)->{
                    try{target.importUris(java.util.Collections.singletonList(adapter.getItem(which).uri(this)));}
                    catch(RuntimeException e){Toast.makeText(this,"无法打开这份 PDF，请检查原件",Toast.LENGTH_SHORT).show();}
                }).setNegativeButton("取消",null).show();
        });
    }
    private void openPreferred(){
        if(BuildConfig.NOTES_EDITION){
            startActivity(new Intent().setClassName(this,ReadingBridge.COMPANION+".LibraryActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();return;
        }
        if(ReadingBridge.newTarget(this)){
            Intent i=getPackageManager().getLaunchIntentForPackage(ReadingBridge.NOTES);
            if(i!=null){startActivity(i);return;}
        }openNotebook(false);
    }
    private void openNotebook(boolean capture){
        Intent intent=getPackageManager().getLaunchIntentForPackage(NoteinLink.NOTEIN);if(intent==null){Toast.makeText(this,"尚未安装 Notein",Toast.LENGTH_SHORT).show();return;}
        String wanted=chat.document();chat.pauseEmbedded();startActivity(intent);
        if(capture)handler.postDelayed(()->{String current=NoteinAccessService.currentTitle();if(wanted.equals(current)){Session.selectDocument(this,wanted);if(!NoteinAccessService.captureCurrentPage())Toast.makeText(this,"请先在设置中开启文档关联服务",Toast.LENGTH_LONG).show();}else Toast.makeText(this,"请在 Notein 打开这份文档，再从小窗截取当前页",Toast.LENGTH_LONG).show();},900);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==10&&result==RESULT_OK&&data!=null){ArrayList<Uri> uris=new ArrayList<>();if(data.getClipData()!=null)for(int n=0;n<data.getClipData().getItemCount();n++)uris.add(data.getClipData().getItemAt(n).getUri());else if(data.getData()!=null)uris.add(data.getData());if(!uris.isEmpty())Session.forDocument(this,pickerDocument==null?chat.document():pickerDocument).importUris(uris);}}
    @Override protected void onResume(){
        super.onResume();if(dark!=FishTheme.dark(this)){recreate();return;}
        if(chat!=null){
            BubbleService.closePanel();
            String title=HomeThreads.current(this);
            chat.switchDocument(title);HomeThreads.remember(this,title);
            if(drawer==null)chat.resumeEmbedded();
            updateTitle();
        }
        int ticket=++resumeTicket;resumed=true;
        if(!LinkedBooks.supported()||!LinkedBooks.showRecent(this)){linked=null;showLinked(false);return;}
        LinkedBooks.request(this,data->{
            if(!resumed||ticket!=resumeTicket||isFinishing()||isDestroyed())return;
            linked=data;showLinked(false);
        });
    }
    @Override protected void onPause(){resumed=false;resumeTicket++;if(chat!=null)chat.pauseEmbedded();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("pickerDocument",pickerDocument);}
    @Override public void onBackPressed(){if(drawer!=null)hideDocuments();else super.onBackPressed();}
    @Override protected void onDestroy(){if(chat!=null)chat.destroy();super.onDestroy();}
}
