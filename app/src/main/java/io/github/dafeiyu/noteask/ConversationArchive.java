package io.github.dafeiyu.noteask;

import java.util.Map;
import org.json.*;

/** Lossless local recycle-bin envelope. No API credentials are stored here. */
final class ConversationArchive {
    static JSONObject pack(String title,Map<String,?> state)throws Exception{
        JSONObject data=new JSONObject();for(var e:state.entrySet())if(e.getValue() instanceof String)data.put(e.getKey(),e.getValue());
        return new JSONObject().put("title",DocumentThreads.title(title)).put("time",System.currentTimeMillis()).put("state",data);
    }
    static JSONObject state(JSONObject archive)throws Exception{
        if(archive.getString("title").trim().isEmpty())throw new JSONException("Missing document title");
        JSONObject data=archive.getJSONObject("state");
        new JSONArray(data.getString("history"));new JSONArray(data.getString("attachments"));new JSONArray(data.getString("excerpts"));
        for(String k:new String[]{"source","question","lastClip"})data.getString(k);
        return data;
    }
}
