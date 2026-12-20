package io.github.dafeiyu.noteask;

import android.app.PendingIntent;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.TextView;
import java.util.concurrent.*;

/** A chapter that was explicitly imported into notes keeps its directory in the original download app. */
final class DeskChapters {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->new Thread(r,"chapter-handoff"));
    private final DeskActivity ui;
    private final PaperViewport view;
    private final String id;
    private TextView chip;
    private PendingIntent open;
    private int current,size;
    private boolean local,offered,early;
    static DeskChapters attach(DeskActivity ui,PaperViewport v){
        String number=v.doc.book.data.optString("jmId","");
        if(number.isEmpty())number=JmIdentity.number(v.doc.book.data.optString("filename",""));
        if(number.isEmpty()||!JmQueue.valid(number)||JmInbox.SAMPLE.equals(number)||ui.conversationOnly)return null;
        return new DeskChapters(ui,v,number);
    }
    private DeskChapters(DeskActivity ui,PaperViewport view,String id){
        this.ui=ui;this.view=view;this.id=id;
        if(ui.sw()>=570){
            chip=ui.pad(ui.text("章节",13,ui.blue,true),10,5);
            chip.setBackground(ui.bg(ui.pale,12));chip.setGravity(Gravity.CENTER);chip.setContentDescription("章节目录");
            chip.setVisibility(View.GONE);ui.top.addView(chip,-2,ui.dp(34));ui.tap(chip,this::open);
        }
        Context app=ui.getApplicationContext();
        IO.execute(()->{
            JmSeries dir=JmSeries.ready(app,id)?JmSeries.read(app,id):null;
            Bundle b=dir==null?ReadingBridge.request(app,"chapter_directory",id):null;
            ui.main.post(()->{
                if(!valid())return;
                if(dir!=null){local=true;current=dir.index(id)+1;size=dir.ids.size();}
                else if(b!=null){
                    early=b.getBoolean("onOpen",false);current=b.getInt("current");size=b.getInt("size");open=b.getParcelable("open");
                    if(open==null||!ReadingBridge.COMPANION.equals(open.getCreatorPackage()))return;
                }
                if(!available())return;
                if(chip!=null){chip.setText(label());chip.setVisibility(View.VISIBLE);}
                page();
            });
        });
    }
    private boolean valid(){
        return ui.chapters==this&&ui.active==view&&!view.closed&&!ui.isFinishing()&&!ui.isDestroyed();
    }
    boolean available(){return valid()&&size>1&&current>0&&current<=size&&(local||open!=null&&ReadingBridge.COMPANION.equals(open.getCreatorPackage()));}
    String label(){return "章节 "+current+"/"+size;}
    void open(){
        if(!available())return;
        if(local)ui.startActivity(new Intent(ui,JmReader.class).putExtra("id",id).putExtra("chapters",true));
        else try{ui.startIntentSender(open.getIntentSender(),null,0,0,0);}
        catch(IntentSender.SendIntentException e){ui.info("请重新打开本章的下载记录");}
    }
    void page(){
        if(offered||!available()||current>=size||!view.initialized||!ui.hasWindowFocus()||
                view.size()==0)return;
        offered=true;Context app=ui.getApplicationContext();
        IO.execute(()->{
            if(local){JmSeries dir=JmSeries.read(app,id);if(dir!=null)JmSeries.offer(app,dir.adjacent(id,1));}
            else ReadingBridge.request(app,early?"chapter_open":"chapter_half",id);
        });
    }
}
