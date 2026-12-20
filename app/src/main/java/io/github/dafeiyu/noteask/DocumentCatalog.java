package io.github.dafeiyu.noteask;

import android.content.Context;
import java.io.File;
import java.util.*;
import org.json.JSONObject;

final class DocumentCatalog {
    static boolean hidden(Context c,String title){return c.getSharedPreferences("hidden_documents",0).contains(DocumentThreads.title(title));}
    static void remember(Context c,String title){if(!hidden(c,title))c.getSharedPreferences("document_index",0).edit().putLong(DocumentThreads.title(title),System.currentTimeMillis()).apply();}
    static void revive(Context c,String title){c.getSharedPreferences("hidden_documents",0).edit().remove(DocumentThreads.title(title)).apply();remember(c,title);}
    static void hide(Context c,String title){String name=DocumentThreads.title(title);c.getSharedPreferences("hidden_documents",0).edit().putBoolean(name,true).commit();c.getSharedPreferences("document_index",0).edit().remove(name).apply();}
    static List<String> titles(Context c){
        var prefs=c.getSharedPreferences("document_index",0);Map<String,Long> names=new HashMap<>();
        for(var entry:prefs.getAll().entrySet())if(entry.getValue() instanceof Long)names.put(entry.getKey(),(Long)entry.getValue());
        // Recover pre-index conversations only when the attachment name matches their actual storage key.
        for(Object raw:c.getSharedPreferences("document_cache",0).getAll().values())try{
            String name=new JSONObject((String)raw).optString("name");if(name.toLowerCase(Locale.ROOT).endsWith(".pdf"))name=name.substring(0,name.length()-4);
            File file=new File(c.getApplicationInfo().dataDir+"/shared_prefs",DocumentThreads.key(name)+".xml");
            if(file.isFile())names.putIfAbsent(name,file.lastModified());
        }catch(Exception ignored){}
        String active=Session.get(c).documentTitle;names.putIfAbsent(active,System.currentTimeMillis());
        List<String> result=new ArrayList<>(names.keySet());result.removeIf(name->hidden(c,name));result.sort((a,b)->Long.compare(names.get(b),names.get(a)));return result;
    }
}
