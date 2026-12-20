package io.github.dafeiyu.noteask;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Listens only to the owner's ordinary QQ. PendingIntents stay in this process's memory. */
public final class RootlessQqNotifications extends NotificationListenerService {
    private static final Object LOCK = new Object();
    private static final Map<String, StatusBarNotification> CANDIDATES = new LinkedHashMap<>();
    private static final Map<String, PendingIntent> INTENTS = new LinkedHashMap<>();
    private static volatile boolean connected;

    public static boolean connected() { return connected; }

    public static List<StatusBarNotification> candidates() {
        synchronized (LOCK) {
            List<StatusBarNotification> result = new ArrayList<>(CANDIDATES.values());
            result.sort(Comparator.comparingLong(StatusBarNotification::getPostTime).reversed());
            return result;
        }
    }

    public static String sender(StatusBarNotification notification) {
        RootlessNotice notice = notice(notification);
        return notice == null ? "" : notice.sender;
    }

    public static String fileName(StatusBarNotification notification) {
        RootlessNotice notice = notice(notification);
        return notice == null ? "" : notice.name;
    }

    public static String sender(Notification notification) {
        RootlessNotice notice = notice(notification);
        return notice == null ? "" : notice.sender;
    }

    public static String fileName(Notification notification) {
        RootlessNotice notice = notice(notification);
        return notice == null ? "" : notice.name;
    }

    public static PendingIntent pendingIntent(String id) {
        synchronized (LOCK) { return INTENTS.get(id); }
    }

    static void forget(String id) { synchronized (LOCK) { INTENTS.remove(id); } }

    /** Called when the user enables reception; active candidates still undergo exact sender checks. */
    static void refresh(Context c) {
        List<StatusBarNotification> current = candidates();
        current.sort(Comparator.comparingLong(StatusBarNotification::getPostTime));
        for (StatusBarNotification candidate : current) remember(c, candidate);
    }

    @Override public void onListenerConnected() {
        connected = true;
        synchronized (LOCK) { CANDIDATES.clear(); }
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                Arrays.sort(active, Comparator.comparingLong(StatusBarNotification::getPostTime));
                for (StatusBarNotification notification : active) filePosted(notification);
            }
        } catch (SecurityException ignored) { clear(); }
    }

    @Override public void onListenerDisconnected() { clear(); }

    @Override public void onDestroy() { clear(); super.onDestroy(); }

    private static void clear() {
        connected = false;
        synchronized (LOCK) { CANDIDATES.clear(); INTENTS.clear(); }
    }

    @Override public void onNotificationPosted(StatusBarNotification notification) {
        if(notification==null||!RootlessNotice.QQ.equals(notification.getPackageName())||notification.getUserId()!=0)return;
        JmInbox.posted(this, notification);
        filePosted(notification);
    }

    private void filePosted(StatusBarNotification notification) {
        RootlessNotice parsed = notice(notification);
        if (parsed == null) {
            if (notification != null) synchronized (LOCK) { CANDIDATES.remove(notification.getKey()); }
            return;
        }
        synchronized (LOCK) { CANDIDATES.put(notification.getKey(), notification); }
        remember(this, notification);
    }

    @Override public void onNotificationRemoved(StatusBarNotification notification) {
        if (notification == null) return;
        synchronized (LOCK) {
            StatusBarNotification latest = CANDIDATES.get(notification.getKey());
            if (latest != null && latest.getPostTime() <= notification.getPostTime()) CANDIDATES.remove(notification.getKey());
        }
        // An already captured PendingIntent may remain valid after dismissal. Cancellation is
        // handled by the coordinator, which moves that one job to needs_manual without retrying.
    }

    private static void remember(Context context, StatusBarNotification notification) {
        RootlessNotice parsed = notice(notification);
        if (parsed == null) return;
        String id = RootlessInboxStore.enqueue(context, notification.getKey(), notification.getPostTime(), parsed);
        PendingIntent intent = notification.getNotification().contentIntent;
        if (id != null && intent != null) synchronized (LOCK) { INTENTS.put(id, intent); }
    }

    private static RootlessNotice notice(StatusBarNotification notification) {
        if (notification == null || notification.getNotification() == null) return null;
        Notification n = notification.getNotification();
        if (!RootlessNotice.sourceAllowed(notification.getPackageName(), notification.getUserId(),
                (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0)) return null;
        return notice(n);
    }

    private static RootlessNotice notice(Notification notification) {
        if (notification == null || notification.extras == null
                || (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        Bundle extras = notification.extras;
        // Group-conversation notices do not identify an unambiguous private-chat sender.
        boolean group = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
            || extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null;
        String title = chars(extras.getCharSequence(Notification.EXTRA_TITLE));
        RootlessNotice regular = RootlessNotice.parse(title, chars(extras.getCharSequence(Notification.EXTRA_TEXT)), group);
        RootlessNotice expanded = RootlessNotice.parse(title, chars(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)), group);
        return RootlessNotice.combine(regular, expanded);
    }

    private static String chars(CharSequence text) { return text == null ? "" : text.toString(); }
}
