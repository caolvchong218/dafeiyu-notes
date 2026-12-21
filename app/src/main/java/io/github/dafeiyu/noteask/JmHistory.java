package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** A presentation filter only. Download, deduplication and delivery keep using the full queue. */
final class JmHistory {
    static final String PREF="jm_history_hidden_v1";

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,0);}

    static boolean clearable(Context c,JmQueue.Row row){
        boolean delivered=row.remote&&JmQueue.READY.equals(row.state)&&JmDelivery.sent(c,row);
        return terminal(row,delivered);
    }

    static boolean terminal(JmQueue.Row row,boolean delivered){
        return JmQueue.FAIL.equals(row.state)||JmQueue.CANCEL.equals(row.state)
                ||JmQueue.READY.equals(row.state)&&(!row.remote||delivered);
    }

    static boolean isHidden(Map<String,?> hidden,JmQueue.Row row){
        return row.token.equals(hidden.get(row.storage()));
    }

    static List<JmQueue.Row> rows(Context c){
        synchronized(JmQueue.class){
            var rows=JmQueue.rows(c);
            var hidden=prefs(c).getAll();
            rows.removeIf(row->isHidden(hidden,row)&&clearable(c,row));
            return rows;
        }
    }

    // A sheet may remain open during a retry, completion or a new request for the same number.
    static Map<String,String> changes(List<JmQueue.Row> snapshot,List<JmQueue.Row> current,
                                      Map<String,?> hidden,Predicate<JmQueue.Row> clearable){
        var states=new HashMap<String,String>();
        for(var row:snapshot)states.put(row.token,row.state);
        var changes=new HashMap<String,String>();
        for(var row:current){
            if(row.state.equals(states.get(row.token))&&!isHidden(hidden,row)&&clearable.test(row))
                changes.put(row.storage(),row.token);
        }
        return changes;
    }

    /** Pass only the clearable records offered for confirmation. */
    static int clear(Context c,List<JmQueue.Row> snapshot){
        synchronized(JmQueue.class){
            var prefs=prefs(c);
            var changes=changes(snapshot,JmQueue.rows(c),prefs.getAll(),row->clearable(c,row));
            if(changes.isEmpty())return 0;
            var edit=prefs.edit();
            changes.forEach(edit::putString);
            edit.apply();
            return changes.size();
        }
    }

    // The file is shared across routes. Prefer the owner's row, otherwise the latest ready copy.
    static JmQueue.Row ready(List<JmQueue.Row> rows,String id){
        JmQueue.Row fallback=null;
        for(var row:rows){
            if(!row.id.equals(id)||!JmQueue.READY.equals(row.state))continue;
            if(row.route.owner)return row;
            if(fallback==null)fallback=row;
        }
        return fallback;
    }

    static boolean restore(Context c,String id){
        synchronized(JmQueue.class){
            var prefs=prefs(c);
            var hidden=prefs.getAll();
            if(hidden.isEmpty())return false;
            var row=ready(JmQueue.rows(c),id);
            if(row==null||!isHidden(hidden,row))return false;
            prefs.edit().remove(row.storage()).apply();
            return true;
        }
    }

    private JmHistory(){}
}
