package io.github.dafeiyu.noteask;

import android.content.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import java.util.*;
import java.util.concurrent.Executors;

/** Local downloads are initiated here or from search. QQ automation belongs on the PC. */
public final class JmActivity extends AppCompatActivity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService catalog=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService archiveLookups=Executors.newFixedThreadPool(2);
    private final Set<String> inspected=new HashSet<>(),backfill=new HashSet<>(),checking=new HashSet<>();
    private static final List<String> WATCH=List.of("jm_queue","jm_downloads_v1","destinations","jm_delivery",
            JmSeries.PREF,JmHistory.PREF,JmDetails.PREF,JmFiling.PREF);
    private EditText number;
    private TextView status,chapterSummary,clearAll,preview;
    private LinearLayout rows;
    private String last="";
    private int shown=16;
    private long lastRequest;
    private boolean watching;
    private final Runnable refresh=this::render;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(p,key)->{
        if(watching){last="";if(p==JmSeries.prefs(this))summary();main.removeCallbacks(refresh);main.postDelayed(refresh,80);}
    };
    static void openDownloads(Context c){
        if(BuildConfig.NOTES_EDITION){c.startActivity(new Intent(c,JmActivity.class));return;}
        try{
            if(c.getPackageManager().getPackageInfo(ReadingBridge.COMPANION,0).getLongVersionCode()>=45
                    &&ReadingBridge.showCompanion(c,"downloads"))return;
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        c.startActivity(new Intent(c,JmActivity.class));
    }
    @Override protected void onCreate(Bundle state){
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(state);
        if(BuildConfig.PHONE_EDITION||ProfileIntake.user()!=0){finish();return;}
        BackgroundControl.hideOwnCards(this);
        LinearLayout page=Palette.page(this,"本地下载");
        var box=Palette.card(this);page.addView(box);
        var head=Ui.row(this);box.addView(head);
        head.addView(Palette.text(this,"JM Comic",21,Palette.TEXT,true),weight());
        head.addView(Palette.action(this,"搜索作品与 B 站",v->startActivity(new Intent(this,JmLookupActivity.class))));
        Ui.gap(box,9);
        var line=Ui.row(this);box.addView(line);
        number=Palette.input(this,"输入 JM 编号",1);
        number.setSingleLine();number.setGravity(Gravity.CENTER_VERTICAL);
        number.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        number.setImeOptions(EditorInfo.IME_ACTION_GO);number.setOnEditorActionListener((v,a,e)->{
            if(a==EditorInfo.IME_ACTION_GO){submit();return true;}return false;
        });
        number.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        number.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        var lp=new LinearLayout.LayoutParams(0,dp(51),1);lp.setMarginEnd(dp(10));line.addView(number,lp);
        preview=Palette.action(this,"查页数",v->preview());line.addView(preview);
        line.addView(Palette.button(this,"下载 PDF",true,v->submit()),-2,dp(49));
        Ui.gap(box,9);
        status=Palette.text(this,"",14,Palette.BLUE,false);box.addView(status);status.setVisibility(View.GONE);
        var path=Ui.row(this);box.addView(path);
        path.addView(Palette.icon(this,"folder","目录",Palette.SOFT,null),dp(36),dp(36));
        path.addView(Palette.text(this,JmDownloads.DISPLAY,14,Palette.SOFT,false),weight());
        path.addView(Palette.action(this,"打开下载",v->{
            try{startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));}
            catch(ActivityNotFoundException e){say("可在文件管理中打开「"+JmDownloads.DISPLAY+"」");}
        }));
        var settings=Ui.row(this);box.addView(settings);settings.setGravity(Gravity.CENTER_VERTICAL);
        settings.setContentDescription("JM 下载设置");settings.setOnClickListener(v->JmChapterSettings.show(this,this::summary));
        settings.addView(Palette.icon(this,"settings","下载选项",Palette.BLUE,null),dp(36),dp(42));
        settings.addView(Palette.text(this,"下载设置",14,Palette.TEXT,true));
        chapterSummary=Palette.text(this,"",14,Palette.BLUE,false);
        chapterSummary.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        settings.addView(chapterSummary,weight());summary();
        Ui.gap(page,18);
        var h=Ui.row(this);h.addView(Palette.text(this,"下载记录",16,Palette.TEXT,true),weight());
        clearAll=Palette.action(this,"清空记录",v->confirmClear(JmHistory.rows(this),true));
        h.addView(clearAll);
        h.addView(Palette.action(this,"网络检测",v->startActivity(new Intent(this,JmCheckActivity.class))));
        page.addView(h);Ui.gap(page,7);
        rows=Ui.column(this);page.addView(rows);
    }
    private void summary(){
        if(chapterSummary!=null)chapterSummary.setText("先下 "+JmSeries.initialCount(this)+" 章  ·  "+
            (JmSeries.auto(this)?"预取下一章":"按需下载")+"  ›");
    }
    private int dp(int n){return Ui.dp(this,n);}
    private static LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,-2,1);}
    private void say(String msg){if(!isFinishing()){status.setVisibility(View.VISIBLE);status.setText(msg);}}
    private void preview(){
        String id=JmInbox.code(number.getText().toString(),true);
        if(id.isEmpty()){say("请输入 JM 编号");return;}
        long ticket=++lastRequest;
        preview.setEnabled(false);say("正在查询 JM"+id+"…");
        var app=getApplicationContext();
        catalog.execute(()->{
            var series=JmSeries.read(app,id);
            String owner=series==null?id:series.owner;
            boolean offline=false;
            try{
                var meta=JmMeta.lookup(owner);
                JmDetails.save(app,owner,meta.title,meta.pages);
            }catch(Exception e){offline=true;}
            var details=JmDetails.read(app,id,series);
            String counts=details.counts(series!=null);
            String result=(details.title.isEmpty()?"JM"+id:details.title)+"  ·  "+
                    (counts.isEmpty()?"页数暂不可用":counts)+(offline?"  ·  查询失败":"");
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                preview.setEnabled(true);
                if(ticket!=lastRequest)return;
                if(id.equals(JmInbox.code(number.getText().toString(),true)))say(result);
                else status.setVisibility(View.GONE);
            });
        });
    }
    private void confirmClear(List<JmQueue.Row> rows,boolean all){
        var snapshot=new ArrayList<JmQueue.Row>();
        for(var row:rows)if(JmHistory.clearable(this,row))snapshot.add(row);
        if(snapshot.isEmpty()){say("暂无可清除的记录");return;}
        new AlertDialog.Builder(this).setTitle(all?"清空 "+snapshot.size()+" 条下载记录？":"移除这条下载记录？")
            .setMessage("保留 PDF、笔记和章节目录，下载中的任务会继续。")
            .setNegativeButton("取消",null).setPositiveButton(all?"清空":"移除",(dialog,which)->{
                int count=JmHistory.clear(this,snapshot);
                if(all)shown=16;
                last="";render();
                Toast.makeText(this,"已移除 "+count+" 条记录",Toast.LENGTH_SHORT).show();
            }).show();
    }
    private void fill(String id,boolean manual){
        if(!checking.add(id))return;
        backfill.add(id);
        var app=getApplicationContext();
        (manual?catalog:archiveLookups).execute(()->{
            boolean found=false;
            try{
                var meta=JmMeta.lookup(id);
                if(Thread.currentThread().isInterrupted())return;
                JmDetails.save(app,id,meta.title,meta.pages);
                found=meta.pages>0||!meta.title.isEmpty();
            }catch(Exception ignored){}
            boolean ok=found;
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                checking.remove(id);
                if(manual&&!ok)say("JM"+id+" 暂时无法取得作品信息");
                if(watching){last="";render();}
            });
        });
    }
    private void retryFiling(JmQueue.Row row){
        var app=getApplicationContext();say("正在整理到「本子」…");
        io.execute(()->{
            boolean ok=JmFiling.file(app,row);
            main.post(()->{if(!isDestroyed())say(ok?"已整理到笔记库":"暂时无法归档，请检查存储空间");});
        });
    }
    private void submit(){
        String id=JmInbox.code(number.getText().toString(),true);
        if(id.isEmpty()){say("请输入 1 至 12 位数字，可以带 JM 前缀");return;}
        queue(id,true);
    }
    private void queue(String id,boolean typed){
        var app=getApplicationContext();
        String input=number.getText().toString();
        long ticket=++lastRequest;
        say("正在核对 JM"+id+"…");
        io.execute(()->{
            boolean exists=JmSeries.ready(app,id);
            if(exists&&JmHistory.restore(app,id))JmFiling.recover(app);
            String result=exists?"":JmQueue.add(app,id,false,true);
            JmQueue.Row task=exists?null:JmQueue.local(app,id);
            boolean accepted=exists||task!=null&&(JmQueue.WAIT.equals(task.state)||JmQueue.READY.equals(task.state));
            main.post(()->{
                if(isFinishing()||isDestroyed())return;
                if(ticket==lastRequest){
                    if(typed&&accepted&&input.contentEquals(number.getText())){
                        number.setText("");number.clearFocus();
                        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(number.getWindowToken(),0);
                    }
                    if(exists)export(id);else say(result);
                }
                render();
            });
        });
    }
    private void export(String id){
        say("正在核对本地文件…");
        io.execute(()->{
            boolean ok=JmDownloads.publish(this,id);
            main.post(()->{if(!isDestroyed()){say(ok?"已在下载目录中":"下载目录暂时无法写入，阅读副本已保留");last="";render();}});
        });
    }
    private void note(String id){
        say("正在准备导入…");
        io.execute(()->{
            var location=JmDownloads.location(this,id);
            if(location==null&&JmDownloads.publish(this,id))location=JmDownloads.location(this,id);
            final var uri=location;
            main.post(()->{
                if(isFinishing()||isDestroyed())return;
                if(uri==null){say("文件尚未保存完成，请稍后点「保存到下载」");return;}
                if(BuildConfig.NOTES_EDITION)startActivity(ReadingBridge.toNotes(List.of(uri),"application/pdf"));
                else startActivity(new Intent(this,FileInboxActivity.class).setAction(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf"));
            });
        });
    }
    private void render(){
        if(rows==null)return;List<JmQueue.Row> items=JmHistory.rows(this);
        main.removeCallbacks(refresh);
        boolean canClear=items.stream().anyMatch(row->JmHistory.clearable(this,row));
        clearAll.setEnabled(canClear);clearAll.setVisibility(canClear?View.VISIBLE:View.GONE);
        if(watching&&items.stream().anyMatch(r->JmQueue.WAIT.equals(r.state)))main.postDelayed(refresh,950);
        boolean toWhale=BuildConfig.NOTES_EDITION||ReadingBridge.newTarget(this);
        boolean autoFile=JmFiling.enabled(this);
        StringBuilder signature=new StringBuilder("n="+shown+":"+toWhale);
        signature.append(':').append(items.size());
        for(int i=0;i<Math.min(shown,items.size());i++){
            var row=items.get(i);
            signature.append(row.token).append(row.state).append(JmQueue.progress(row)).append(JmDownloads.state(this,row.id));
        }
        if(last.equals(signature.toString()))return;last=signature.toString();
        rows.removeAllViews();
        if(items.isEmpty()){
            var card=Palette.card(this);
            card.addView(Palette.text(this,"暂时没有下载",16,Palette.TEXT,true));
            rows.addView(card);return;
        }
        for(int i=0;i<Math.min(shown,items.size());i++){
            JmQueue.Row row=items.get(i);String id=row.id;
            var card=Palette.card(this);rows.addView(card);Ui.gap(rows,12);
            var top=Ui.row(this);
            JmSeries series=JmSeries.read(this,id);
            JmDetails info=JmDetails.read(this,id,series);
            String owner=series==null?id:series.owner;
            boolean ready=JmQueue.READY.equals(row.state)&&JmQueue.pdf(this,id).isFile();
            if(ready&&!row.sample()&&info.local==0&&inspected.add(id)){
                var app=getApplicationContext();
                io.execute(()->JmDetails.inspect(app,id));
            }
            if(watching&&ready&&!row.remote&&!row.sample()&&info.title.isEmpty()&&!backfill.contains(owner))fill(owner,false);
            top.addView(Palette.text(this,info.title.isEmpty()?row.title():info.title,17,Palette.TEXT,true),weight());
            if(series!=null){
                var chapters=Palette.action(this,JmChapters.label(series,id),v->JmChapters.show(this,series,id,
                    selected->JmChapters.request(this,selected,()->startActivity(new Intent(this,JmReader.class).putExtra("id",selected)))));
                chapters.setContentDescription("章节目录");top.addView(chapters);
            }
            if(JmHistory.clearable(this,row))top.addView(Palette.icon(this,"close","移除这条下载记录",Palette.SOFT,
                    v->confirmClear(List.of(row),false)),dp(44),dp(44));
            card.addView(top);
            String counts=info.counts(series!=null);
            String date=new java.text.SimpleDateFormat("MM/dd  HH:mm",Locale.CHINA).format(new Date(row.created));
            String caption=(info.title.isEmpty()?"":"JM"+id+"  ·  ")+(counts.isEmpty()?"":counts+"  ·  ")+date;
            card.addView(Palette.text(this,caption,13,Palette.SOFT,false));
            var actions=Ui.row(this);
            String detail;
            if(ready){
                detail=JmDownloads.state(this,id);if(detail.isEmpty())detail="可在伴读中阅读";
                actions.addView(Palette.action(this,"阅读",v->startActivity(new Intent(this,JmReader.class).putExtra("id",id))));
                if(autoFile&&JmFiling.eligible(row)){
                    if(JmFiling.filed(this,row)){
                        detail+="  ·  笔记已整理";
                        actions.addView(Palette.action(this,"在笔记中打开",v->note(id)));
                    }
                    else if(JmFiling.failed(this,row)){
                        detail+="  ·  归档未完成";
                        actions.addView(Palette.action(this,"重试归档",v->retryFiling(row)));
                    }else detail+="  ·  正在归档";
                }else actions.addView(Palette.action(this,toWhale?"导入大肥鱼笔记":"导入 Notein",v->note(id)));
                actions.addView(Palette.action(this,"保存到下载",v->export(id)));
            }else if(JmQueue.WAIT.equals(row.state)){
                detail=JmQueue.progress(row);if(detail.isEmpty())detail="等待下载";
                actions.addView(Palette.action(this,"取消",v->{JmQueue.cancel(this,row);JmJob.schedule(this);render();}));
            }else{
                detail=row.note.isEmpty()?"任务未完成":row.note;
                actions.addView(Palette.action(this,"重试",v->queue(id,false)));
            }
            if(!row.sample()&&(info.title.isEmpty()||info.pages==0)&&!JmQueue.WAIT.equals(row.state)){
                var lookup=Palette.action(this,checking.contains(owner)?"查询中…":info.title.isEmpty()?"补全标题":"查页数",v->fill(owner,true));
                lookup.setEnabled(!checking.contains(owner));actions.addView(lookup);
            }
            card.addView(Palette.text(this,detail,14,Palette.SOFT,false));
            var scroller=new HorizontalScrollView(this);scroller.setHorizontalScrollBarEnabled(false);
            scroller.addView(actions);card.addView(scroller,-1,-2);
        }
        if(items.size()>shown)rows.addView(Palette.action(this,"更多下载",v->{shown+=16;render();}));
    }
    @Override protected void onResume(){
        super.onResume();if(rows==null)return;
        watching=true;last="";summary();
        for(String key:WATCH)
            getSharedPreferences(key,0).registerOnSharedPreferenceChangeListener(changed);
        JmJob.schedule(this);JmFiling.recover(this);render();
    }
    @Override protected void onPause(){
        watching=false;
        for(String key:WATCH)
            getSharedPreferences(key,0).unregisterOnSharedPreferenceChangeListener(changed);
        main.removeCallbacks(refresh);super.onPause();
    }
    @Override protected void onDestroy(){io.shutdown();catalog.shutdownNow();archiveLookups.shutdownNow();super.onDestroy();}
}
