package io.github.dafeiyu.noteask;
import android.content.*;

public final class BackgroundActionReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){if("pause".equals(i.getAction()))BackgroundControl.pause(c);}
}
