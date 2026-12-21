package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.util.ArrayList;

/** Album totals and the number of pages in a particular local PDF are independent. */
final class JmDetails {
    static final String PREF="jm_details_v1";
    final String title;
    final int pages,local;
    JmDetails(String title,int pages,int local){
        this.title=title;this.pages=pages;this.local=local;
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,0);}
    static JmDetails read(Context c,String id,JmSeries series){
        var p=prefs(c);
        String album=series==null?id:series.owner;
        String title=p.getString("title."+id,"");
        if(title.isEmpty()&&!id.equals(album))title=p.getString("title."+album,"");
        return new JmDetails(title,p.getInt("pages."+album,0),p.getInt("pdf."+id,0));
    }
    String counts(boolean chapter){
        var parts=new ArrayList<String>();
        if(pages>0)parts.add("全书 "+pages+" 页");
        if(local>0&&(chapter||local!=pages))parts.add((chapter?"本章 ":"PDF ")+local+" 页");
        return String.join("  ·  ",parts);
    }
    static String title(String id,String raw){
        if(raw==null)return "";
        String name=JmSearch.clean(raw);
        if(name.equals(id)||name.equalsIgnoreCase("JM"+id))return "";
        return name.codePointCount(0,name.length())>1024?name.substring(0,name.offsetByCodePoints(0,1024)):name;
    }
    static void save(Context c,String id,String raw,int pages){
        String name=title(id,raw);
        var edit=prefs(c).edit();
        if(!name.isEmpty())edit.putString("title."+id,name);
        if(pages>0)edit.putInt("pages."+id,pages);
        edit.apply();
    }
    static void local(Context c,String id,int pages){
        if(pages>0)prefs(c).edit().putInt("pdf."+id,pages).apply();
    }
    // Older downloads didn't store the page count. Open only the document header off the UI thread.
    static void inspect(Context c,String id){
        File file=JmQueue.pdf(c,id);
        if(!file.isFile()||prefs(c).contains("pdf."+id))return;
        try(var fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            var pdf=new PdfRenderer(fd)){
            local(c,id,pdf.getPageCount());
        }catch(Exception ignored){/* Missing or unreadable copies keep their existing status. */}
    }
}
