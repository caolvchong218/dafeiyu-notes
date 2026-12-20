package io.github.dafeiyu.noteask;

import android.content.Context;
import android.net.Uri;
import android.os.*;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.concurrent.*;

/** Runs only for a batch explicitly selected by the user. Persist rows before external opens. */
final class NoteinBatch {
    private static final ExecutorService queue=Executors.newSingleThreadExecutor(r->new Thread(r,"notein-explicit-batch"));
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static volatile Ticket active;
    static final class Ticket {
        final Uri expected;
        final CountDownLatch opened=new CountDownLatch(1);
        Ticket(Uri expected){this.expected=expected;}
        void accept(Uri uri){if(expected.equals(uri))opened.countDown();}
    }
    static void readByNotein(Uri uri){Ticket t=active;if(t!=null)t.accept(uri);}
    static void submit(Context source,ImportDraft draft){
        Context c=source.getApplicationContext();
        queue.execute(()->run(c,draft));
    }
    private static void message(Context c,String text){
        main.post(()->Toast.makeText(c,text,Toast.LENGTH_LONG).show());
    }
    private static boolean foreground(Context c){
        if(!c.getSystemService(PowerManager.class).isInteractive()||c.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked())return false;
        if(NoteinAccessService.noteinVisible())return true;
        if(!NoteinLink.permitted(c))return false;
        try {
            long time=System.currentTimeMillis();
            var events=c.getSystemService(android.app.usage.UsageStatsManager.class).queryEvents(time-180000,time+1);
            var event=new android.app.usage.UsageEvents.Event();String pkg="";
            if(events!=null)while(events.hasNextEvent()){
                events.getNextEvent(event);
                if(event.getEventType()==android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)pkg=event.getPackageName();
            }
            return NoteinLink.NOTEIN.equals(pkg);
        }catch(RuntimeException ignored){return false;}
    }
    private static void run(Context c,ImportDraft draft){
        int opened=0,failed=draft.errors.size(),skipped=draft.skipped;
        boolean launched=false;
        for(ImportDraft.Entry item:draft.items){
            if(launched&&!foreground(c)){
                message(c,"已暂停。剩余文件保存在「导入笔记」中，可点继续导入");return;
            }
            boolean started=false;
            try{
                if(!ManualInboxStore.claim(c,item.source,item.hash,item.repeat)){skipped++;continue;}
                Uri expected=FileProvider.getUriForFile(c,c.getPackageName()+".inbox",item.document);
                Ticket ticket=new Ticket(expected);active=ticket;
                InboxFiles.launch(c,item.document);started=launched=true;
                if(!ticket.opened.await(28,TimeUnit.SECONDS)){
                    ManualInboxStore.record(c,item.source,item.hash,"pending_check");
                    message(c,"未收到 Notein 的读取回执，已保留文件。可在「导入笔记」中重试");return;
                }
                ManualInboxStore.record(c,item.source,item.hash,"handed");opened++;
                if(opened+skipped<draft.items.size()+draft.skipped){
                    long extra=Math.min(20000,item.document.length()/2048);
                    Thread.sleep((item.document.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")?2200:5400)+extra);
                }
            }catch(Exception e){
                failed++;
                try{ManualInboxStore.record(c,item.source,item.hash,started?"pending_check":"failed");}catch(Exception ignored){}
                if(e instanceof InterruptedException){Thread.currentThread().interrupt();return;}
            }finally{active=null;}
        }
        if(failed!=0||skipped!=0||opened>1){
            String result="Notein 已读取 "+opened+" 份"+(skipped==0?"":" · 跳过重复 "+skipped+" 份")+(failed==0?"":" · "+failed+" 份未完成");
            if(!draft.errors.isEmpty())result+="\n"+draft.errors.get(0);
            message(c,result);
        }
    }
}
