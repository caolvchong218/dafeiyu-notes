package io.github.dafeiyu.noteask;

import android.app.Application;

public final class WhaleApplication extends Application {
    @Override public void onCreate(){
        super.onCreate();
        if(ProfileIntake.user()!=0){
            try{getPackageManager().setComponentEnabledSetting(new android.content.ComponentName(this,LibraryActivity.class),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,android.content.pm.PackageManager.DONT_KILL_APP);}
            catch(RuntimeException ignored){}
            return;
        }
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this);
        var p=new Config(this).p;
        if(!p.getBoolean("deskInit",false)){
            p.edit().putBoolean("assistantEnabled",false).putBoolean("autoDocument",false).putBoolean("linkNotein",false)
                .putBoolean("deskInit",true).apply();
        }
        Shelf.IO.execute(()->{
            Config config=new Config(this);
            if(!config.hasToken(config.base())&&ReadingBridge.installed(this,ReadingBridge.COMPANION))ReadingBridge.sync(this);
        });
    }
}
