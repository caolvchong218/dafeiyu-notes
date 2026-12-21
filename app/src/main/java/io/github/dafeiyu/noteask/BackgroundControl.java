package io.github.dafeiyu.noteask;

import android.app.ActivityManager;
import android.content.*;
import android.provider.Settings;
import android.service.quicksettings.TileService;

/** The durable reading-assistant switch. Reading preferences survive a pause. */
final class BackgroundControl {
    static boolean enabled(Context c){return android.os.Process.myUid()/100000==0&&c.getSharedPreferences("background_control",0).getBoolean("enabled",!BuildConfig.NOTES_EDITION);}
    static boolean floating(Context c){return new Config(c).p.getBoolean("assistantEnabled",!BuildConfig.NOTES_EDITION);}
    static boolean followsDocuments(Context c){
        return !BuildConfig.NOTES_EDITION||floating(c)||new Config(c).p.getBoolean("autoDocument",false);
    }
    private static boolean hasFeature(Context c){
        return followsDocuments(c)||new Config(c).p.getBoolean(QqFileQuickOpen.SETTING,false);
    }
    // A feature switch can resume the notebook's assistant. Merely viewing settings
    // or disabling a feature while paused must never resume the others.
    static void featureChanged(Context c,boolean on){
        if(BuildConfig.NOTES_EDITION){
            if(!hasFeature(c)){pause(c);return;}
            if(on&&!enabled(c)){start(c);return;}
        }
        NoteinAccessService.backgroundChanged();
        if(floating(c))BubbleService.ensure(c);
        else c.stopService(new Intent(c,BubbleService.class));
    }
    static void hideOwnCards(Context c){
        if(BuildConfig.NOTES_EDITION)return;
        try{
            for(var task:c.getSystemService(ActivityManager.class).getAppTasks()){
                var info=task.getTaskInfo();
                var base=info.baseIntent.getComponent();
                boolean home=base!=null&&(base.getClassName().equals(HomeActivity.class.getName())||
                        base.getClassName().equals(SettingsActivity.class.getName())&&Intent.ACTION_MAIN.equals(info.baseIntent.getAction()));
                if(c instanceof HomeActivity activity&&activity.getTaskId()==info.taskId)home=true;
                task.setExcludeFromRecents(!home);
            }
        }catch(RuntimeException ignored){}
    }
    static void start(Context source){
        Context c=source.getApplicationContext();
        if(BuildConfig.NOTES_EDITION&&!hasFeature(c))new Config(c).p.edit().putBoolean("assistantEnabled",true).apply();
        c.getSharedPreferences("background_control",0).edit().putBoolean("enabled",true).commit();
        // A rapid pause/start can still have the old service's onDestroy queued.
        // An explicit start must reach Android even while that old instance reports running.
        BubbleService.ensure(c,true);resume(c);
    }
    static void resume(Context c){
        if(!enabled(c))return;
        NoteinAccessService.backgroundChanged();BubbleService.ensure(c);
        hideOwnCards(c);refreshTile(c);
    }
    static void pause(Context source){
        Context c=source.getApplicationContext();c.getSharedPreferences("background_control",0).edit().putBoolean("enabled",false).commit();
        RecoveryReceiver.cancel(c);ProfileIntake.stop();CompanionReader.release();NoteinAccessService.backgroundChanged();
        c.stopService(new Intent(c,BubbleService.class));refreshTile(c);
    }
    static String summary(Context c){
        if(!enabled(c))return "阅读助手已暂停";
        var p=new Config(c).p;boolean floating=floating(c);
        if(BuildConfig.PHONE_EDITION&&!floating&&!p.getBoolean("autoDocument",false))return "伴读小窗未开启 · 聊天可直接使用";
        if(floating&&!Settings.canDrawOverlays(c))return "已开启 · 需要悬浮窗权限";
        if(floating&&!BubbleService.running())return "已开启 · 悬浮助手待启动";
        if(floating&&p.getBoolean("linkNotein",!BuildConfig.NOTES_EDITION)&&!NoteinLink.permitted(c))return "已开启 · 自动显示权限待开启";
        if(BuildConfig.NOTES_EDITION){
            if((p.getBoolean("autoDocument",false)||QqFileQuickOpen.enabled(c))&&!NoteinAccessService.connected())return "已开启 · 需要辅助功能权限";
            if(!followsDocuments(c))return "QQ 预览快捷按钮已开启";
        }else if(!NoteinAccessService.connected())return "已开启 · 文档关联未连接";
        return floating?"阅读助手运行中":"文档关联运行中 · 悬浮助手已关闭";
    }
    static String details(Context c){
        if(!enabled(c))return BuildConfig.PHONE_EDITION?"伴读小窗与文档跟随已暂停。\n对话和设置保留，聊天与图片提问仍可使用。":"悬浮助手、文档跟随与 QQ 预览快捷按钮已暂停。\n聊天和手动文件接收仍可使用。";
        var p=new Config(c).p;boolean floating=floating(c),linked=p.getBoolean("linkNotein",!BuildConfig.NOTES_EDITION);
        return "悬浮助手："+(!floating?"已在设置中关闭":BubbleService.running()?"服务运行中":Settings.canDrawOverlays(c)?"待启动":"需要悬浮窗权限")
            +"\n文档关联："+(BuildConfig.PHONE_EDITION&&!p.getBoolean("autoDocument",false)?"未开启，按需在设置中启用":NoteinAccessService.connected()?"已连接":"未连接，请在文档关联权限中开启辅助功能")
            +"\n随 Notein 显示："+(!floating?"悬浮助手关闭时不显示":!linked?"已关闭，使用常驻悬浮按钮":NoteinLink.permitted(c)?"已授权":"需要使用情况访问权限")
            +(BuildConfig.PHONE_EDITION?"\n聊天附件：从＋选择图片或文件":("\nQQ 预览快捷按钮："+(QqFileQuickOpen.enabled(c)?"在支持的文件里显示":"已关闭")
            +"\n手动文件接收：可从其他应用分享或选择本机文件"));
    }
    static void refreshTile(Context c){try{TileService.requestListeningState(c,new ComponentName(c,BackgroundTileService.class));}catch(RuntimeException ignored){}}
}
