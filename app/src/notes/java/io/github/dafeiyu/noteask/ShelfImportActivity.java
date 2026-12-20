package io.github.dafeiyu.noteask;

import android.app.Application;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.*;
import java.util.*;

/** A share is an explicit one-shot job. Holds URI grants until the last byte has been saved. */
public final class ShelfImportActivity extends WhaleUi {
    private Job job;
    private boolean resumed,launched;
    private LinearLayout main;
    private TextView stage,title;
    private ProgressBar bar;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);job=new ViewModelProvider(this).get(Job.class);
        main=pad(col(),28,30);main.setBackgroundColor(white);main.setGravity(Gravity.CENTER);
        title=heading("导入笔记");main.addView(title);gap(main,18);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);main.addView(bar,dp(256),dp(9));gap(main,12);
        stage=sub("");main.addView(stage);setContentView(scroll(main));
        if(!job.started){
            try{
                var uris=IntakeFormats.uris(getIntent());
                if(uris.isEmpty())throw new java.io.IOException("没有收到文件");
                boolean self=getPackageName().equals(getCallingPackage());
                boolean local=self||getIntent().getBooleanExtra("library",false);
                String path=local?getIntent().getStringExtra("folder"):"";
                if(ProfileIntake.user()!=0){
                    if(!ReadingBridge.installed(this,ReadingBridge.COMPANION))throw new java.io.IOException("请在当前空间安装大肥鱼伴读");
                    startActivity(ReadingBridge.toNotes(uris,"*/*").setClassName(ReadingBridge.COMPANION,ReadingBridge.COMPANION+".FileInboxActivity"));
                    finish();return;
                }
                if(!local&&!getIntent().getBooleanExtra("routed",false)){
                    var choice=ReadingBridge.request(this,"destination",null);
                    if(choice!=null&&!choice.getBoolean(ReadingBridge.TARGET,true)){
                        startActivity(ReadingBridge.toNotes(uris,"*/*").setClassName(ReadingBridge.COMPANION,ReadingBridge.COMPANION+".FileInboxActivity"));finish();return;
                    }
                }
                job.begin(uris,path);
            }catch(Exception e){job.started=true;job.done=true;job.errors.add(Shelf.error(e));}
        }
        job.changes.observe(this,x->render());
    }
    @Override protected void onResume(){super.onResume();resumed=true;render();}
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override public void onBackPressed(){if(job==null||job.done)super.onBackPressed();else job.stop=true;}
    private void render(){
        if(job==null||isFinishing()||launched||!resumed)return;
        title.setText(job.total>1?"导入笔记   "+job.current+" / "+job.total:"导入笔记");
        stage.setText(job.status);bar.setIndeterminate(job.total<=1);bar.setProgress(job.current*100/Math.max(1,job.total));
        if(!job.done)return;
        if(job.errors.isEmpty()&&!job.stop){
            launched=true;
            if(job.last!=null&&job.total==1){
                if(job.duplicate>0)info("已打开资料库中的同一份文档");
                open(job.last);
            }else{info(job.summary());library();}
            return;
        }
        main.removeAllViews();main.addView(heading(job.stop?"已停止导入":job.summary()));gap(main,14);
        for(String s:job.errors){main.addView(label(s));gap(main,10);}
        if(!job.retry.isEmpty()){main.addView(button("重试失败项",true,()->{
            List<Uri> again=new ArrayList<>(job.retry);job.retry.clear();job.errors.clear();
            main.removeAllViews();main.addView(title);main.addView(bar,dp(256),dp(12));main.addView(stage);job.begin(again,job.path);
        }));gap(main,10);}
        if(job.last!=null){main.addView(button("打开最近导入",false,()->open(job.last)));gap(main,9);}
        main.addView(button("返回资料库",false,this::library));
    }
    private void library(){startActivity(new Intent(this,LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();}
    private void open(Book book){
        // An incoming URI is a one-shot task. Reuse the reader, never the VIEW
        // task for the first URI (which may since have switched to another book).
        startActivity(DeskActivity.read(this,book.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
    public static final class Job extends AndroidViewModel {
        final MutableLiveData<Integer> changes=new MutableLiveData<>(0);
        final List<Uri> retry=new ArrayList<>();final List<String> errors=new ArrayList<>();
        volatile boolean started,done,stop;
        volatile int current,total,duplicate,success;
        volatile String status="",path="";volatile Book last;
        public Job(Application app){super(app);}
        void update(String msg){status=msg;changes.postValue(current);}
        String summary(){return "导入 "+success+" 份"+(duplicate>0?"  ·  跳过重复 "+duplicate+" 份":"")+(errors.isEmpty()?"":"  ·  失败 "+errors.size()+" 份");}
        void begin(List<Uri> uris,String requested){
            started=true;done=false;stop=false;current=duplicate=success=0;total=uris.size();last=null;
            Shelf.IO.execute(()->{
                Context c=getApplication();path=requested!=null&&Shelf.folders(c).contains(requested)?requested:"";
                for(Uri uri:uris){
                    if(stop)break;
                    try{String name=Shelf.description(uri,c);update(name);
                        Shelf.Result item=Shelf.receive(c,uri,path,this::update);
                        if(item.duplicate)duplicate++;else success++;last=item.book;
                        if((ReadingBridge.COMPANION+".inbox").equals(uri.getAuthority()))ReadingBridge.request(c,"received",item.book.hash());
                    }catch(Exception e){retry.add(uri);errors.add(Shelf.description(uri,c)+" · "+Shelf.error(e));}
                    catch(OutOfMemoryError|LinkageError e){retry.add(uri);errors.add("文件无法在此设备上排版，请转为 PDF");}
                    current++;update("");
                }done=true;update(summary());
            });
        }
    }
}
