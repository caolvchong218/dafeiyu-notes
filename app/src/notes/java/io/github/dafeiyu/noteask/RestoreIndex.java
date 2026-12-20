package io.github.dafeiyu.noteask;

import java.util.*;
import org.json.JSONObject;

/** Match a backup revision by stable book identity, even after restoring a conflicting copy. */
final class RestoreIndex {
    private final Map<String,String> primary=new HashMap<>(), recovered=new HashMap<>();
    private final HashSet<String> usedTitles=new HashSet<>();

    private static String key(String id,JSONObject data){
        return id+"|"+data.optLong("modified")+"|"+data.optString("sha").toLowerCase(Locale.ROOT);
    }
    private static String label(String folder,String title){
        return folder+"\u0000"+title.toLowerCase(Locale.ROOT);
    }
    void include(JSONObject data){
        if(data.optLong("trash")>0)return;
        String id=data.optString("id"),source=data.optString("restoredFrom");
        primary.put(key(id,data),id);
        if(!source.isEmpty()&&!source.equals(id))recovered.putIfAbsent(key(source,data),id);
        usedTitles.add(label(data.optString("folder"),data.optString("title")));
    }
    String find(JSONObject meta){
        String k=key(meta.optString("id"),meta);
        String id=primary.get(k);
        return id!=null?id:recovered.get(k);
    }
    String reserve(String folder,String title){
        String name=title;
        int n=1;
        while(!usedTitles.add(label(folder,name)))name=title+" ("+(++n)+")";
        return name;
    }
    static String rewrite(String link,Map<String,String> targets){
        int pos=link.indexOf('#');
        if(pos<1)return link;
        String id=link.substring(0,pos),target=targets.get(id);
        return target==null||id.equals(target)?link:target+link.substring(pos);
    }
    static long readLimit(boolean archive,long available,long regular){
        return archive?Math.max(0,available/2):regular;
    }
}
