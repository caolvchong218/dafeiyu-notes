package io.github.dafeiyu.noteask;

import android.content.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import java.util.*;
import java.util.concurrent.Executors;

/** Local downloads are initiated here or from search. QQ automation belongs on the PC. */
public final class JmActivity extends AppCompatActivity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private EditText number;
    private TextView status,chapterSummary;
    private LinearLayout rows;
    private String last="";
    private int shown=16;
    private long lastRequest;
    private boolean watching;
    private final Runnable refresh=this::render;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(p,key)->{
        if(watching){if(p==JmSeries.prefs(this)){last="";summary();}main.removeCallbacks(refresh);main.postDelayed(refresh,80);}
    };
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
        if(rows==null)return;List<JmQueue.Row> items=JmQueue.rows(this);
        main.removeCallbacks(refresh);
        if(watching&&items.stream().anyMatch(r->JmQueue.WAIT.equals(r.state)))main.postDelayed(refresh,950);
        boolean toWhale=BuildConfig.NOTES_EDITION||ReadingBridge.newTarget(this);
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
            top.addView(Palette.text(this,row.title(),17,Palette.TEXT,true),weight());
            JmSeries series=JmSeries.read(this,id);
            if(series!=null){
                var chapters=Palette.action(this,JmChapters.label(series,id),v->JmChapters.show(this,series,id,
                    selected->JmChapters.request(this,selected,()->startActivity(new Intent(this,JmReader.class).putExtra("id",selected)))));
                chapters.setContentDescription("章节目录");top.addView(chapters);
            }
            if(series==null||getResources().getConfiguration().screenWidthDp>=585)top.addView(Palette.text(this,new java.text.SimpleDateFormat("MM/dd  HH:mm",Locale.CHINA).format(new Date(row.created)),12,Palette.SOFT,false));
            card.addView(top);
            var actions=Ui.row(this);
            String detail;
            if(JmQueue.READY.equals(row.state)&&JmQueue.pdf(this,id).isFile()){
                detail=JmDownloads.state(this,id);if(detail.isEmpty())detail="可在伴读中阅读";
                actions.addView(Palette.action(this,"阅读",v->startActivity(new Intent(this,JmReader.class).putExtra("id",id))));
                actions.addView(Palette.action(this,toWhale?"导入大肥鱼笔记":"导入 Notein",v->note(id)));
                actions.addView(Palette.action(this,"保存到下载",v->export(id)));
            }else if(JmQueue.WAIT.equals(row.state)){
                detail=JmQueue.progress(row);if(detail.isEmpty())detail="等待下载";
                actions.addView(Palette.action(this,"取消",v->{JmQueue.cancel(this,row);JmJob.schedule(this);render();}));
            }else{
                detail=row.note.isEmpty()?"任务未完成":row.note;
                actions.addView(Palette.action(this,"重试",v->queue(id,false)));
            }
            card.addView(Palette.text(this,detail,14,Palette.SOFT,false));
            var scroller=new HorizontalScrollView(this);scroller.setHorizontalScrollBarEnabled(false);
            scroller.addView(actions);card.addView(scroller,-1,-2);
        }
        if(items.size()>shown)rows.addView(Palette.action(this,"更多下载",v->{shown+=16;render();}));
    }
    @Override protected void onResume(){
        super.onResume();if(rows==null)return;
        watching=true;summary();
        for(String key:List.of("jm_queue","jm_downloads_v1","destinations",JmSeries.PREF))
            getSharedPreferences(key,0).registerOnSharedPreferenceChangeListener(changed);
        JmJob.schedule(this);render();
    }
    @Override protected void onPause(){
        watching=false;
        for(String key:List.of("jm_queue","jm_downloads_v1","destinations",JmSeries.PREF))
            getSharedPreferences(key,0).unregisterOnSharedPreferenceChangeListener(changed);
        main.removeCallbacks(refresh);super.onPause();
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
}
