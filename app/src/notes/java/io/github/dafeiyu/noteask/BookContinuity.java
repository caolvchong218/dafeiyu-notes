package io.github.dafeiyu.noteask;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONArray;

/** Shared by the reader and its signed front-end. The conversation itself stays here. */
final class BookContinuity {
    static final String TALK="io.github.dafeiyu.whalenotes.CONTINUE_READING";
    static final String STORE="recent_reading";
    static final int LIMIT=24;
    private BookContinuity(){}
    static synchronized void touch(Context c,Book b){
        if(b==null||b.trashed())return;
        var pref=c.getSharedPreferences(STORE,0);
        var ids=ids(c);
        ids.remove(b.id);ids.add(0,b.id);
        while(ids.size()>LIMIT)ids.remove(ids.size()-1);
        // A handoff must not announce itself as a new reading event. The next
        // genuine visit to a page will create a fresh event, even for the same book.
        long stamp=(c instanceof DeskActivity d&&d.conversationOnly)?0:
                Math.max(pref.getLong("time",0)+1,System.currentTimeMillis());
        if(stamp>0)b.set("opened",stamp);
        pref.edit().putString("id",b.id).putLong("time",stamp).putString("ids",new JSONArray(ids).toString()).apply();
    }
    static ArrayList<String> ids(Context c){
        var all=new LinkedHashSet<String>();
        try{
            JSONArray a=new JSONArray(c.getSharedPreferences(STORE,0).getString("ids","[]"));
            for(int i=0;i<a.length()&&all.size()<LIMIT;i++)if(Book.validId(a.optString(i)))all.add(a.optString(i));
        }catch(Exception ignored){}
        return new ArrayList<>(all);
    }
    static List<Book> recent(Context c){
        List<Book> books=new ArrayList<>();
        for(String id:ids(c))try{Book b=Book.open(c,id);if(!b.trashed())books.add(b);}catch(Exception ignored){}
        return books;
    }
    // Return only recently read titles and a fixed IntentSender for each one. No file paths,
    // message payloads or arbitrary activity parameters cross the application boundary.
    static synchronized Bundle describe(Context c){
        var pref=c.getSharedPreferences(STORE,0);
        var items=new ArrayList<Bundle>();
        var result=new Bundle();
        String active=pref.getString("id","");
        for(Book b:recent(c)){
            Bundle row=new Bundle();row.putString("id",b.id);row.putString("name",b.title());
            String path=b.data.optString("folder","");
            row.putString("folder",path);row.putInt("page",1+Math.max(0,b.data.optInt("current",0)));
            row.putBoolean("active",active.equals(b.id));
            Intent target=new Intent(c,DeskActivity.class).setAction(TALK)
                    .setData(android.net.Uri.parse("whale-reading://book/"+b.id))
                    .putExtra("id",b.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            row.putParcelable("resume",PendingIntent.getActivity(c,0,target,
                    PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            items.add(row);
        }
        result.putLong("time",pref.getLong("time",0));
        result.putParcelableArrayList("items",items);
        return result;
    }
}
