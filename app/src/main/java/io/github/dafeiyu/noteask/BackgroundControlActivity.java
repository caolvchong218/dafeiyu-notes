package io.github.dafeiyu.noteask;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;

/** A single, durable pause for the overlay, document following and QQ preview service. */
public final class BackgroundControlActivity extends AppCompatActivity {
    private TextView title,details,overlay,link,usage;
    private MaterialButton power;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean active(){
        if(!BackgroundControl.enabled(this))return false;
        if(!BuildConfig.PHONE_EDITION)return true;
        var settings=new Config(this).p;
        return settings.getBoolean("assistantEnabled",false)||settings.getBoolean("autoDocument",false);
    }
    private final Runnable refresh=()->{
        boolean enabled=active();
        title.setText(BackgroundControl.summary(this));
        details.setText(enabled?(BuildConfig.PHONE_EDITION?"悬浮问答":"Notein 悬浮问答与 QQ 文件快捷导入"):
            (BuildConfig.PHONE_EDITION?"应用内聊天和图片提问照常可用":"笔记内问答与手动导入照常可用"));
        power.setText(enabled?"暂停阅读助手":"开启阅读助手");
        overlay.setText(Settings.canDrawOverlays(this)?"已允许":"去开启");
        link.setText(NoteinAccessService.connected()?"已连接":"去开启");
        usage.setText(NoteinLink.permitted(this)?"已允许":"去开启");
    };
    @Override public void onCreate(Bundle b){
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(b);BackgroundControl.hideOwnCards(this);
        var page=Palette.page(this,"阅读助手");
        var state=Palette.card(this);page.addView(state);
        var row=Ui.row(this);state.addView(row);
        row.addView(new Symbol(this,"power","阅读助手状态",FishTheme.blue(this),22,null),Ui.dp(this,36),Ui.dp(this,40));
        title=Palette.text(this,"",19,Palette.TEXT,true);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        details=Palette.text(this,"",14,Palette.SOFT,false);state.addView(details);Ui.gap(state,15);
        power=Palette.button(this,"开启阅读助手",true,v->change());state.addView(power,-1,Ui.dp(this,50));
        Ui.gap(page,20);
        var permissions=Palette.card(this);page.addView(permissions);
        permissions.addView(Palette.text(this,"权限",16,Palette.TEXT,true));Ui.gap(permissions,5);
        overlay=right(permissions,"悬浮窗",this::requestOverlay);
        link=right(permissions,"文档关联",()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        usage=right(permissions,"随 Notein 显示",()->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        Ui.gap(page,12);
        var foot=Ui.row(this);page.addView(foot);
        if(!BuildConfig.PHONE_EDITION)foot.addView(Palette.action(this,"手动接收文件",v->startActivity(new Intent(this,FileInboxActivity.class))));
        foot.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        foot.addView(Palette.action(this,BuildConfig.NOTES_EDITION?"返回":"回到桌面",v->{
            if(BuildConfig.NOTES_EDITION){finish();return;}
            BackgroundControl.hideOwnCards(this);startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));finish();
        }));
    }
    private void requestOverlay(){
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));
    }
    private TextView right(LinearLayout parent,String name,Runnable tap){
        var row=Ui.row(this);row.setMinimumHeight(Ui.dp(this,54));row.setOnClickListener(v->tap.run());
        row.addView(Palette.text(this,name,15,Palette.TEXT,false),new LinearLayout.LayoutParams(0,-2,1));
        var status=Palette.text(this,"",14,Palette.SOFT,false);row.addView(status);
        row.addView(Palette.icon(this,"next","打开"+name,Palette.SOFT,null),Ui.dp(this,30),Ui.dp(this,34));
        parent.addView(row);
        return status;
    }
    private void change(){
        if(active())BackgroundControl.pause(this);
        else{
            if(BuildConfig.PHONE_EDITION)new Config(this).p.edit().putBoolean("assistantEnabled",true).apply();
            BackgroundControl.start(this);
            if((BuildConfig.PHONE_EDITION||BuildConfig.NOTES_EDITION)&&BackgroundControl.floating(this)&&!Settings.canDrawOverlays(this))requestOverlay();
        }
        updateNow();
    }
    private void updateNow(){handler.removeCallbacks(refresh);refresh.run();handler.postDelayed(refresh,1200);}
    @Override protected void onResume(){
        super.onResume();BubbleService.external(true);
        if(BuildConfig.PHONE_EDITION||BuildConfig.NOTES_EDITION)BubbleService.ensure(this);
        updateNow();
    }
    @Override protected void onPause(){handler.removeCallbacks(refresh);BubbleService.external(false);super.onPause();}
}
