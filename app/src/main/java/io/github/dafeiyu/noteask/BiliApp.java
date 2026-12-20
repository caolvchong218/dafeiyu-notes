package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** A visible, user-initiated lookup in the installed app. Wait on a worker, never poll the screen at idle. */
final class BiliApp {
    private static final ArrayDeque<BiliApp> waiting=new ArrayDeque<>();
    private static Context application;
    private static final Handler UI=new Handler(Looper.getMainLooper());
    static void init(Context c){application=c.getApplicationContext();}
    static boolean enabled(Context c){return c.getSharedPreferences("jm_intake",0).getBoolean("biliApp",true);}
    static void enable(Context c,boolean wanted){
        JmInbox.prefs(c).edit().putBoolean("biliApp",wanted).apply();
        if(!wanted){cancelAll();NoteinAccessService.resourceReady();}
    }
    static boolean installed(Context c){
        return new Intent(Intent.ACTION_VIEW,Uri.parse("bilibili://search?keyword=test"))
            .setPackage("tv.danmaku.bili").resolveActivity(c.getPackageManager())!=null;
    }
    final String query,binding;
    final int page;
    final boolean exact,manual;
    final WeakReference<JmLookupActivity> screen;
    private final CompletableFuture<BiliSearch.Page> done=new CompletableFuture<>();
    private BiliApp(String query,int page,boolean exact,JmLookupActivity screen){
        this.query=query;this.page=page;this.exact=exact;this.screen=new WeakReference<>(screen);
        manual=screen!=null;binding=manual?"":JmDelivery.binding(application);
    }
    boolean live(){
        return !done.isDone()&&enabled(application)&&(manual?screen.get()!=null:
                !binding.isEmpty()&&binding.equals(JmDelivery.binding(application)));
    }
    static BiliSearch.Page search(String q,int page)throws IOException{return run(q,page,false,null);}
    static BiliSearch.Page card(String q,int page)throws IOException{return run(q,page,true,null);}
    static BiliSearch.Page manual(String q,int page,JmLookupActivity screen)throws IOException{
        if(screen==null)throw new InterruptedIOException();
        return run(q,page,false,screen);
    }
    private static BiliSearch.Page run(String q,int page,boolean exact,JmLookupActivity screen)throws IOException{
        Context app=application;
        if(app==null||!enabled(app)||!installed(app)||!NoteinAccessService.connected()
                ||!android.provider.Settings.canDrawOverlays(app))return BiliSearch.search(q,page);
        BiliSearch.url(q,page); // enforce the same input bounds as the public search endpoint
        if(Looper.myLooper()==Looper.getMainLooper()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        BiliApp job=new BiliApp(q,page,exact,screen);
        synchronized(waiting){
            if(!job.live()||waiting.size()>=3)throw new IOException("请稍后再试");
            waiting.addLast(job);
        }
        UI.post(()->{
            if(job.manual){
                JmLookupActivity view=job.screen.get();
                if(view==null||!job.live()||!view.startBiliLookup())job.fail("已取消搜索");
            }else JmAnswers.report(app,"B 站搜索已排队，等待解锁并回到桌面");
            NoteinAccessService.resourcesChanged();
        });
        try{
            return job.done.get(5,TimeUnit.MINUTES);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();throw new InterruptedIOException("已取消搜索");
        }catch(java.util.concurrent.ExecutionException e){
            if(e.getCause() instanceof IOException failure)throw failure;
            throw new IOException("B 站搜索未完成");
        }catch(java.util.concurrent.TimeoutException e){
            throw new IOException("B 站搜索等待超时");
        }finally{
            if(!job.done.isDone())job.fail("已取消搜索");
            synchronized(waiting){waiting.remove(job);}
            NoteinAccessService.resourceReady();
        }
    }
    static BiliApp peek(){
        synchronized(waiting){waiting.removeIf(j->!j.live());return waiting.peekFirst();}
    }
    static void cancelAll(){
        synchronized(waiting){for(BiliApp x:waiting)x.fail("搜索已停止");waiting.clear();}
    }
    void complete(BiliSearch.Page page){done.complete(new BiliSearch.Page(page.hits,page.more,true));}
    void fail(String why){done.completeExceptionally(new IOException(why));}
    void restore(){
        JmLookupActivity v=screen.get();
        if(manual&&v!=null&&!v.isFinishing()&&!v.isDestroyed()){
            try{v.startActivity(new Intent(v,JmLookupActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));}
            catch(RuntimeException ignored){}
        }
    }
}
