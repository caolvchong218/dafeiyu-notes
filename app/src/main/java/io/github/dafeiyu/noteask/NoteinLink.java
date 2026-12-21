package io.github.dafeiyu.noteask;

import android.app.AppOpsManager;
import android.content.Context;

final class NoteinLink {
    static final String NOTEIN="com.orion.notein";
    static boolean permitted(Context c){
        try{
            AppOpsManager ops=c.getSystemService(AppOpsManager.class);
            return ops!=null&&ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;
        }catch(SecurityException e){return false;}
    }
    static boolean shouldShow(boolean enabled,boolean permitted,String foreground,boolean chatVisible,boolean screenUnlocked){
        return screenUnlocked&&!chatVisible&&(!enabled||(permitted&&NOTEIN.equals(foreground)));
    }
}
