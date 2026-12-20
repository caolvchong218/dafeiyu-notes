package io.github.dafeiyu.noteask;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;

/** Explicit resource controls; the reading bubble and legacy file inbox retain their own switches. */
final class JmMonitor {
    private JmMonitor(){}
    static boolean toggle(Context c,boolean wanted){
        if(BuildConfig.PHONE_EDITION||android.os.Process.myUid()/100000!=0)return false;
        if(wanted){
            String saved=JmInbox.prefs(c).getString("recipient","");
            if(!saved.matches("[1-9][0-9]{4,12}")||RootlessInboxStore.boundSender(c).isEmpty()
                ||!Settings.canDrawOverlays(c)||!NoteinAccessService.connected()||
                !c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                    new ComponentName(c,RootlessQqNotifications.class)))return false;
        }
        if(wanted!=JmInbox.enabled(c)&&!JmInbox.enable(c,wanted))return false;
        NoteinAccessService.resourcesChanged();
        JmWidget.refresh(c);
        return true;
    }
}
