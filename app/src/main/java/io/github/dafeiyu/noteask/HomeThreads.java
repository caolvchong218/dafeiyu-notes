package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.UUID;

/** Local conversations and the embedded home session live independently of the reading overlay. */
final class HomeThreads {
    private static final String LAST="lastHomeTitle", FREE="聊天 · ";
    static final String DEFAULT="未关联文档";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("companion_threads",0);}
    static String current(Context c){
        String id=BuildConfig.PHONE_EDITION?null:prefs(c).getString(LAST,null);
        if(id==null||DocumentCatalog.hidden(c,id))id=Session.get(c).documentTitle;
        if(!DocumentCatalog.hidden(c,id))return id;
        for(String title:DocumentCatalog.titles(c))return title;
        return DocumentCatalog.hidden(c,DEFAULT)?create(c):DEFAULT;
    }
    static void remember(Context c,String id){
        if(!BuildConfig.PHONE_EDITION)prefs(c).edit().putString(LAST,id).apply();
        else Session.selectDocument(c,id);
    }
    static String create(Context c){
        String id=FREE+UUID.randomUUID();
        DocumentCatalog.revive(c,id);
        remember(c,id);
        return id;
    }
    static boolean standalone(String title){
        if(DEFAULT.equals(title))return true;
        if(title==null||!title.startsWith(FREE)||title.length()!=FREE.length()+36)return false;
        try{return UUID.fromString(title.substring(FREE.length())).toString().equals(title.substring(FREE.length()));}
        catch(IllegalArgumentException e){return false;}
    }
    static String display(Context c,String id){
        if(DEFAULT.equals(id))return "随聊";
        if(!standalone(id))return id.replace('_',' ');
        return prefs(c).getString(id,"新对话");
    }
    static void firstMessage(Context c,String id,String text){
        if(!standalone(id)||DEFAULT.equals(id)||prefs(c).contains(id))return;
        String name=compact(text);
        if(!name.isEmpty())prefs(c).edit().putString(id,name).apply();
    }
    static String compact(String s){
        if(s==null)return "";
        String v=s.trim().replaceAll("\\s+"," ");
        return v.codePointCount(0,v.length())<=28?v:v.substring(0,v.offsetByCodePoints(0,28))+"…";
    }
}
