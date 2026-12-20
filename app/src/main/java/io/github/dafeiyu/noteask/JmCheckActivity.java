package io.github.dafeiyu.noteask;

import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/** Use the same public configuration request as the downloader. Site homepages are independent. */
public final class JmCheckActivity extends AppCompatActivity {
    private static final int TIMEOUT=15_000, WARN=0xff96521a;
    private static final String[] DATA=JmSource.Catalog.routes();
    private static final String[][] SITES=sites();
    private static String[][] sites(){
        String[][] others={{"JM 网页","18comic.vip"},{"绅士漫画","www.wnacg.com"},
            {"nhentai","nhentai.net"},{"E-Hentai","e-hentai.org"}};
        String[][] all=new String[DATA.length+others.length][2];
        for(int i=0;i<DATA.length;i++)all[i]=new String[]{"JM 数据线路 "+(i+1),DATA[i]};
        System.arraycopy(others,0,all,DATA.length,others.length);return all;
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService workers=Executors.newFixedThreadPool(SITES.length);
    private final ExecutorService closer=Executors.newSingleThreadExecutor();
    private final List<Check> checks=new ArrayList<>();
    private final TextView[] outcomes=new TextView[SITES.length];
    private TextView network,summary;
    private MaterialButton start;
    private int completed,available,checkedRoutes;
    private Network initial;
    private String initialLabel;
    private boolean changed;

    @Override protected void onCreate(Bundle saved){
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(saved);Palette.window(this);
        BackgroundControl.hideOwnCards(this);
        LinearLayout page=Ui.column(this);
        page.setBackgroundColor(FishTheme.base(this));
        LinearLayout header=Ui.row(this);
        header.setBackgroundColor(FishTheme.surface(this));
        header.setPadding(dp(10),dp(7),dp(16),dp(7));
        TextView back=Palette.label(this,"‹",30);
        back.setGravity(Gravity.CENTER);back.setContentDescription("返回");
        back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        header.addView(title("网络检测",21));page.addView(header);
        FrameLayout stage=new FrameLayout(this);
        page.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(this);
        stage.addView(scroll,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER_HORIZONTAL));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(dp(708),r-l);
            if(width>0&&scroll.getLayoutParams().width!=width){
                scroll.getLayoutParams().width=width;scroll.requestLayout();
            }
        });
        LinearLayout body=Ui.column(this);
        body.setPadding(dp(18),dp(18),dp(18),dp(30));scroll.addView(body);
        LinearLayout top=card(body);
        top.addView(title("平板当前网络",17));
        network=detail(top,"");
        detail(top,"检测下载线路的配置接口，网页连接单独显示。");
        start=Ui.button(this,"开始检测",v->runChecks());
        start.setMinHeight(dp(52));top.addView(start,new LinearLayout.LayoutParams(-1,-2));
        summary=detail(top,"未开始");
        summary.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        for(int i=0;i<SITES.length;i++){
            if(i==DATA.length){body.addView(title("网页连接",16));Ui.gap(body,10);}
            LinearLayout site=card(body);
            LinearLayout name=Ui.row(this);
            name.addView(title(SITES[i][0],16),new LinearLayout.LayoutParams(0,-2,1));
            detail(name,SITES[i][1]);site.addView(name);
            outcomes[i]=detail(site,"等待检测");
        }
        setContentView(page);
    }

    @Override protected void onResume(){
        super.onResume();
        if(checks.isEmpty())network.setText(describe(activeNetwork()));
        else checkNetwork();
    }
    private Network activeNetwork(){
        try{return getSystemService(ConnectivityManager.class).getActiveNetwork();}
        catch(RuntimeException unavailable){return null;}
    }
    private String describe(Network n){
        try{
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);
            String via=cm.getDefaultProxy()!=null?"已配置系统代理":"未报告系统代理";
            if(caps==null)return "未能识别默认网络或 VPN 状态 · "+via;
            String kind=caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?"移动数据":
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"以太网":"系统默认网络";
            boolean vpn=caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
            return kind+(vpn?" · 当前网络使用 VPN":" · 未报告 VPN")+" · "+via;
        }catch(RuntimeException unavailable){return "无法确认网络、VPN 和代理状态";}
    }
    private void checkNetwork(){
        Network now=activeNetwork();
        if(!Objects.equals(initial,now)||!initialLabel.equals(describe(now)))changed=true;
        if(changed)network.setText("开始时使用 "+initialLabel+"。网络已变化，建议重新检测。");
    }
    private void runChecks(){
        if(!start.isEnabled())return;
        start.setEnabled(false);start.setText("检测中…");
        changed=false;completed=available=checkedRoutes=0;checks.clear();
        initial=activeNetwork();initialLabel=describe(initial);network.setText(initialLabel);
        summary.setText("已完成 0 / "+SITES.length);
        for(int i=0;i<SITES.length;i++){
            outcomes[i].setTextColor(Palette.tone(this,Palette.SOFT));outcomes[i].setText("正在请求…");
            Check check=new Check(this,i);
            checks.add(check);
            check.future=workers.submit(check);
            main.postDelayed(check.deadline,TIMEOUT);
        }
    }
    private void record(Check check,String value,int color){
        if(isDestroyed()||isFinishing()||checks.get(check.index)!=check)return;
        main.removeCallbacks(check.deadline);
        TextView row=outcomes[check.index];row.setText(value);row.setTextColor(Palette.tone(this,color));
        checkNetwork();
        completed++;
        if(check.index<DATA.length){checkedRoutes++;if(check.validSettings&&color!=WARN)available++;}
        String head="JM 数据线路 "+available+" / "+DATA.length+" 可用";
        if(checkedRoutes<DATA.length)head="正在检测 JM 数据线路 "+checkedRoutes+" / "+DATA.length;
        else if(available==0)head="JM 数据线路暂未连通";
        summary.setText(head+(completed<SITES.length?"    ·    已完成 "+completed+" / "+SITES.length:""));
        if(completed==SITES.length){start.setText("重新检测");start.setEnabled(true);}
    }
    private static String meaning(int code){
        if(code==200)return "首页返回成功";
        if(code>=200&&code<300)return "已收到成功响应";
        if(code>=300&&code<400)return "返回重定向，未跟随";
        if(code==401)return "需要认证";
        if(code==403)return "本次请求被拒绝";
        if(code==404)return "未找到首页路径";
        if(code==405)return "不允许 HEAD 请求";
        if(code==429)return "请求频率受限";
        if(code>=500&&code<600)return "服务器或网关错误";
        return "已收到 HTTP 响应";
    }
    private static final class Check implements Runnable {
        final WeakReference<JmCheckActivity> owner;
        final int index;
        final long began=SystemClock.elapsedRealtime();
        final AtomicBoolean finished=new AtomicBoolean();
        volatile HttpsURLConnection connection;
        volatile boolean validSettings;
        Future<?> future;
        final Runnable deadline=()->{
            JmCheckActivity activity=ownerOrNull();
            if(activity!=null&&finished.compareAndSet(false,true)){
                cancel(activity.closer);
                activity.record(this,"超过 15 秒，已超时",WARN);
            }
        };
        Check(JmCheckActivity owner,int index){this.owner=new WeakReference<>(owner);this.index=index;}
        private JmCheckActivity ownerOrNull(){return owner.get();}
        void cancel(ExecutorService closer){
            finished.set(true);
            if(future!=null)future.cancel(true);
            HttpsURLConnection live=connection;
            if(live!=null)closer.execute(live::disconnect);
        }
        @Override public void run(){
            HttpsURLConnection c=null;
            try{
                if(index<DATA.length){
                    if(finished.get())return;
                    validSettings=JmSource.Catalog.checkSettings(index);
                    result(validSettings?"配置接口正常":"已连接，图片线路未识别",validSettings?0xff14694f:WARN);return;
                }
                c=(HttpsURLConnection)new URL("https://"+SITES[index][1]+"/").openConnection();
                connection=c;
                if(finished.get())return;
                c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setAllowUserInteraction(false);
                c.setRequestMethod("HEAD");c.setConnectTimeout(TIMEOUT);c.setReadTimeout(TIMEOUT);
                c.setRequestProperty("Connection","close");
                int code=c.getResponseCode();
                if(code<100){result("未收到有效的 HTTP 状态码",WARN);return;}
                result("HTTP "+code+" · "+meaning(code)+(c.usingProxy()?" · 经代理":""),
                    code>=200&&code<300?0xff14694f:WARN);
            }catch(UnknownHostException dns){result("域名解析失败",WARN);}
            catch(SocketTimeoutException timeout){result("连接或响应超时",WARN);}
            catch(SSLException tls){result("TLS 连接或证书验证失败",WARN);}
            catch(NoRouteToHostException route){result("找不到可用网络路径",WARN);}
            catch(ConnectException refused){result("未能建立连接",WARN);}
            catch(IOException|RuntimeException failed){result("未收到可用的 HTTPS 响应",WARN);}
            finally{connection=null;if(c!=null)c.disconnect();}
        }
        private void result(String label,int color){
            long elapsed=SystemClock.elapsedRealtime()-began;
            if(!finished.compareAndSet(false,true))return;
            new Handler(Looper.getMainLooper()).post(()->{
                JmCheckActivity activity=owner.get();
                if(activity!=null)activity.record(this,elapsed>=TIMEOUT?"超过 15 秒，已超时":
                    label+" · "+elapsed+" ms",elapsed>=TIMEOUT?WARN:color);
            });
        }
    }
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        for(Check check:checks)check.cancel(closer);
        workers.shutdownNow();closer.shutdown();super.onDestroy();
    }
    private LinearLayout card(LinearLayout parent){
        LinearLayout item=Ui.column(this);item.setPadding(dp(16),dp(10),dp(16),dp(10));
        item.setBackground(Ui.bg(FishTheme.surface(this),16,this));parent.addView(item);Ui.gap(parent,12);
        return item;
    }
    private TextView title(String text,int size){
        TextView t=Palette.label(this,text,size);t.setTypeface(null,Typeface.BOLD);return t;
    }
    private TextView detail(LinearLayout parent,String text){
        TextView t=Palette.label(this,text,14);t.setTextColor(Palette.tone(this,Palette.SOFT));
        t.setLineSpacing(dp(2),1);parent.addView(t);return t;
    }
    private int dp(int value){return Ui.dp(this,value);}
}
