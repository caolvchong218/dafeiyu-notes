package io.github.dafeiyu.noteask;

import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;

/** Only the open workspace lives here. Each document owns its page, scroll and zoom. */
final class DeskSession {
    static final String CLOSE_ON_EXIT = "closeTabsOnExit";
    static final String KEY = "readerTabs";
    static final String AT_DESK = "readerInFront";
    final List<String> tabs;
    final String primary, secondary, focus;

    DeskSession(Collection<String> ids, String left, String right, String selected) {
        var valid = new LinkedHashSet<String>();
        for (String id : ids) if (Book.validId(id)) valid.add(id);
        tabs = Collections.unmodifiableList(new ArrayList<>(valid));
        // Removing the left tab promotes the right pane, or the last remaining tab.
        primary = valid.contains(left) ? left : valid.contains(right) ? right
                : tabs.isEmpty() ? null : tabs.get(tabs.size()-1);
        secondary = valid.contains(right) && !right.equals(primary) ? right : null;
        focus = secondary != null && secondary.equals(selected) ? secondary : primary;
    }

    DeskSession select(String id) {
        if (!Book.validId(id)) return this;
        if (id.equals(primary) || id.equals(secondary)) return new DeskSession(tabs, primary, secondary, id);
        var next = new ArrayList<>(tabs);
        next.add(id);
        return new DeskSession(next, id, null, id);
    }

    DeskSession retain(Collection<String> available) {
        var next = new ArrayList<>(tabs);
        next.retainAll(available);
        return new DeskSession(next, primary, secondary, focus);
    }

    String encode() {
        return new JSONArray().put(new JSONArray(tabs)).put(primary).put(secondary).put(focus).toString();
    }

    static DeskSession decode(String raw) {
        if (raw == null || raw.isEmpty()) return new DeskSession(Collections.emptyList(), null, null, null);
        try {
            var data = new JSONArray(raw);
            var ids = new ArrayList<String>();
            var tabs = data.getJSONArray(0);
            for (int i=0; i<tabs.length(); i++) ids.add(tabs.optString(i));
            return new DeskSession(ids, data.optString(1), data.optString(2), data.optString(3));
        } catch (Exception invalid) {
            return new DeskSession(Collections.emptyList(), null, null, null);
        }
    }

    static DeskSession load(SharedPreferences prefs) {
        return decode(prefs.getBoolean(CLOSE_ON_EXIT, false) ? null : prefs.getString(KEY, null));
    }

    void save(SharedPreferences prefs, boolean inReader) {
        var edit = prefs.edit();
        if (tabs.isEmpty() || prefs.getBoolean(CLOSE_ON_EXIT, false)) edit.remove(KEY).remove(AT_DESK);
        else edit.putString(KEY, encode()).putBoolean(AT_DESK, inReader);
        edit.apply();
    }
}
