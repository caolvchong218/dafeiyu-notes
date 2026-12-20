package io.github.dafeiyu.noteask;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;

final class ManualIntakeMigration {
    private ManualIntakeMigration(){}
    static synchronized void apply(Context c){
        var migration=c.getSharedPreferences("manual_intake_migration",0);
        if(!BuildConfig.PHONE_EDITION&&!migration.getBoolean("separate_pc_bot",false)){
            RootlessInboxStore.prefs(c).edit().putBoolean("enabled",false).commit();
            JmInbox.prefs(c).edit().putString("from","").commit();
            JmQueue.cancelRemote(c);
            migration.edit().putBoolean("separate_pc_bot",true).commit();
        }
        if(migration.getBoolean("retired_auto_inbox",false))return;
        // Keep the old queue, hashes and received files available for history and PDF lookup.
        if(!c.getSharedPreferences("file_inbox",0).edit().putBoolean("enabled",false)
            .putBoolean("wakeReceiverRequested",false).putLong("pendingSince",0)
            .putString("status","自动接收已停用，现由手动分享导入").commit())return;
        for(String oldService:new String[]{"FileInboxService","QqFileNotifications"}){
            try{c.stopService(new Intent().setClassName(c.getPackageName(),c.getPackageName()+"."+oldService));}catch(RuntimeException ignored){}
        }
        try{c.getSystemService(NotificationManager.class).cancel(42);}catch(RuntimeException ignored){}
        // The previous alarm could include an auto-inbox recovery. Future alarms are reading-only.
        RecoveryReceiver.cancel(c);
        migration.edit().putBoolean("retired_auto_inbox",true).commit();
    }
}
