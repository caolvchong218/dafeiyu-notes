package io.github.dafeiyu.noteask;

import java.util.*;
import java.util.function.Predicate;
import org.json.*;

/** Accept both the converted Notein records and legacy backups containing just folder paths. */
final class FolderIndex {
    final LinkedHashSet<String> names=new LinkedHashSet<>();
    final LinkedHashSet<String> stars=new LinkedHashSet<>();
    final LinkedHashMap<String,Integer> colors=new LinkedHashMap<>();

    static FolderIndex read(String raw)throws JSONException{
        raw=raw.trim();
        var root=raw.startsWith("[")?new JSONObject().put("folders",new JSONArray(raw)):new JSONObject(raw);
        var result=new FolderIndex();JSONArray rows=root.getJSONArray("folders");
        for(int i=0;i<rows.length();i++){
            Object value=rows.opt(i);
            if(value instanceof String name){
                if(!name.isEmpty())result.names.add(name);
            }else if(value instanceof JSONObject row){
                String name=row.optString("path","");if(name.isEmpty())continue;
                result.names.add(name);
                if(row.optBoolean("favorite"))result.stars.add(name);
                if(row.has("color"))result.colors.put(name,row.optInt("color"));
            }
        }
        JSONArray favorites=root.optJSONArray("folderFavorites");
        if(favorites!=null)for(int i=0;i<favorites.length();i++){
            String path=favorites.optString(i,"");if(result.names.contains(path))result.stars.add(path);
        }
        JSONObject palette=root.optJSONObject("folderColors");
        if(palette!=null)for(String path:result.names)if(palette.has(path))result.colors.put(path,palette.optInt(path));
        return result;
    }
    JSONObject encode()throws JSONException{
        var result=new JSONObject().put("folders",new JSONArray(names));
        JSONArray f=new JSONArray();JSONObject c=new JSONObject();
        for(String path:names){
            if(stars.contains(path))f.put(path);
            if(colors.containsKey(path))c.put(path,colors.get(path));
        }
        return result.put("folderFavorites",f).put("folderColors",c);
    }
    FolderIndex remap(String from,String to){
        FolderIndex out=new FolderIndex();
        for(String path:names){
            String target=path.equals(from)||path.startsWith(from+"/")?to+path.substring(from.length()):path;
            if(!out.names.add(target))throw new IllegalArgumentException("已有同名文件夹");
            if(stars.contains(path))out.stars.add(target);
            if(colors.containsKey(path))out.colors.put(target,colors.get(path));
        }
        return out;
    }
    void merge(FolderIndex extra,Predicate<String> allowed){
        for(String path:extra.names){
            if(!allowed.test(path))continue;
            names.add(path);
            if(extra.stars.contains(path))stars.add(path);
            if(extra.colors.containsKey(path))colors.putIfAbsent(path,extra.colors.get(path));
        }
    }
}
