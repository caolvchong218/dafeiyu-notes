package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import android.service.notification.StatusBarNotification;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Durable notification metadata only. No files, URIs or PendingIntents are persisted here. */
final class RootlessInboxStore {
    static final int MAX_ACTIVE = 100;
    private static final Set<String> STATES = Set.of("pending", "working", "handed", "needs_manual");
    private static boolean recovered;
    private static String storageError = "";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("rootless_inbox", Context.MODE_PRIVATE); }
    static boolean enabled(Context c) { return !BuildConfig.PHONE_EDITION && prefs(c).getBoolean("enabled", false); }
    static String boundSender(Context c) { return prefs(c).getString("sender", ""); }

    static synchronized void setEnabled(Context c, boolean enable) {
        if(BuildConfig.PHONE_EDITION)return;
        SharedPreferences p = prefs(c);
        if (enable && boundSender(c).isEmpty()) { storageError = "请先从文件通知绑定发文件的大号"; return; }
        JSONArray records = read(c);
        if (records == null) return;
        if (!enable) interrupt(records, "接收已暂停，请确认后手动重试", false, System.currentTimeMillis());
        if (!p.edit().putBoolean("enabled", enable).putString("queue", records.toString()).commit()) {
            storageError = "无法保存接收开关；请检查存储空间"; return;
        }
        storageError = "";
        if (enable) RootlessQqNotifications.refresh(c);
    }

    /** Only a sender observed in a currently available, validated file notification can be bound. */
    static synchronized boolean bind(Context c, String sender) {
        if (sender == null || sender.isEmpty()) return false;
        boolean observed = false;
        for (StatusBarNotification candidate : RootlessQqNotifications.candidates()) {
            if (sender.equals(RootlessQqNotifications.sender(candidate))) { observed = true; break; }
        }
        if (!observed) { storageError = "该文件通知已失效，请让发件人重新发一个文件后再绑定"; return false; }
        JSONArray records = read(c);
        if (records == null) return false;
        String old = boundSender(c);
        SharedPreferences.Editor edit = prefs(c).edit().putString("sender", sender);
        if (!old.isEmpty() && !old.equals(sender)) {
            interrupt(records, "绑定的发送者已改变；旧任务须手动确认", true, System.currentTimeMillis());
            edit.putBoolean("enabled", false);
        }
        if (!edit.putString("queue", records.toString()).commit()) { storageError = "无法保存发送者绑定"; return false; }
        if (!old.equals(sender)) {
            JmInbox.prefs(c).edit().remove("recipient").apply();
            JmMonitor.toggle(c,false);
        }
        storageError = "";
        return true;
    }

    static synchronized JSONArray jobs(Context c) {
        JSONArray records = read(c);
        return records == null ? new JSONArray() : records;
    }

    static synchronized JSONObject pending(Context c) {
        if (!enabled(c)) return null;
        JSONArray records = read(c);
        return records == null ? null : firstPending(records, boundSender(c));
    }

    static synchronized boolean claim(Context c, String id) {
        if (!enabled(c)) return false;
        JSONArray records = read(c);
        if (records == null || !claim(records, id, boundSender(c), System.currentTimeMillis())) return false;
        return save(c, records);
    }

    static synchronized void finish(Context c, String id, String state, String message) {
        if (!Set.of("handed", "needs_manual").contains(state)) return;
        JSONArray records = read(c);
        if (records != null && finish(records, id, state, message, System.currentTimeMillis()) && save(c, records)
                && "handed".equals(state)) RootlessQqNotifications.forget(id);
    }

    /** Explicit user action only. Listener delivery and process recovery never call this. */
    static synchronized boolean retry(Context c, String id) {
        JSONArray records = read(c);
        if (records == null || !retry(records, id, boundSender(c), System.currentTimeMillis())) return false;
        return save(c, records);
    }

    /** Called only after the coordinator verifies the actual incoming file in the bound sender's chat. */
    static synchronized boolean resolveName(Context c, String id, String filename) {
        JSONArray records = read(c);
        if (records == null || !resolveName(records, id, boundSender(c), filename, System.currentTimeMillis())) return false;
        return save(c, records);
    }

    /** Names must come from chronological incoming cards in the verified sender's same-minute chat. */
    static synchronized boolean resolveBatchNames(Context c, String activeId, List<String> names) {
        return resolveBatchNames(c,activeId,names,false);
    }

    /** Complete boundaries are independently verified by the coordinator before requesting expansion. */
    static synchronized boolean resolveBatchNames(Context c, String activeId, List<String> names,boolean completeMinuteBlock) {
        if (!enabled(c)) return false;
        JSONArray records = read(c);
        if (records == null || !resolveBatchNames(records, activeId, boundSender(c), names,completeMinuteBlock,System.currentTimeMillis())) return false;
        return save(c, records);
    }

    static synchronized int unresolvedCount(Context c, String activeId) {
        JSONArray records = read(c);
        return records == null ? 0 : RootlessBatchNames.unresolvedCount(records, activeId, boundSender(c));
    }

    static synchronized String enqueue(Context c, String key, long postTime, RootlessNotice notice) {
        if (!enabled(c) || notice == null || !notice.sender.equals(boundSender(c))) return null;
        JSONArray records = read(c);
        if (records == null) return null;
        JSONObject row = append(records, key, postTime, notice, System.currentTimeMillis());
        if (row == null || !save(c, records) || row.optBoolean("overflow") || "handed".equals(row.optString("state"))) return null;
        return row.optString("id");
    }

    static synchronized String status(Context c) {
        JSONArray records = read(c);
        if (!storageError.isEmpty()) return storageError;
        String prefix = enabled(c) ? "免 Shizuku 接收已开启" : "免 Shizuku 接收已关闭";
        if (boundSender(c).isEmpty()) return prefix + "；请从文件通知绑定发文件的大号";
        int pending = 0, working = 0, manual = 0, overflow = 0, handed = 0, unresolved = 0;
        if (records != null) for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i); if (row == null) continue;
            if (row.optString("name").isEmpty() && !"handed".equals(row.optString("state"))) unresolved++;
            if (row.optBoolean("overflow")) { overflow++; continue; }
            switch (row.optString("state")) {
                case "pending": pending++; break;
                case "working": working++; break;
                case "needs_manual": manual++; break;
                case "handed": handed++; break;
                default: break;
            }
        }
        String value = prefix + "；发件人：" + boundSender(c) + "；等待 " + pending + "，处理中 " + working
            + "，需手动处理 " + manual + "，已交接 " + handed;
        if (unresolved > 0) value += "；文件名待核对 " + unresolved;
        if (overflow > 0) value += "；队列上限 " + MAX_ACTIVE + "，另有 " + overflow + " 个文件通知未入队，请手动处理或腾出位置后重试";
        if (pending > 0) value += "。文件通知不代表已下载；重启后等待任务会重新打开普通 QQ 核对，已中断任务需手动确认";
        return value;
    }

    private static JSONArray read(Context c) {
        try {
            JSONArray records = new JSONArray(prefs(c).getString("queue", "[]"));
            if (!recovered) {
                boolean changed = interrupt(records, "上次处理已中断；请先确认文件是否已导入，再手动重试", false, System.currentTimeMillis());
                if (changed && !save(c, records)) return null;
                recovered = true;
            }
            return records;
        } catch (Exception error) {
            storageError = "接收队列无法读取，原始记录已保留；请手动接收文件";
            return null;
        }
    }

    private static boolean save(Context c, JSONArray records) {
        if (!prefs(c).edit().putString("queue", records.toString()).commit()) {
            storageError = "无法保存接收队列；不会自动继续，请手动接收文件"; return false;
        }
        storageError = "";
        return true;
    }

    static JSONObject append(JSONArray records, String key, long postTime, RootlessNotice notice, long now) {
        if (key == null || key.isEmpty() || postTime < 0 || notice == null
                || (!notice.name.isEmpty() && !RootlessNotice.validFileName(notice.name))) return null;
        String id = RootlessNotice.id(key, postTime, notice.name);
        JSONObject previous = find(records, id);
        if (previous != null) return previous;
        boolean overflow = activeCount(records) >= MAX_ACTIVE;
        try {
            JSONObject row = new JSONObject().put("id", id).put("key", key).put("postTime", postTime)
                .put("name", notice.name).put("sender", notice.sender).put("created", now).put("updated", now)
                .put("state", overflow ? "needs_manual" : "pending").put("overflow", overflow)
                .put("message", overflow ? "活动队列已满 100 项，本通知未入队；请手动接收或腾出位置后重试"
                    : notice.name.isEmpty() ? "已收到 QQ 文件通知，文件名待核对；尚未下载文件"
                    : "已收到文件通知，等待打开 QQ；尚未下载文件");
            records.put(row);
            return row;
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

    static JSONObject firstPending(JSONArray records, String sender) {
        // Serialize handoffs: never start another file while a prior one is working.
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (row != null && "working".equals(row.optString("state"))) return null;
        }
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (row != null && !row.optBoolean("overflow") && sender.equals(row.optString("sender"))
                    && "pending".equals(row.optString("state"))) return row;
        }
        return null;
    }

    static boolean claim(JSONArray records, String id, String sender, long now) {
        JSONObject row = firstPending(records, sender);
        if (row == null || !row.optString("id").equals(id)) return false;
        update(row, "working", row.optString("name").isEmpty() ? "正在打开 QQ，文件名待核对；尚未确认下载或交接"
            : "正在打开 QQ 文件；尚未确认下载或交接", now);
        return true;
    }

    static boolean resolveName(JSONArray records, String id, String sender, String filename, long now) {
        JSONObject row = find(records, id);
        if (row == null || sender == null || sender.isEmpty() || !sender.equals(row.optString("sender"))
                || !"working".equals(row.optString("state")) || !RootlessNotice.validFileName(filename)) return false;
        String previous = row.optString("name");
        if (!previous.isEmpty() && !previous.equals(filename)) return false;
        try { row.put("name", filename); }
        catch (Exception impossible) { throw new IllegalStateException(impossible); }
        update(row, "working", "已在 QQ 核对文件名；尚未确认下载或交接", now);
        return true;
    }

    static boolean resolveBatchNames(JSONArray records, String activeId, String sender, List<String> names, long now) {
        return resolveBatchNames(records,activeId,sender,names,false,now);
    }

    static boolean resolveBatchNames(JSONArray records,String activeId,String sender,List<String> names,boolean completeMinuteBlock,long now) {
        var plan = RootlessBatchNames.plan(records, activeId, sender, names);
        java.util.List<RootlessBatchNames.ExtraFile> additions=java.util.Collections.emptyList();
        if(plan==null) {
            var expansion=RootlessBatchNames.expansion(records,activeId,sender,names,completeMinuteBlock);
            if(expansion==null)return false;
            plan=expansion.assignments;additions=expansion.additions;
            if(activeCount(records)+additions.size()>MAX_ACTIVE)return false;
        }
        java.util.List<JSONObject> extraRows=new java.util.ArrayList<>();
        // Prepare all rows before touching any existing record; commit still happens once at the caller.
        try {
            for(var file:additions) {
                if(find(records,file.id)!=null)return false;
                extraRows.add(new JSONObject().put("id",file.id).put("key",file.key).put("postTime",file.postTime)
                    .put("name",file.name).put("sender",sender).put("created",now).put("updated",now)
                    .put("state","pending").put("overflow",false).put("source","verified_minute_block")
                    .put("parentId",file.parentId).put("message","已核对完整 QQ 文件批次；补入被合并通知省略的文件，等待下载或交接"));
            }
        } catch(Exception impossible) { throw new IllegalStateException(impossible); }
        // Validate the whole mapping first; no partial changes on count/name/sender ambiguity.
        for (var entry : plan.entrySet()) {
            JSONObject row = find(records, entry.getKey());
            if (row == null || !row.optString("name").isEmpty()) return false;
        }
        for (var entry : plan.entrySet()) {
            JSONObject row = find(records, entry.getKey());
            try { row.put("name", entry.getValue()); }
            catch (Exception impossible) { throw new IllegalStateException(impossible); }
            update(row, row.optString("state"), "已在 QQ 按顺序核对批量文件名；尚未确认下载或交接", now);
        }
        for(var row:extraRows)records.put(row);
        return true;
    }

    static boolean finish(JSONArray records, String id, String state, String message, long now) {
        JSONObject row = find(records, id);
        if (row == null || !Set.of("handed", "needs_manual").contains(state) || "handed".equals(row.optString("state"))) return false;
        if ("handed".equals(state) && (!"working".equals(row.optString("state"))
                || !RootlessNotice.validFileName(row.optString("name")))) return false;
        update(row, state, message == null ? "" : message, now);
        return true;
    }

    static boolean retry(JSONArray records, String id, String sender, long now) {
        JSONObject row = find(records, id);
        if (row == null || !sender.equals(row.optString("sender")) || !"needs_manual".equals(row.optString("state"))) return false;
        if (activeCount(records) >= MAX_ACTIVE) return false;
        try { row.put("overflow", false); } catch (Exception impossible) { throw new IllegalStateException(impossible); }
        update(row, "pending", "用户已请求重试；等待可用的 QQ 文件通知入口", now);
        return true;
    }

    static boolean interrupt(JSONArray records, String message, boolean includePending, long now) {
        boolean changed = false;
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i); if (row == null) continue;
            String state = row.optString("state");
            if ("working".equals(state) || (includePending && "pending".equals(state))) {
                update(row, "needs_manual", message, now); changed = true;
            }
        }
        return changed;
    }

    static int activeCount(JSONArray records) {
        int count = 0;
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (row != null && ("pending".equals(row.optString("state")) || "working".equals(row.optString("state")))) count++;
        }
        return count;
    }

    private static JSONObject find(JSONArray records, String id) {
        if (id == null || id.isEmpty()) return null;
        for (int i = 0; i < records.length(); i++) {
            JSONObject row = records.optJSONObject(i);
            if (row != null && id.equals(row.optString("id"))) return row;
        }
        return null;
    }

    private static void update(JSONObject row, String state, String message, long now) {
        if (!STATES.contains(state)) throw new IllegalArgumentException("Unknown queue state");
        try { row.put("state", state).put("message", message).put("updated", now); }
        catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
}
