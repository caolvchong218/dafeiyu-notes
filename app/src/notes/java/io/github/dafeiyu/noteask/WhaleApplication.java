package io.github.dafeiyu.noteask;

import android.app.Application;

public final class WhaleApplication extends Application implements JmFiling.Library, LinkedBooks.Library {
    @Override public java.util.List<LinkedBooks.Paper> chatPapers(){
        var list=new java.util.ArrayList<LinkedBooks.Paper>();
        for(Book b:Shelf.all(this))if(!b.trashed()&&b.pdf().isFile())
            list.add(new LinkedBooks.Paper(b.title(),b.data.optString("folder",""),b.pdf()));
        return list;
    }
    @Override public boolean fileDownload(String id){
        return ProfileIntake.user()==0&&JmShelf.file(this,id);
    }

    @Override public void onCreate(){
        super.onCreate();
        if(ProfileIntake.user()!=0){
            // Secondary profiles keep the existing share entry only.
            for(Class<?> component:new Class<?>[]{LibraryActivity.class,ChatActivity.class,BackgroundTileService.class,
                    BootReceiver.class,NoteinAccessService.class}){
                try{getPackageManager().setComponentEnabledSetting(new android.content.ComponentName(this,component),
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,android.content.pm.PackageManager.DONT_KILL_APP);}
                catch(RuntimeException ignored){}
            }
            return;
        }
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this);
        var p=new Config(this).p;
        if(!p.getBoolean("deskInit",false)){
            p.edit().putBoolean("assistantEnabled",false).putBoolean("autoDocument",false).putBoolean("linkNotein",false)
                .putBoolean(QqFileQuickOpen.SETTING,false).putBoolean("deskInit",true).apply();
        }
        Shelf.IO.execute(()->{
            Config config=new Config(this);
            if(!config.hasToken(config.base())&&ReadingBridge.installed(this,ReadingBridge.COMPANION))ReadingBridge.sync(this);
        });
    }
}
