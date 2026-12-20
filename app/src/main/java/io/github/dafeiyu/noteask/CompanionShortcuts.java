package io.github.dafeiyu.noteask;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Icon;
import java.util.*;

/** Long-press launcher entries stay available even when a book opens straight into chat. */
final class CompanionShortcuts {
    private static final String[][] ACTIONS={
        {"power","阅读助手","power"},{"downloads","本地下载","download"},
        {"home","伴读首页","message-circle"},{"import","批量导入","file-up"}};
    static void publish(Context c){
        if(BuildConfig.NOTES_EDITION||BuildConfig.PHONE_EDITION||ProfileIntake.user()!=0)return;
        new Thread(()->{
            try{
                ShortcutManager manager=c.getSystemService(ShortcutManager.class);
                if(manager==null||manager.isRateLimitingActive())return;
                var shortcuts=new ArrayList<ShortcutInfo>();
                int n=Math.min(ACTIONS.length,manager.getMaxShortcutCountPerActivity());
                var got=manager.getDynamicShortcuts();
                if(got.size()==n&&got.stream().allMatch(s->s.getId().startsWith("reading-2-")))return;
                for(int i=0;i<n;i++){
                    String key=ACTIONS[i][0],label=ACTIONS[i][1];
                    var command=new Intent(c,SettingsActivity.class).setAction(c.getPackageName()+".OPEN_PAGE."+key)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("companion_page",key);
                    var icon=Bitmap.createBitmap(144,144,Bitmap.Config.ARGB_8888);
                    Canvas a=new Canvas(icon);a.drawColor(0xffeaf0ff);a.translate(35,35);a.scale(74/24f,74/24f);
                    Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(0xff3363e9);
                    paint.setStrokeWidth(2.0f);paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setStrokeJoin(Paint.Join.ROUND);a.drawPath(Symbol.lookup(c,ACTIONS[i][2]),paint);
                    shortcuts.add(new ShortcutInfo.Builder(c,"reading-2-"+key)
                        .setShortLabel(label).setLongLabel(label).setIntent(command).setRank(i)
                        .setActivity(new ComponentName(c,SettingsActivity.class))
                        .setIcon(Icon.createWithAdaptiveBitmap(icon)).build());
                }
                if(!shortcuts.isEmpty())manager.setDynamicShortcuts(shortcuts);
            }catch(RuntimeException ignored){/* The in-app entries also work on launchers without shortcuts. */}
        },"companion-shortcuts").start();
    }
}
