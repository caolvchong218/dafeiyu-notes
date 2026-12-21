package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.core.content.FileProvider;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional notes-only integration. The companion and phone have no local library. */
final class JmFiling {
    static final String PREF="jm_filing_v1";
    interface Library { boolean fileDownload(String id); }
    private static final java.util.concurrent.ExecutorService recovery=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean scanning=new AtomicBoolean();

    static boolean eligible(JmQueue.Row row){
        return !row.remote&&!row.sample()&&JmQueue.READY.equals(row.state);
    }
    static boolean enabled(Context c){
        if(c.getApplicationContext() instanceof Library)return true;
        if(!ReadingBridge.newTarget(c))return false;
        try{return c.getPackageManager().getPackageInfo(ReadingBridge.NOTES,0).getLongVersionCode()>=7;}
        catch(Exception unavailable){return false;}
    }
    private static boolean send(Context app,String id){
        Uri file=FileProvider.getUriForFile(app,ReadingBridge.COMPANION+".inbox",JmQueue.pdf(app,id));
        int mode=Intent.FLAG_GRANT_READ_URI_PERMISSION;
        app.grantUriPermission(ReadingBridge.NOTES,file,mode);
        try{
            Uri address=Uri.parse("content://"+ReadingBridge.NOTES+".original");
            Bundle result=app.getContentResolver().call(address,"file_jm",id,null);
            return result!=null&&result.getBoolean("ok",false);
        }finally{app.revokeUriPermission(ReadingBridge.NOTES,file,mode);}
    }
    static boolean filed(Context c,JmQueue.Row row){
        return row.token.equals(c.getSharedPreferences(PREF,0).getString(row.id,""));
    }
    static boolean failed(Context c,JmQueue.Row row){
        return ("retry."+row.token).equals(c.getSharedPreferences(PREF,0).getString(row.id,""));
    }
    // Invoked on a worker, never while holding a queue or library lock.
    static synchronized boolean file(Context c,JmQueue.Row row){
        Context app=c.getApplicationContext();
        if(!eligible(row)||!enabled(app))return false;
        if(filed(app,row))return true;
        var current=JmQueue.local(app,row.id);
        if(current==null||!current.token.equals(row.token)||!eligible(current)||!JmSeries.ready(app,row.id))return false;
        boolean ok;
        try{ok=app instanceof Library library?library.fileDownload(row.id):send(app,row.id);}
        catch(RuntimeException unavailable){ok=false;}
        app.getSharedPreferences(PREF,0).edit().putString(row.id,ok?row.token:"retry."+row.token).apply();
        return ok;
    }
    static void recover(Context c){
        Context app=c.getApplicationContext();
        if(!enabled(app)||!scanning.compareAndSet(false,true))return;
        recovery.execute(()->{
            try{
                for(var row:JmHistory.rows(app)){
                    if(eligible(row)&&!filed(app,row)&&!failed(app,row))file(app,row);
                }
            }finally{scanning.set(false);}
        });
    }
    private JmFiling(){}
}
