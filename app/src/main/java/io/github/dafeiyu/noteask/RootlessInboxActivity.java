package io.github.dafeiyu.noteask;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Explicit setup and controls for the ordinary, same-space QQ notification flow. */
public final class RootlessInboxActivity extends AppCompatActivity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final boolean primary=android.os.Process.myUid()/100000==0;
    private boolean resumed,rendering;
    private SwitchMaterial enabled;
    private TextView status,notificationStatus,accessStatus,senderStatus,queueSummary;
    private MaterialButton stop,resumeAssistant;
    private final Runnable refresh=new Runnable(){
        @Override public void run(){
            if(!resumed)return;
            render();
            handler.postDelayed(this,1000);
        }
    };

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        BackgroundControl.hideOwnCards(this);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.rgb(246,248,252));
        LinearLayout page=Ui.column(this);
        page.setBackgroundColor(Color.rgb(246,248,252));
        LinearLayout header=Ui.row(this);
        header.setPadding(dp(12),dp(8),dp(20),dp(8));
        header.setBackgroundColor(Color.WHITE);
        TextView back=Ui.label(this,"‹",30);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回");
        back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView title=Ui.label(this,"QQ 本地自动导入",21);
        title.setTypeface(null,Typeface.BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(header);

        FrameLayout stage=new FrameLayout(this);
        page.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        stage.addView(scroll,new FrameLayout.LayoutParams(Math.min(dp(680),getResources().getDisplayMetrics().widthPixels),-1,Gravity.CENTER_HORIZONTAL));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(dp(680),r-l);
            if(scroll.getLayoutParams().width!=width){scroll.getLayoutParams().width=width;scroll.requestLayout();}
        });
        LinearLayout root=Ui.column(this);
        root.setPadding(dp(20),dp(20),dp(20),dp(28));
        scroll.addView(root);

        LinearLayout control=card(root,"自动导入","默认关闭；准备好后由你开启。");
        enabled=new SwitchMaterial(this);
        enabled.setText("启用 QQ 本地自动导入");
        enabled.setTextColor(Ui.INK);
        enabled.setTextSize(15);
        enabled.setMinHeight(dp(52));
        control.addView(enabled,new LinearLayout.LayoutParams(-1,-2));
        enabled.setOnCheckedChangeListener((button,on)->{if(!rendering)changeEnabled(on);});
        status=Ui.label(this,"",14);
        status.setPadding(dp(14),dp(12),dp(14),dp(12));
        status.setBackground(Ui.bg(Color.rgb(239,244,255),12,this));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        control.addView(status,new LinearLayout.LayoutParams(-1,-2));
        stop=button(control,"立即暂停自动导入",v->changeEnabled(false));
        resumeAssistant=button(control,"恢复阅读助手并继续",v->changeEnabled(true));
        note(control,"开启时会同时启动阅读助手；暂停阅读助手也会暂停自动处理。关闭本页开关后停止后续自动操作，已经交给 Notein 的文件仍需在 Notein 核对。");

        LinearLayout preparation=card(root,"使用方式","无需 Shizuku，也不需要连接电脑。");
        note(preparation,"用普通 QQ 登录收件小号，让 QQ、Notein 和大肥鱼伴读位于同一主空间，不使用应用分身。\n只处理已绑定发件人的文件通知。请让发文件的大号先给这个小号发一份文件，再从下方选择发件人。");
        Ui.gap(preparation,8);
        note(preparation,"开启后，在桌面保持解锁并闲置，会短暂显示 QQ 和 Notein 来下载、交接文件。收到文件不会自动发送给 AI。\n「已交给 Notein」仅表示交接已发起，请在 Notein 中核对文件是否完整导入。");

        LinearLayout permissions=card(root,"系统连接","在系统设置中开启大肥鱼伴读的对应服务。");
        notificationStatus=Ui.label(this,"",13);
        permissions.addView(notificationStatus);
        button(permissions,"开启通知访问",v->openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        accessStatus=Ui.label(this,"",13);
        permissions.addView(accessStatus);
        button(permissions,"开启辅助服务",v->openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        button(permissions,"允许读取 QQ 新保存的图片",v->requestPermissions(new String[]{android.os.Build.VERSION.SDK_INT>=33?"android.permission.READ_MEDIA_IMAGES":"android.permission.READ_EXTERNAL_STORAGE"},62));
        note(permissions,"图片文件会通过 QQ 保存到相册，再在本地转成单页 PDF 导入 Notein；仅核对本次新保存到 QQ 相册的图片，原图保留。");

        LinearLayout sender=card(root,"绑定发件人","绑定发文件的大号，收件小号只是登录在这台设备上的 QQ 账号。");
        senderStatus=Ui.label(this,"",14);
        sender.addView(senderStatus);
        button(sender,"从现有文件通知选择发件人",v->chooseSender());
        note(sender,"按 QQ 通知中显示的发件人名称识别。请选择私聊文件通知，并确认名称与文件都正确。");

        LinearLayout queue=card(root,"最近队列","通知进入队列后，仍需要完成下载和交给 Notein 的步骤。");
        queueSummary=Ui.label(this,"",13);
        queue.addView(queueSummary);
        button(queue,"查看最近队列",v->showQueue());
        note(queue,"遇到需要人工处理的任务，请先核对 QQ 和 Notein，再从队列中主动选择重试。");
        button(root,"返回",v->finish());
        setContentView(page);
        render();
    }

    private int dp(int value){return Ui.dp(this,value);}
    private LinearLayout card(LinearLayout parent,String title,String subtitle){
        LinearLayout box=Ui.column(this);
        box.setPadding(dp(20),dp(18),dp(20),dp(18));
        var background=Ui.bg(Color.WHITE,20,this);
        background.setStroke(dp(1),Color.rgb(232,237,246));
        box.setBackground(background);
        parent.addView(box,new LinearLayout.LayoutParams(-1,-2));
        Ui.gap(parent,16);
        TextView heading=Ui.label(this,title,17);
        heading.setTypeface(null,Typeface.BOLD);
        box.addView(heading);
        if(!subtitle.isEmpty())note(box,subtitle);
        Ui.gap(box,10);
        return box;
    }
    private void note(LinearLayout parent,String text){
        TextView label=Ui.label(this,text,13);
        label.setTextColor(Color.rgb(100,111,133));
        label.setLineSpacing(dp(3),1);
        parent.addView(label);
    }
    private MaterialButton button(LinearLayout parent,String title,View.OnClickListener click){
        MaterialButton button=Ui.button(this,title,click);
        button.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(237,242,255)));
        button.setTextColor(Ui.GREEN);
        button.setElevation(0);
        button.setMinHeight(dp(52));
        parent.addView(button,new LinearLayout.LayoutParams(-1,-2));
        return button;
    }
    private boolean notificationAllowed(){
        NotificationManager manager=getSystemService(NotificationManager.class);
        return manager!=null&&manager.isNotificationListenerAccessGranted(new ComponentName(this,RootlessQqNotifications.class));
    }
    private void render(){
        if(enabled==null)return;
        boolean on=RootlessInboxStore.enabled(this);
        rendering=true;
        enabled.setChecked(on);
        rendering=false;
        stop.setVisibility(on?View.VISIBLE:View.GONE);
        resumeAssistant.setVisibility(on&&!BackgroundControl.enabled(this)?View.VISIBLE:View.GONE);
        String sender=RootlessInboxStore.boundSender(this);
        senderStatus.setText(sender.isEmpty()?"尚未绑定发件人":"已绑定："+sender);
        boolean notificationReady=notificationAllowed();
        notificationStatus.setText("通知访问："+(!notificationReady?"未开启":RootlessQqNotifications.connected()?"已连接":"已授权，等待服务连接"));
        accessStatus.setText("辅助服务："+(NoteinAccessService.connected()?"已连接":"未连接"));
        String summary;
        if(!primary)summary="当前是应用分身空间。请在与 Notein 相同的主空间设置自动导入。";
        else if(!on)summary="自动导入已关闭。";
        else if(!BackgroundControl.enabled(this))summary="阅读助手已暂停，自动导入也已暂停。";
        else if(!notificationReady||!RootlessQqNotifications.connected())summary="已开启，正在等待通知访问服务连接。";
        else if(!NoteinAccessService.connected())summary="已开启，正在等待辅助服务连接。";
        else if(sender.isEmpty())summary="请先绑定发件人。";
        else summary=RootlessInboxStore.status(this);
        if(summary==null||summary.isBlank())summary="已开启。回到桌面，保持解锁并闲置后处理队列。";
        if(!summary.contentEquals(status.getText()))status.setText(summary);
        JSONArray jobs=RootlessInboxStore.jobs(this);
        int pending=0,working=0,manual=0,handed=0;
        for(int i=0;i<jobs.length();i++){
            JSONObject job=jobs.optJSONObject(i);
            if(job==null)continue;
            switch(job.optString("state")){
                case "pending"->pending++;
                case "working"->working++;
                case "needs_manual"->manual++;
                case "handed"->handed++;
                default->{ }
            }
        }
        queueSummary.setText(jobs.length()==0?"暂无文件任务":"待处理 "+pending+" · 处理中 "+working+"\n待人工处理 "+manual+" · 已交给 Notein 待核对 "+handed);
    }
    private void changeEnabled(boolean on){
        if(!on){
            RootlessInboxStore.setEnabled(this,false);
            NoteinAccessService.rootlessChanged();
            render();
            return;
        }
        if(!primary){
            render();
            new AlertDialog.Builder(this).setTitle("请在主空间设置")
                .setMessage("普通 QQ、Notein 和大肥鱼伴读需要在同一主空间。当前应用分身空间不能开启此功能。")
                .setPositiveButton("知道了",null).show();
            return;
        }
        if(!notificationAllowed()||!RootlessQqNotifications.connected()){
            render();
            new AlertDialog.Builder(this).setTitle("先连接通知访问")
                .setMessage("请在系统设置中开启大肥鱼伴读的通知访问，返回此页后等待显示「已连接」。")
                .setNegativeButton("取消",null).setPositiveButton("去设置",(d,w)->openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).show();
            return;
        }
        if(!NoteinAccessService.connected()){
            render();
            new AlertDialog.Builder(this).setTitle("先连接辅助服务")
                .setMessage("请在系统辅助功能设置中开启大肥鱼伴读，返回此页后等待显示「已连接」。")
                .setNegativeButton("取消",null).setPositiveButton("去设置",(d,w)->openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)).show();
            return;
        }
        if(RootlessInboxStore.boundSender(this).isEmpty()){
            render();
            new AlertDialog.Builder(this).setTitle("先绑定发件人")
                .setMessage("请从 QQ 当前的文件通知中选择发件人。只会处理这位发件人的文件通知。")
                .setNegativeButton("取消",null).setPositiveButton("选择发件人",(d,w)->chooseSender()).show();
            return;
        }
        BackgroundControl.start(this);
        RootlessInboxStore.setEnabled(this,true);
        NoteinAccessService.rootlessChanged();
        render();
        Toast.makeText(this,"已开启。回到桌面，保持解锁并闲置后处理队列。",Toast.LENGTH_LONG).show();
    }
    private void openSettings(String action){
        try{startActivity(new Intent(action));}
        catch(RuntimeException unavailable){Toast.makeText(this,"无法打开设置，请从系统设置中开启对应服务。",Toast.LENGTH_LONG).show();}
    }
    private void chooseSender(){
        if(!primary){Toast.makeText(this,"请在主空间选择 QQ 发件人。",Toast.LENGTH_LONG).show();return;}
        if(!notificationAllowed()||!RootlessQqNotifications.connected()){
            new AlertDialog.Builder(this).setTitle("先连接通知访问")
                .setMessage("连接后才能读取 QQ 当前的文件通知。")
                .setNegativeButton("取消",null).setPositiveButton("去设置",(d,w)->openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).show();
            return;
        }
        List<StatusBarNotification> candidates=new ArrayList<>(RootlessQqNotifications.candidates());
        if(candidates.isEmpty()){
            new AlertDialog.Builder(this).setTitle("还没有可选择的文件通知")
                .setMessage("请在这台设备的普通 QQ 登录收件小号，让发件人发来一份支持的文件，并保留通知。然后回到此页再次选择。")
                .setPositiveButton("知道了",null).show();
            return;
        }
        String[] labels=new String[candidates.size()];
        for(int i=0;i<candidates.size();i++){
            StatusBarNotification notification=candidates.get(i);
            labels[i]=RootlessQqNotifications.sender(notification)+"\n"+fileLabel(RootlessQqNotifications.fileName(notification));
        }
        new AlertDialog.Builder(this).setTitle("选择发件人的文件通知")
            .setItems(labels,(d,which)->confirmSender(candidates.get(which)))
            .setNegativeButton("取消",null).show();
    }
    private void confirmSender(StatusBarNotification notification){
        String sender=RootlessQqNotifications.sender(notification);
        String name=fileLabel(RootlessQqNotifications.fileName(notification));
        String current=RootlessInboxStore.boundSender(this);
        boolean changing=!current.isEmpty()&&!current.equals(sender);
        new AlertDialog.Builder(this).setTitle(changing?"更换绑定发件人？":"绑定这位发件人？")
            .setMessage("发件人："+sender+"\n文件："+name+"\n\n只处理这位发件人的文件通知。请确认这里显示的是发文件的大号。"
                +(changing?"\n更换绑定时将先关闭自动导入，请检查队列后重新开启。":""))
            .setNegativeButton("取消",null).setPositiveButton("确认绑定",(d,w)->{
                if(changing){RootlessInboxStore.setEnabled(this,false);NoteinAccessService.rootlessChanged();}
                boolean bound=RootlessInboxStore.bind(this,sender);
                NoteinAccessService.rootlessChanged();
                render();
                Toast.makeText(this,bound?"已绑定发件人："+sender+(changing?"。请检查队列后重新开启自动导入。":"")
                    :"未能绑定，请重新选择当前的文件通知。",Toast.LENGTH_LONG).show();
            }).show();
    }
    private void showQueue(){
        JSONArray jobs=RootlessInboxStore.jobs(this);
        List<JSONObject> recent=new ArrayList<>();
        for(int i=jobs.length()-1;i>=0&&recent.size()<30;i--){
            JSONObject job=jobs.optJSONObject(i);
            if(job!=null)recent.add(job);
        }
        if(recent.isEmpty()){
            new AlertDialog.Builder(this).setTitle("最近队列").setMessage("暂无文件任务。")
                .setPositiveButton("关闭",null).show();
            return;
        }
        String[] labels=new String[recent.size()];
        for(int i=0;i<recent.size();i++){
            JSONObject job=recent.get(i);
            labels[i]=stateLabel(job.optString("state"))+"\n"+fileLabel(job.optString("name"))+" · "+job.optString("sender");
        }
        new AlertDialog.Builder(this).setTitle("最近队列（最多 30 条）")
            .setItems(labels,(d,which)->showJob(recent.get(which)))
            .setNegativeButton("关闭",null).show();
    }
    private void showJob(JSONObject job){
        String state=job.optString("state");
        String text="文件："+fileLabel(job.optString("name"))+"\n发件人："+job.optString("sender")+"\n状态："+stateLabel(state);
        String message=job.optString("message");
        if(!message.isEmpty())text+="\n\n"+message;
        if("handed".equals(state))text+="\n\n已发起交接，请在 Notein 中核对文件及内容。";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("文件任务").setMessage(text)
            .setNegativeButton("关闭",null);
        if("needs_manual".equals(state))dialog.setPositiveButton("手动重试",(d,w)->confirmRetry(job));
        dialog.show();
    }
    private void confirmRetry(JSONObject job){
        new AlertDialog.Builder(this).setTitle("重新尝试这份文件？")
            .setMessage(fileLabel(job.optString("name"))+"\n\n请先核对 QQ 和 Notein。若文件已导入，再次交接可能产生副本。确认后会重新排队，开启自动导入并回到解锁的桌面闲置时再处理。")
            .setNegativeButton("取消",null).setPositiveButton("确认重新排队",(d,w)->{
                boolean accepted=RootlessInboxStore.retry(this,job.optString("id"));
                if(accepted)NoteinAccessService.rootlessChanged();
                render();
                Toast.makeText(this,accepted?(RootlessInboxStore.enabled(this)?"已重新排队，回到解锁的桌面闲置后处理。":"已重新排队，请开启自动导入后回到桌面。")
                    :"此任务已变化或无法重试，请重新查看队列。",Toast.LENGTH_LONG).show();
            }).show();
    }
    private static String fileLabel(String name){
        return name==null||name.trim().isEmpty()?"文件名将在 QQ 聊天中核对":name;
    }
    private static String stateLabel(String state){
        return switch(state){
            case "pending"->"等待桌面闲置后处理";
            case "working"->"正在处理";
            case "handed"->"已交给 Notein，待核对";
            case "needs_manual"->"需要人工处理";
            default->"等待核对";
        };
    }
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }
    @Override protected void onPause(){
        resumed=false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }
    @Override protected void onDestroy(){
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
