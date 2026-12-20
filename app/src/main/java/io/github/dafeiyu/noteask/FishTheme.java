package io.github.dafeiyu.noteask;

import android.content.*;
import android.content.res.Configuration;

final class FishTheme {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("notes_prefs",Context.MODE_PRIVATE);}
    static String mode(Context c){
        var p=prefs(c);
        return p.getString("appearance",p.contains("dark")?(p.getBoolean("dark",false)?"night":"day"):"system");
    }
    static String title(String mode){return switch(mode){case "night"->"夜间模式";case "day"->"日间模式";default->"跟随系统";};}
    static boolean dark(Context c){
        String key=mode(c);
        return "night".equals(key)||"system".equals(key)&&(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    static void set(Context c,String mode){
        if(!mode.equals("system")&&!mode.equals("night")&&!mode.equals("day"))throw new IllegalArgumentException("外观设置无效");
        prefs(c).edit().putString("appearance",mode).apply();
    }
    static int surface(Context c){return dark(c)?0xff1c212b:0xffffffff;}
    static int base(Context c){return dark(c)?0xff11151c:0xfff1f3f7;}
    static int ink(Context c){return dark(c)?0xffeaf0fa:0xff202b3b;}
    static int muted(Context c){return dark(c)?0xffa6b0c4:0xff727c8e;}
    static int blue(Context c){return dark(c)?0xff8baeff:0xff3265e9;}
    static int pale(Context c){return dark(c)?0xff273b5d:0xffe9f0ff;}
}
