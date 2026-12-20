package io.github.dafeiyu.noteask;

import android.app.*;
import android.content.*;
import android.os.SystemClock;

public final class RecoveryReceiver extends BroadcastReceiver {
    static void schedule(Context c){
        if(!BackgroundControl.enabled(c))return;
        var intent=PendingIntent.getBroadcast(c,73,new Intent(c,RecoveryReceiver.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+5000,intent);
    }
    static void cancel(Context c){
        var intent=PendingIntent.getBroadcast(c,73,new Intent(c,RecoveryReceiver.class),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
        if(intent!=null){c.getSystemService(AlarmManager.class).cancel(intent);intent.cancel();}
    }
    @Override public void onReceive(Context c,Intent i){BackgroundControl.resume(c);}
}
