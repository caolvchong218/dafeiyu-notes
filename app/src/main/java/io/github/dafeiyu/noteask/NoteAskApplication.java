package io.github.dafeiyu.noteask;

/** Retire the optional automated inbox without changing reading preferences or user files. */
public final class NoteAskApplication extends android.app.Application {
    @Override public void onCreate(){
        super.onCreate();
        if(!BuildConfig.PHONE_EDITION&&ProfileIntake.user()==ProfileIntake.PROFILE){
            ProfileIdentity.prepare(this);
            var pm=getPackageManager();
            for(Class<?> cls:new Class<?>[]{SettingsActivity.class,ChatActivity.class,BootReceiver.class,NoteinAccessService.class,BackgroundTileService.class,JmDocuments.class}){
                try{pm.setComponentEnabledSetting(new android.content.ComponentName(this,cls),
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,android.content.pm.PackageManager.DONT_KILL_APP);}
                catch(RuntimeException ignored){}
            }
            return;
        }
        ManualIntakeMigration.apply(this);
        CompanionShortcuts.publish(this);
        if(!BuildConfig.PHONE_EDITION){BiliApp.init(this);JmQueue.pruneMissingSample(this);}
    }
}
