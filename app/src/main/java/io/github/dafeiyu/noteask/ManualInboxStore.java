package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Manual import history. Legacy QQ records remain read-only and available to document matching. */
final class ManualInboxStore {
    private static final Set<String> HANDED=Set.of("handed","confirmed","duplicate");
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("manual_inbox",0);}
    private static SharedPreferences legacy(Context c){return c.getSharedPreferences("file_inbox",0);}
    static synchronized JSONArray jobs(Context c)throws Exception {
        return merged(new JSONArray(prefs(c).getString("records","[]")),legacyRecords(legacy(c).getString("queue","[]")));
    }
    static JSONArray legacyRecords(String value){try{return new JSONArray(value);}catch(Exception ignored){return new JSONArray();}}
    static JSONArray merged(JSONArray current,JSONArray old)throws Exception {
        JSONArray result=new JSONArray();
        for(int i=0;i<old.length();i++){JSONObject row=old.optJSONObject(i);if(row!=null)result.put(new JSONObject(row.toString()));}
        for(int i=0;i<current.length();i++){JSONObject row=current.optJSONObject(i);if(row!=null)result.put(new JSONObject(row.toString()));}
        return result;
    }
    static boolean hasState(JSONArray records,String hash,boolean includeUncertain){
        if(hash==null||hash.isEmpty())return false;
        for(int i=0;i<records.length();i++){
            JSONObject job=records.optJSONObject(i);if(job==null||!hash.equals(job.optString("hash")))continue;
            String state=job.optString("state");
            if(HANDED.contains(state)||(includeUncertain&&Set.of("handing","pending_check").contains(state)))return true;
        }return false;
    }
    static synchronized boolean wasHanded(Context c,String hash)throws Exception {
        return hash!=null&&!hash.isEmpty()&&(prefs(c).contains("handed_"+hash)||legacy(c).contains("handed_"+hash)||hasState(jobs(c),hash,false));
    }
    static synchronized void record(Context c,File file,String hash,String state)throws Exception {
        var p=prefs(c);JSONArray records=new JSONArray(p.getString("records","[]"));
        String path=file.getCanonicalPath();JSONObject entry=new JSONObject().put("name",file.getName()).put("path",path)
            .put("hash",hash).put("state",state).put("received",System.currentTimeMillis());
        boolean replaced=false;for(int i=0;i<records.length();i++)if(path.equals(records.getJSONObject(i).optString("path"))){records.put(i,entry);replaced=true;break;}
        if(!replaced)records.put(entry);
        SharedPreferences.Editor edit=p.edit().putString("records",records.toString());
        if("handed".equals(state))edit.putLong("handed_"+hash,System.currentTimeMillis());
        if(!edit.commit())throw new IOException("无法保存导入记录；文件已保留");
    }
    /** Persist an uncertain handoff before launching. Never automatically replay it after process death. */
    static synchronized boolean claim(Context c,File file,String hash,boolean explicitRepeat)throws Exception {
        if(!explicitRepeat){
            if(wasHanded(c,hash)){record(c,file,hash,"duplicate");return false;}
            if(hasState(jobs(c),hash,true)){record(c,file,hash,"pending_check");return false;}
        }
        record(c,file,hash,"handing");return true;
    }
}
