package io.github.dafeiyu.noteask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Matches already verified, chronological incoming cards to one notification-minute batch. */
final class RootlessBatchNames {
    private RootlessBatchNames() {}

    /** Returns null on any ambiguity, without changing the supplied queue. */
    static Map<String, String> plan(JSONArray records, String activeId, String sender, List<String> visibleNames) {
        JSONObject active = active(records, activeId, sender);
        if (active == null || visibleNames == null || visibleNames.isEmpty()) return null;
        List<JSONObject> unresolved = unresolved(records, active, sender);
        if (unresolved.isEmpty() || !active.optString("name").isEmpty()) return null;
        long minute = active.optLong("postTime") / 60_000L;
        Set<String> assigned = new HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (sameBatch(row, sender, minute) && !row.optString("name").isEmpty())
                assigned.add(row.optString("name"));
        }
        List<String> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String name : visibleNames) {
            // A repeated visible filename is ambiguous even when it was assigned previously.
            if (!RootlessNotice.validFileName(name) || !seen.add(name)) return null;
            if (!assigned.contains(name)) candidates.add(name);
        }
        if (candidates.size() != unresolved.size()) return null;
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < unresolved.size(); i++) {
            String id = unresolved.get(i).optString("id");
            if (id.isEmpty() || result.put(id, candidates.get(i)) != null) return null;
        }
        return result;
    }

    static int unresolvedCount(JSONArray records, String activeId, String sender) {
        JSONObject active = active(records, activeId, sender);
        return active == null ? 0 : unresolved(records, active, sender).size();
    }

    /** A suppressed timestamp cannot make an older unfinished file part of the current batch. */
    static boolean clearAfterAnchor(JSONArray records,String sender,long anchorTime,long noticeTime) {
        if(records==null||sender==null||sender.trim().isEmpty()||anchorTime<0||noticeTime<=anchorTime
                ||anchorTime/60_000L>=noticeTime/60_000L)return false;
        long minute=noticeTime/60_000L;
        for(int i=0;i<records.length();i++) {
            JSONObject row=records.optJSONObject(i);
            if(row==null||!sender.equals(row.optString("sender")))continue;
            long time=row.optLong("postTime",-1);
            if(time<0)return false;
            if(time>anchorTime&&time/60_000L<minute&&!"handed".equals(row.optString("state")))return false;
        }
        return true;
    }

    static final class ExtraFile {
        final String id,key,name,parentId;
        final long postTime;
        ExtraFile(String parentId,long minute,long postTime,String name) {
            this.parentId=parentId;this.postTime=postTime;this.name=name;
            key="verified-chat-block:"+parentId+":"+minute+":"+name;
            id=RootlessNotice.id(key,postTime,name);
        }
    }
    static final class Expansion {
        final Map<String,String> assignments;
        final List<ExtraFile> additions;
        Expansion(Map<String,String> assignments,List<ExtraFile> additions) {
            this.assignments=assignments;this.additions=additions;
        }
    }

    /** Extra cards require a separately proven complete minute block, not notification-count guessing. */
    static Expansion expansion(JSONArray records,String activeId,String sender,List<String> visibleNames,boolean completeMinuteBlock) {
        if(!completeMinuteBlock||visibleNames==null||visibleNames.size()>10)return null;
        JSONObject active=active(records,activeId,sender);
        if(active==null||!active.optString("name").isEmpty())return null;
        List<JSONObject> unresolved=unresolved(records,active,sender);
        if(unresolved.size()<2)return null;
        long minute=active.optLong("postTime")/60_000L;
        Set<String> assigned=new HashSet<>(),ids=new HashSet<>();
        for(int i=0;i<records.length();i++) {
            JSONObject row=records.optJSONObject(i);if(row==null)continue;
            String rowId=row.optString("id");
            if(rowId.isEmpty()||!ids.add(rowId))return null;
            if(sender.equals(row.optString("sender"))&&!row.optString("name").isEmpty())assigned.add(row.optString("name"));
            if(sameBatch(row,sender,minute)) {
                String state=row.optString("state");
                if(row.optBoolean("overflow")||!("pending".equals(state)||"working".equals(state)||"handed".equals(state)))return null;
                if("working".equals(state)&&!activeId.equals(rowId))return null;
                if("handed".equals(state)&&row.optString("name").isEmpty())return null;
            }
        }
        List<String> candidates=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(String name:visibleNames) {
            if(!RootlessNotice.validFileName(name)||!seen.add(name))return null;
            if(!assigned.contains(name))candidates.add(name);
        }
        // Fewer/equal cards must never manufacture an expansion or consume unrelated failures.
        if(candidates.size()<=unresolved.size())return null;
        Map<String,String> assignments=new LinkedHashMap<>();
        for(int i=0;i<unresolved.size();i++)assignments.put(unresolved.get(i).optString("id"),candidates.get(i));
        List<ExtraFile> additions=new ArrayList<>();
        long postTime=unresolved.get(unresolved.size()-1).optLong("postTime");
        for(int i=unresolved.size();i<candidates.size();i++) {
            ExtraFile file=new ExtraFile(activeId,minute,postTime,candidates.get(i));
            if(!ids.add(file.id))return null;
            additions.add(file);
        }
        return new Expansion(assignments,additions);
    }

    private static JSONObject active(JSONArray records, String id, String sender) {
        if (records == null || id == null || id.isEmpty() || sender == null || sender.isEmpty()) return null;
        JSONObject found = null;
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (row != null && id.equals(row.optString("id"))) {
                if (found != null) return null;
                found = row;
            }
        }
        return found != null && sender.equals(found.optString("sender"))
            && "working".equals(found.optString("state")) && !found.optBoolean("overflow")
            && found.has("postTime") && found.optLong("postTime", -1) >= 0 ? found : null;
    }

    private static boolean sameBatch(JSONObject row, String sender, long minute) {
        return row != null && sender.equals(row.optString("sender")) && row.has("postTime")
            && row.optLong("postTime", -1) >= 0 && row.optLong("postTime") / 60_000L == minute;
    }

    private static List<JSONObject> unresolved(JSONArray records, JSONObject active, String sender) {
        long minute = active.optLong("postTime") / 60_000L;
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (sameBatch(row, sender, minute) && row.optString("name").isEmpty() && !row.optBoolean("overflow")
                    && ("pending".equals(row.optString("state")) || "working".equals(row.optString("state"))))
                result.add(row);
        }
        // List.sort is stable: equal postTime values retain notification insertion order.
        result.sort(Comparator.comparingLong(row -> row.optLong("postTime")));
        return result;
    }
}
