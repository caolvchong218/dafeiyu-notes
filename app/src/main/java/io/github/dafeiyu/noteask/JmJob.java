package io.github.dafeiyu.noteask;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.concurrent.*;

public final class JmJob extends JobService {
    private static final int ONLINE=80901, LOCAL=80902;
    private static final String CHANNEL="local_resources";
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HashMap<Integer,Future<?>> active=new HashMap<>();
    private static final java.util.Set<Integer> running=new java.util.HashSet<>();

    static synchronized void schedule(Context c){
        if(BuildConfig.PHONE_EDITION)return;
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        for(int id:new int[]{LOCAL,ONLINE}){
            if(running.contains(id))continue;
            try {
                if(JmQueue.first(c,id==LOCAL)==null){
                    if(scheduler.getPendingJob(id)!=null)scheduler.cancel(id);
                    continue;
                }
                if(scheduler.getPendingJob(id)!=null)continue;
                JobInfo.Builder plan=new JobInfo.Builder(id,new ComponentName(c,JmJob.class))
                        .setPersisted(!BuildConfig.NOTES_EDITION).setRequiredNetworkType(id==LOCAL?JobInfo.NETWORK_TYPE_NONE:JobInfo.NETWORK_TYPE_ANY)
                        .setMinimumLatency(0);
                if(scheduler.schedule(plan.build())==JobScheduler.RESULT_SUCCESS)continue;
            }catch(RuntimeException ignored){}
            for(JmQueue.Row r:JmQueue.rows(c))if(r.sample()==(id==LOCAL))
                JmQueue.fail(c,r,"系统未能安排后台任务，请重试");
        }
    }
    @Override public boolean onStartJob(JobParameters params){
        int id=params.getJobId();
        if(id!=ONLINE&&id!=LOCAL)return false;
        synchronized(JmJob.class){running.add(id);}
        active.put(id,WORK.submit(()->{
            try{
                while(!Thread.currentThread().isInterrupted()){
                    JmQueue.Row row=JmQueue.first(this,id==LOCAL);
                    if(row==null)break;
                    process(row);
                    if(row.remote&&!JmInbox.enabled(this))JmQueue.cancel(this,row);
                }
            }finally{
                main.post(()->{
                    if(starts.get(id)!=params)return;
                    active.remove(id);starts.remove(id);
                    synchronized(JmJob.class){running.remove(id);}
                    jobFinished(params,false);
                    schedule(this);
                });
            }
        }));
        starts.put(id,params);
        return true;
    }
    private final HashMap<Integer,JobParameters> starts=new HashMap<>();
    @Override public boolean onStopJob(JobParameters params){
        int id=params.getJobId();
        Future<?> task=active.remove(id);
        starts.remove(id);
        synchronized(JmJob.class){running.remove(id);}
        if(task!=null)task.cancel(true);
        return JmQueue.first(this,id==LOCAL)!=null;
    }
    private void process(JmQueue.Row row){
        File work=new File(getCacheDir(),"resource-job-"+row.token);
        try{
            JmQueue.update(this,row,"准备中",0,0);
            File pdf=JmQueue.pdf(this,row.id);
            File folder=pdf.getParentFile();
            if(folder==null||(!folder.isDirectory()&&!folder.mkdirs()))throw new IOException("无法创建本地书架");
            if(!work.isDirectory()&&!work.mkdir())throw new IOException("无法创建临时目录");
            File[] interrupted=work.listFiles();
            if(interrupted!=null)for(File f:interrupted)if(f.isFile()&&f.getName().matches("page-[0-9]{4}\\.jpg"))f.delete();
            File part=new File(work,"document.part");
            if(!pdf.isFile()){
                JmQueue.update(this,row,row.sample()?"生成样张":"正在查询作品",0,0);
                List<File> pages=row.sample()?sample(work):
                        JmSource.download(row.id,work,(done,total)->JmQueue.update(this,row,"下载中",done,total),
                            row.remote?null:series->series.store(this),
                            meta->JmDetails.save(this,meta.id,meta.title,meta.pages));
                JmPdf.write(pages,part,(done,total)->JmQueue.update(this,row,"合成 PDF",done,total));
                try(ParcelFileDescriptor p=ParcelFileDescriptor.open(part,ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer reader=new PdfRenderer(p)){
                    if(reader.getPageCount()!=pages.size())throw new IOException("PDF 页数核对失败");
                    if(!row.sample())JmDetails.local(this,row.id,reader.getPageCount());
                }
            }
            JmQueue.publish(this,row,part);
            if(row.remote)NoteinAccessService.resourceReady();
            if(!row.remote&&!row.sample()){
                JmSeries series=JmSeries.read(this,row.id);
                if(series!=null)series.queueInitial(this,row.id,row.origin);
            }
            boolean saved=row.remote||JmDownloads.publish(this,row.id);
            if(!row.remote&&!row.sample()){
                var ready=JmQueue.local(this,row.id);
                if(ready!=null&&ready.token.equals(row.token))JmFiling.file(this,ready);
            }
            if(row.origin!=JmSeries.AUTO)notifyResult(saved);
        }catch(Exception | OutOfMemoryError e){
            if(!Thread.currentThread().isInterrupted()){
                String reason="处理失败，请检查网络或存储空间后重试";
                if(e instanceof java.net.UnknownHostException)reason="无法连接站点，请检查平板网络";
                else if(e instanceof java.net.SocketTimeoutException)reason="连接超时，请稍后重试";
                else if(e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches("[\\p{IsHan}a-zA-Z0-9 ，。、（）/：·]{1,96}")&&
                        e.getMessage().matches(".*[\\p{IsHan}].*"))reason=e.getMessage();
                else if(e instanceof OutOfMemoryError)reason="图像超出可用内存";
                if(JmQueue.fail(this,row,reason)&&row.origin!=JmSeries.AUTO)notifyResult(false);
            }
        }finally{
            JmQueue.idle(row);
            // Only disposable intermediate pages produced inside this request's private cache.
            File[] temp=work.listFiles();
            if(temp!=null)for(File file:temp)if(file.isFile())file.delete();
            work.delete();
        }
    }
    private void notifyResult(boolean success){
        try{
            NotificationManager manager=getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"资源中心",NotificationManager.IMPORTANCE_LOW));
            PendingIntent open=PendingIntent.getActivity(this,ONLINE,new Intent(this,JmActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notice=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_noteask)
                .setVisibility(Notification.VISIBILITY_SECRET).setContentTitle("大肥鱼伴读 · 本地下载")
                .setContentText(success?"PDF 已保存到「"+JmDownloads.DISPLAY+"」":"有任务未完成，点此查看原因")
                .setContentIntent(open).setAutoCancel(true).build();
            if(manager.areNotificationsEnabled())manager.notify(ONLINE,notice);
        }catch(RuntimeException ignored){/* An unavailable notification does not invalidate the PDF. */}
    }
    private static List<File> sample(File work)throws IOException{
        List<File> pages=new ArrayList<>();
        for(int i=1;i<=3;i++){
            File page=new File(work,"page"+i+(i==2?".png":".jpg"));
            Bitmap b=Bitmap.createBitmap(920,1280,Bitmap.Config.ARGB_8888);
            try(FileOutputStream out=new FileOutputStream(page)){
                Canvas canvas=new Canvas(b);canvas.drawColor(0xfff5f7ff);
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(0xff4d6bfe);p.setTextSize(38);canvas.drawText("大肥鱼伴读    /    本地自检",80,120,p);
                p.setTextSize(170);canvas.drawText("0"+i,80,480,p);
                p.setColor(0xff252b3a);p.setTextSize(68);
                canvas.drawText(new String[]{"","生成测试图片","合成三页 PDF","打开本地阅读"}[i],80,615,p);
                p.setTextSize(32);canvas.drawText("这份文档在平板上生成，没有访问外部站点。",80,710,p);
                p.setColor(0xff4d6bfe);canvas.drawRect(80,1160,80+250*i,1170,p);
                if(!b.compress(i==2?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,95,out))throw new IOException("样张生成失败");
            }finally{b.recycle();}
            pages.add(page);
        }
        return pages;
    }
}
