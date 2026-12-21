package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A recent-book list, not a replica of the other app's chat database. */
final class LinkedBooks {
    private static final Uri SOURCE=Uri.parse("content://"+ReadingBridge.NOTES+".original");
    static final String SHOW_RECENT="showWhaleRecent";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    static final class Entry {
        final String name,folder;
        final int page;
        final boolean current;
        final PendingIntent resume;
        Entry(Bundle b,PendingIntent action){
            name=b.getString("name","");folder=b.getString("folder","");
            page=Math.max(1,b.getInt("page",1));current=b.getBoolean("active");resume=action;
        }
    }
    final List<Entry> rows=new ArrayList<>();
    interface Callback {void loaded(LinkedBooks books);}
    static boolean supported(){return !BuildConfig.PHONE_EDITION&&ProfileIntake.user()==0;}
    // The notebook provides its own shelf. Its paths never pass through the paired provider.
    interface Library {List<Paper> chatPapers();}
    static final class Paper {
        final String title,folder;
        final java.io.File file;
        Paper(String title,String folder,java.io.File file){this.title=title;this.folder=folder;this.file=file;}
        @Override public String toString(){return folder.isBlank()?title:title+"\n"+folder;}
        Uri uri(Context c){
            return androidx.core.content.FileProvider.getUriForFile(c,c.getPackageName()+".files",file,CurrentDocument.expectedName(title));
        }
    }
    static void papers(Context c,java.util.function.Consumer<List<Paper>> callback){
        var app=c.getApplicationContext();
        IO.execute(()->{
            List<Paper> list=new ArrayList<>();
            try{if(app instanceof Library source&&ProfileIntake.user()==0)list.addAll(source.chatPapers());}
            catch(RuntimeException ignored){MAIN.post(()->callback.accept(null));return;}
            MAIN.post(()->callback.accept(list));
        });
    }
    static void request(Context activity,Callback callback){
        if(!supported())return;
        var app=activity.getApplicationContext();
        IO.execute(()->{
            LinkedBooks data=new LinkedBooks();
            try{
                if(ReadingBridge.installed(app,ReadingBridge.NOTES)){
                    Bundle b=app.getContentResolver().call(SOURCE,"recent_reading",null,null);
                    if(b!=null){
                        var rows=b.<Bundle>getParcelableArrayList("items");
                        if(rows!=null)for(var item:rows){
                            if(item==null||data.rows.size()>=24)break;
                            PendingIntent action=item.getParcelable("resume");
                            if(action!=null&&ReadingBridge.NOTES.equals(action.getCreatorPackage())&&!item.getString("name","").isBlank())
                                data.rows.add(new Entry(item,action));
                        }
                    }
                }
            }catch(RuntimeException ignored){}
            MAIN.post(()->callback.loaded(data));
        });
    }
    static boolean showRecent(Context c){
        var prefs=new Config(c).p;
        return prefs.getBoolean(SHOW_RECENT,prefs.getBoolean("followWhaleConversations",true));
    }
    boolean open(Activity a,Entry row){
        if(a.isFinishing()||a.isDestroyed()||!rows.contains(row))return false;
        try{
            a.startIntentSender(row.resume.getIntentSender(),null,0,0,0);
            return true;
        }catch(Exception ignored){return false;}
    }
}
