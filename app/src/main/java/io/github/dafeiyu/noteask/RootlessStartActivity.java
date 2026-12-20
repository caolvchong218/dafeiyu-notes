package io.github.dafeiyu.noteask;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;

/** Explicit, bounded restart entry. It never retries failed files or changes system permissions. */
public final class RootlessStartActivity extends AppCompatActivity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private TextView status;
    private ProgressBar progress;
    private MaterialButton action;
    private boolean resumed,completed;
    private long deadline;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);BackgroundControl.hideOwnCards(this);
        getWindow().setStatusBarColor(Color.WHITE);getWindow().setNavigationBarColor(Color.WHITE);
        FrameLayout stage=new FrameLayout(this);stage.setBackgroundColor(Color.rgb(246,248,252));
        LinearLayout panel=Ui.column(this);panel.setPadding(dp(28),dp(28),dp(28),dp(24));panel.setBackground(Ui.bg(Color.WHITE,22,this));
        TextView title=Ui.label(this,"启动文件导入",21);title.setTypeface(null,android.graphics.Typeface.BOLD);panel.addView(title);
        TextView subtitle=Ui.label(this,"重启后也可以从这里恢复 QQ → Notein",13);subtitle.setTextColor(Ui.MUTED);panel.addView(subtitle);Ui.gap(panel,18);
        progress=new ProgressBar(this);panel.addView(progress,new LinearLayout.LayoutParams(dp(32),dp(32)));Ui.gap(panel,12);
        status=Ui.label(this,"正在连接文件接收服务…",15);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(status);Ui.gap(panel,14);
        action=Ui.button(this,"重新检查",v->begin());action.setVisibility(View.GONE);panel.addView(action,new LinearLayout.LayoutParams(-1,dp(48)));
        MaterialButton back=Ui.button(this,"返回",v->finish());back.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(237,242,255)));back.setTextColor(Ui.GREEN);back.setElevation(0);panel.addView(back,new LinearLayout.LayoutParams(-1,dp(48)));
        var layout=new FrameLayout.LayoutParams(Math.min(dp(440),getResources().getDisplayMetrics().widthPixels-dp(40)),-2,Gravity.CENTER);stage.addView(panel,layout);setContentView(stage);
    }

    private int dp(int value){return Ui.dp(this,value);}
    private boolean notificationAllowed(){
        NotificationManager manager=getSystemService(NotificationManager.class);
        return manager!=null&&manager.isNotificationListenerAccessGranted(new ComponentName(this,RootlessQqNotifications.class));
    }
    private boolean accessibilityAllowed(){
        String enabled=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(enabled==null)return false;
        ComponentName wanted=new ComponentName(this,NoteinAccessService.class);
        for(String entry:enabled.split(":"))if(wanted.equals(ComponentName.unflattenFromString(entry)))return true;
        return false;
    }
    private void begin(){
        handler.removeCallbacksAndMessages(null);if(!resumed||completed)return;
        progress.setVisibility(View.VISIBLE);action.setVisibility(View.GONE);status.setText("正在连接文件接收服务…");
        if(android.os.Process.myUid()/100000!=0){blocked("请在普通 QQ 和 Notein 所在的主空间打开大肥鱼伴读。","返回首页",this::finish);return;}
        BackgroundControl.start(this);
        if(!notificationAllowed()){blocked("需要通知访问，才能接收 QQ 的文件通知。","开启通知访问",()->open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));return;}
        if(!accessibilityAllowed()&&!NoteinAccessService.connected()){blocked("需要开启大肥鱼伴读的辅助服务，才能完成文件交接。","开启辅助服务",()->open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));return;}
        if(!Settings.canDrawOverlays(this)){blocked("需要悬浮窗权限，才能显示导入进度和暂停入口。","允许悬浮窗",()->open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));return;}
        if(RootlessInboxStore.boundSender(this).isEmpty()){blocked("请先选择发文件的大号；原有绑定会自动保留。","绑定发件人",()->open(new Intent(this,RootlessInboxActivity.class)));return;}
        RootlessInboxStore.setEnabled(this,true);
        if(!RootlessInboxStore.enabled(this)){blocked(RootlessInboxStore.status(this),"打开导入设置",()->open(new Intent(this,RootlessInboxActivity.class)));return;}
        if(!RootlessQqNotifications.connected())try{NotificationListenerService.requestRebind(new ComponentName(this,RootlessQqNotifications.class));}catch(RuntimeException ignored){}
        NoteinAccessService.rootlessChanged();deadline=SystemClock.elapsedRealtime()+10_000L;checkConnections();
    }
    private void checkConnections(){
        if(!resumed||completed)return;
        if(!notificationAllowed()){blocked("通知访问尚未开启。","开启通知访问",()->open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));return;}
        if(NoteinAccessService.connected()&&RootlessQqNotifications.connected()){
            NoteinAccessService.rootlessChanged();status.setText("已连接，返回桌面后开始处理待导入文件。");
            handler.postDelayed(this::returnHome,400);return;
        }
        status.setText("正在连接…\nQQ 文件通知："+(RootlessQqNotifications.connected()?"已连接":"等待连接")+"\n辅助服务："+(NoteinAccessService.connected()?"已连接":"等待连接"));
        if(SystemClock.elapsedRealtime()<deadline){handler.postDelayed(this::checkConnections,350);return;}
        if(!NoteinAccessService.connected())blocked("辅助服务还未连接。请检查大肥鱼伴读的辅助服务开关，返回后会再次检查。","检查辅助服务",()->open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        else blocked("通知访问已授权，但系统还未连接。请检查通知访问开关，返回后会再次检查。","检查通知访问",()->open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
    }
    private void returnHome(){
        if(!resumed||completed)return;
        // Permission/service state can change during the short success indication.
        if(!BackgroundControl.enabled(this)||!RootlessInboxStore.enabled(this)||!notificationAllowed()||!Settings.canDrawOverlays(this)||!NoteinAccessService.connected()||!RootlessQqNotifications.connected()){begin();return;}
        try{
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            completed=true;Toast.makeText(this,"文件导入已启动，桌面闲置后处理队列",Toast.LENGTH_LONG).show();finish();
        }catch(RuntimeException unavailable){blocked("文件接收已开启，请手动返回桌面并保持解锁。","查看导入队列",()->open(new Intent(this,RootlessInboxActivity.class)));}
    }
    private void blocked(String message,String label,Runnable next){
        handler.removeCallbacksAndMessages(null);progress.setVisibility(View.GONE);status.setText(message);action.setText(label);action.setVisibility(View.VISIBLE);action.setOnClickListener(v->next.run());
    }
    private void open(Intent intent){try{startActivity(intent);}catch(RuntimeException unavailable){Toast.makeText(this,"无法打开此设置，请从系统设置中检查对应权限。",Toast.LENGTH_LONG).show();}}
    @Override protected void onResume(){super.onResume();resumed=true;begin();}
    @Override protected void onPause(){resumed=false;handler.removeCallbacksAndMessages(null);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);super.onDestroy();}
}
