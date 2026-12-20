package io.github.dafeiyu.noteask;

import android.content.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;
import com.google.android.material.switchmaterial.SwitchMaterial;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Virtualized chapter directory. A row without a task never creates network traffic. */
final class JmChapters extends BaseAdapter {
    private final AppCompatActivity host;
    private final JmSeries series;
    private final String current;
    private final ArrayList<Integer> matches=new ArrayList<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable tick=this::refresh;
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->new Thread(r,"chapter-queue"));
    private ListView list;
    private AlertDialog dialog;
    private boolean updating;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(prefs,key)->{
        if(!updating)return;
        main.removeCallbacks(tick);main.postDelayed(tick,80);
    };
    private JmChapters(AppCompatActivity host,JmSeries series,String current){
        this.host=host;this.series=series;this.current=current;
    }
    static String label(JmSeries series,String id){
        return "章节 "+(series.index(id)+1)+"/"+series.ids.size();
    }
    static void show(AppCompatActivity host,JmSeries series,String current,Consumer<String> select){
        if(series==null||host.isFinishing()||host.isDestroyed())return;
        new JmChapters(host,series,current).show(select);
    }
    private int d(int n){return Ui.dp(host,n);}
    private void show(Consumer<String> select){
        var body=Ui.column(host);body.setPadding(d(18),d(15),d(18),d(12));
        var top=Ui.row(host);body.addView(top);
        top.addView(Palette.text(host,"章节  ·  "+series.ids.size(),18,Palette.TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
        top.addView(Palette.icon(host,"close","关闭目录",Palette.SOFT,v->dialog.dismiss()),d(42),d(42));
        EditText filter=Palette.input(host,"章序或 JM 编号",1);
        filter.setSingleLine();filter.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        filter.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        body.addView(filter,-1,d(46));Ui.gap(body,8);
        list=new ListView(host);list.setDividerHeight(0);list.setAdapter(this);
        list.setOnItemClickListener((parent,v,n,item)->{
            String selected=id(n);dialog.dismiss();select.accept(selected);
        });
        int height=host.getResources().getDisplayMetrics().heightPixels;
        body.addView(list,new LinearLayout.LayoutParams(-1,Math.min(d(440),Math.min(series.ids.size()*d(58),Math.max(d(110),height-d(315)))),1));
        var foot=Ui.row(host);body.addView(foot);
        var auto=new SwitchMaterial(host);auto.setText("打开时预取下一章");auto.setTextSize(14);
        auto.setTextColor(FishTheme.ink(host));auto.setMinHeight(d(46));auto.setChecked(JmSeries.auto(host));foot.addView(auto,new LinearLayout.LayoutParams(0,-2,1));
        auto.setOnCheckedChangeListener((button,on)->{
            JmSeries.prefs(host).edit().putBoolean("preload",on).apply();
            if(host instanceof JmReader r)r.preloadChanged();
        });
        foot.addView(Palette.action(host,"下载设置",view->JmChapterSettings.show(host,()->{
            auto.setChecked(JmSeries.auto(host));
        })));
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int c,int a){}
            public void onTextChanged(CharSequence t,int s,int b,int c){filter(t.toString());}
            public void afterTextChanged(Editable e){}
        });
        dialog=new AlertDialog.Builder(host).setView(body).create();
        var queue=host.getSharedPreferences("jm_queue",0);
        dialog.setOnDismissListener(x->{
            updating=false;main.removeCallbacks(tick);queue.unregisterOnSharedPreferenceChangeListener(changed);
        });
        dialog.show();
        if(dialog.getWindow()!=null){
            var w=dialog.getWindow();
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setLayout(Math.min(d(456),host.getResources().getDisplayMetrics().widthPixels-d(26)),ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        filter("");updating=true;queue.registerOnSharedPreferenceChangeListener(changed);
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView view,int state){}
            public void onScroll(AbsListView view,int first,int count,int total){
                if(updating&&count>0){main.removeCallbacks(tick);main.postDelayed(tick,220);}
            }
        });
        list.post(tick);
    }
    private void filter(String s){
        String needle=s.trim().replaceFirst("(?i)^JM\\s*","");
        matches.clear();
        for(int i=0;i<series.ids.size();i++)
            if(needle.isEmpty()||Integer.toString(i+1).equals(needle)||series.ids.get(i).contains(needle))matches.add(i);
        notifyDataSetChanged();
        list.setSelection(needle.isEmpty()?Math.max(0,series.index(current)-2):0);
    }
    private void refresh(){
        main.removeCallbacks(tick);
        if(!updating||host.isFinishing()||host.isDestroyed()||!dialog.isShowing())return;
        boolean pending=false;
        if(host.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
            for(int i=0;i<list.getChildCount();i++){
                int index=i+list.getFirstVisiblePosition();
                if(index>=0&&index<getCount())pending|=paint((LinearLayout)list.getChildAt(i),index);
            }
        if(pending)main.postDelayed(tick,900);
    }
    private String id(int n){return series.ids.get(matches.get(n));}
    @Override public int getCount(){return matches.size();}
    @Override public Object getItem(int n){return id(n);}
    @Override public long getItemId(int n){return matches.get(n);}
    @Override public View getView(int n,View convert,ViewGroup parent){
        LinearLayout row;
        if(convert instanceof LinearLayout reused)row=reused;
        else{
            row=Ui.row(host);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(d(58));row.setPadding(d(11),d(5),d(11),d(5));
            var heading=Ui.column(host);row.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            heading.addView(Palette.text(host,"",15,Palette.TEXT,true));heading.addView(Palette.text(host,"",12,Palette.SOFT,false));
            row.addView(Palette.text(host,"",13,Palette.BLUE,false));
        }
        paint(row,n);return row;
    }
    private boolean paint(LinearLayout row,int n){
        String id=id(n);var head=(LinearLayout)row.getChildAt(0);
        TextView title=(TextView)head.getChildAt(0),code=(TextView)head.getChildAt(1),status=(TextView)row.getChildAt(1);
        boolean currentId=id.equals(current),done=JmSeries.ready(host,id);
        if(!id.equals(row.getTag())){
            row.setTag(id);
            title.setText("第 "+(matches.get(n)+1)+" 章");code.setText("JM"+id);
            row.setBackground(currentId?Ui.bg(FishTheme.pale(host),13,host):null);
        }
        boolean pending=false;
        String label=done?(currentId&&host instanceof JmReader?"正在阅读":"已下载"):"点击下载";
        if(!done){
            var task=JmQueue.local(host,id);
            if(task!=null){
                if(JmQueue.WAIT.equals(task.state)){
                    pending=true;String progress=JmQueue.progress(task);label=progress.isEmpty()?"排队中":progress;
                }else if(JmQueue.FAIL.equals(task.state))label="重试";
            }
        }
        int color=done&&!currentId?FishTheme.muted(host):FishTheme.blue(host);
        if(status.getCurrentTextColor()!=color)status.setTextColor(color);
        if(!label.contentEquals(status.getText()))status.setText(label);
        return pending;
    }
    static void enqueue(Context c,String id,Consumer<String> callback){
        var app=c.getApplicationContext();
        IO.execute(()->{
            String message=JmQueue.add(app,id,false,true);
            new Handler(Looper.getMainLooper()).post(()->callback.accept(message));
        });
    }
    static void preload(Context context,String id){
        if(id.isEmpty())return;
        Context app=context.getApplicationContext();IO.execute(()->JmSeries.offer(app,id));
    }
    static void request(AppCompatActivity host,String id,Runnable ready){
        if(host.isFinishing()||host.isDestroyed())return;
        if(JmSeries.ready(host,id)){ready.run();return;}
        if(JmSeries.read(host,id)==null){Toast.makeText(host,"请刷新章节目录",Toast.LENGTH_SHORT).show();return;}
        var context=host.getApplicationContext();
        var h=new Handler(Looper.getMainLooper());
        var box=new AlertDialog.Builder(host).setTitle("JM"+id).setMessage("正在准备这一章…")
            .setNegativeButton("后台下载",null).setPositiveButton("重试",null).create();
        box.setOnDismissListener(d->h.removeCallbacksAndMessages(null));box.show();
        var retry=box.getButton(AlertDialog.BUTTON_POSITIVE);
        var background=box.getButton(AlertDialog.BUTTON_NEGATIVE);
        class Wait implements Runnable {
            String reason="";
            void begin(){
                retry.setVisibility(View.GONE);background.setText("后台下载");box.setMessage("正在准备这一章…");
                IO.execute(()->{
                    String message=JmQueue.chapter(context,id,false);
                    h.post(()->{reason=message;run();});
                });
            }
            @Override public void run(){
                h.removeCallbacks(this);
                if(!box.isShowing()||host.isFinishing()||host.isDestroyed())return;
                if(!host.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)){h.postDelayed(this,700);return;}
                if(JmSeries.ready(context,id)){box.dismiss();ready.run();return;}
                var row=JmQueue.local(context,id);
                if(row!=null&&JmQueue.WAIT.equals(row.state)){
                    String info=JmQueue.progress(row);box.setMessage(info.isEmpty()?"正在排队…":info);
                    h.postDelayed(this,550);return;
                }
                box.setMessage(row!=null&&!row.note.isBlank()?row.note:reason);
                background.setText("关闭");retry.setVisibility(View.VISIBLE);
            }
        }
        var waiter=new Wait();retry.setOnClickListener(v->waiter.begin());waiter.begin();
    }
}
