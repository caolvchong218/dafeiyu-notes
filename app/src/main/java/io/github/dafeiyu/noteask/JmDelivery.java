package io.github.dafeiyu.noteask;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.IOException;

/** Two independently acknowledged operations, one foreground workflow on an idle tablet. */
final class JmDelivery {
    private final NoteinAccessService service;
    private JmQueue.Row row;
    private JmFolder folder;
    private JmQqShare share;
    private JmCardCheck card;
    private BiliApp lookup;
    private BiliNavigator navigation;
    private JmAnswers answer;
    private android.widget.TextView banner;
    private boolean launched;
    private String key;
    private long began, idle=SystemClock.elapsedRealtime();
    private int own=-1;
    private static final String HOME="com.huawei.android.launcher", NOTE="note", QQ="qq";
    static final long DESKTOP_WAIT_MS=3000;
    private static final long PREVIEW_MS=700;
    private long launchAt;
    private boolean onDesktop;
    private boolean settling;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean watching,closed;
    private final Runnable launch=this::drive;
    boolean watching(){return watching;}
    private boolean listening;
    private final android.content.BroadcastReceiver unlock=new android.content.BroadcastReceiver(){
        @Override public void onReceive(Context c,android.content.Intent i){
            if(watching&&!busy()){onDesktop=false;schedule(100);}
        }
    };
    private void listen(boolean enable){
        if(listening==enable)return;
        if(enable){
            android.content.IntentFilter filter=new android.content.IntentFilter(android.content.Intent.ACTION_USER_PRESENT);
            filter.addAction(android.content.Intent.ACTION_SCREEN_ON);
            androidx.core.content.ContextCompat.registerReceiver(service,unlock,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        }else service.unregisterReceiver(unlock);
        listening=enable;
    }
    void wake(){if(!closed){watching=true;settling=true;schedule(0);}}
    void close(){closed=true;watching=false;listen(false);handler.removeCallbacksAndMessages(null);pause();}
    private void schedule(long delay){
        handler.removeCallbacks(launch);
        if(!closed&&watching)handler.postDelayed(launch,delay);
    }
    private void drive(){
        if(!watching||closed)return;
        if(RootlessAutomator.busy()){schedule(1100);return;}
        tick();
        if(busy()&&launched)schedule(share!=null&&answer!=null?share.nextCheckMs():lookup!=null?400:600);
    }
    private static final String PENDING="等待桌面空闲", DONE="已完成", ATTEMPT="待核对";
    private static String live="",phase="";
    JmDelivery(NoteinAccessService service){this.service=service;}
    private static SharedPreferences p(Context c){return c.getSharedPreferences("jm_delivery",0);}
    static String binding(Context c){
        String recipient=JmInbox.prefs(c).getString("recipient","");
        if(!JmInbox.enabled(c)||!recipient.matches("[1-9][0-9]{4,12}"))return "";
        return RootlessNotice.id(RootlessInboxStore.boundSender(c),JmInbox.prefs(c).getLong("since",0),recipient);
    }
    static boolean register(Context c,JmQueue.Row r){
        String bind=binding(c);
        return !bind.isEmpty()&&r.route.allowed(c)&&p(c).edit().putString(r.token,bind+r.route.key())
                .putString(r.token+NOTE,r.route.owner?PENDING:DONE).putString(r.token+QQ,PENDING).commit();
    }
    private static boolean matches(Context c,JmQueue.Row r){
        String bind=binding(c);
        return !bind.isEmpty()&&r.route.allowed(c)&&(bind+r.route.key()).equals(p(c).getString(r.token,null));
    }
    static boolean sent(Context c,JmQueue.Row r){
        return DONE.equals(state(c,r,QQ))&&(!r.route.owner||DONE.equals(state(c,r,NOTE)));
    }
    private static String state(Context c,JmQueue.Row r,String side){
        return p(c).getString(r.token+side,ATTEMPT);
    }
    private static String display(Context c,JmQueue.Row r,String side){
        return live.equals(r.token+side)?phase:state(c,r,side);
    }
    static String status(Context c,JmQueue.Row r){
        String out=(r.route.owner?"Notein · "+display(c,r,NOTE)+"\nQQ 私聊":r.route.label()+"回传")+" · "+display(c,r,QQ);
        return !matches(c,r)&&(!DONE.equals(state(c,r,NOTE))||!DONE.equals(state(c,r,QQ)))?out+"\n接收已停用或绑定已变化，请核对后手动分享":out;
    }
    static boolean retryable(String s){return !DONE.equals(s)&&!PENDING.equals(s);}
    static boolean canRetry(Context c,JmQueue.Row r){
        return matches(c,r)&&!live.startsWith(r.token)&&(r.route.owner&&retryable(state(c,r,NOTE))||retryable(state(c,r,QQ)));
    }
    static void retry(Context c,JmQueue.Row r){
        if(!canRetry(c,r))return;
        var edit=p(c).edit();
        if(retryable(state(c,r,NOTE)))edit.remove(r.token+"picked");
        for(String side:r.route.owner?new String[]{NOTE,QQ}:new String[]{QQ})
            if(retryable(state(c,r,side)))edit.putString(r.token+side,PENDING);
        edit.apply();
        NoteinAccessService.resourceReady();
    }
    boolean busy(){return row!=null||answer!=null||lookup!=null;}
    void pause(){if(busy())end("中断，请先核对",false);}
    void event(AccessibilityEvent e){
        int type=e.getEventType();
        if(!busy()&&(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED||
                type==AccessibilityEvent.TYPE_WINDOWS_CHANGED&&
                (e.getWindowChanges()&(AccessibilityEvent.WINDOWS_CHANGE_ACTIVE|AccessibilityEvent.WINDOWS_CHANGE_FOCUSED
                        |AccessibilityEvent.WINDOWS_CHANGE_ADDED|AccessibilityEvent.WINDOWS_CHANGE_REMOVED))!=0)){
            // Huawei sometimes reports only the old window closing. Check the actual active root
            // after the transition, without relying on the event's package name.
            settling=true;
            schedule(100);
        }
        if(service.getPackageName().contentEquals(e.getPackageName()==null?"":e.getPackageName()))own=e.getWindowId();
        if(type==AccessibilityEvent.TYPE_TOUCH_INTERACTION_START){
            long now=SystemClock.elapsedRealtime();
            if((share!=null&&now<=share.gestureUntil)||(folder!=null&&now<=folder.gestureUntil)
                    ||(navigation!=null&&now<=navigation.gestureUntil))return;
            idle=now;
            if(!busy()&&onDesktop)schedule(DESKTOP_WAIT_MS-PREVIEW_MS);
            if(busy())end("检测到触摸，已停下，请核对",false);
        }
    }
    private AccessibilityNodeInfo active(){
        for(AccessibilityWindowInfo w:service.getWindows())
            if(w.isActive()&&w.getId()!=own&&(w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION||
                    w.getType()==AccessibilityWindowInfo.TYPE_SYSTEM))return w.getRoot();
        return null;
    }
    private void banner(){
        banner=new android.widget.TextView(service);
        banner.setText("资源中心 · 准备交付，轻触停止");
        banner.setTextColor(android.graphics.Color.WHITE);
        banner.setBackground(Ui.bg(0xff3956d9,14,service));banner.setPadding(28,14,28,14);
        banner.setOnClickListener(v->pause());
        var lp=new android.view.WindowManager.LayoutParams(-2,-2,
                android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity=android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL;lp.y=Ui.dp(service,26);
        service.getSystemService(android.view.WindowManager.class).addView(banner,lp);
        long now=SystemClock.elapsedRealtime();
        launchAt=Math.max(idle+DESKTOP_WAIT_MS,now+160);
        schedule(launchAt-now);
    }
    void tick(){
        long now=SystemClock.elapsedRealtime();
        if(!JmInbox.enabled(service)&&BiliApp.peek()==null){
            pause();watching=false;listen(false);NoteinAccessService.refreshEvents();return;
        }
        boolean locked=!service.getSystemService(PowerManager.class).isInteractive()||
                service.getSystemService(KeyguardManager.class).isKeyguardLocked();
        if(busy()&&locked){
            idle=now;onDesktop=false;pause();return;
        }
        try{
            if(!busy()){
                JmQueue.Row task=null;String side=null;
                for(JmQueue.Row r:JmQueue.rows(service)){
                    if(!r.remote||!JmQueue.READY.equals(r.state)||!matches(service,r))continue;
                    boolean note=r.route.owner&&PENDING.equals(state(service,r,NOTE)), qq=PENDING.equals(state(service,r,QQ));
                    if(note||qq){task=r;side=note?NOTE:QQ;}
                }
                JmAnswers reply=JmAnswers.peek(service);
                BiliApp request=BiliApp.peek();
                boolean waitingForText=task==null&&reply==null&&request==null;
                if(waitingForText&&!JmAnswers.preparingQuestion()){watching=false;listen(false);onDesktop=false;NoteinAccessService.refreshEvents();return;}
                listen(true);
                if(locked){idle=now;onDesktop=false;return;}
                AccessibilityNodeInfo root=active();
                if(root==null||!HOME.contentEquals(String.valueOf(root.getPackageName()))){
                    idle=now;onDesktop=false;
                    if(settling){settling=false;schedule(550);}
                    return;
                }
                settling=false;
                if(!onDesktop){onDesktop=true;idle=now;}
                // Count only observed, unlocked desktop time while the group request is running.
                // No timed polling here; completion, screen or touch events wake the coordinator.
                if(waitingForText)return;
                if(now-idle<DESKTOP_WAIT_MS-PREVIEW_MS){schedule(idle+DESKTOP_WAIT_MS-PREVIEW_MS-now);return;}
                if(request!=null){
                    lookup=request;began=now;phase="准备查询 B 站";
                    BubbleService.external(true);launched=false;banner();
                    navigation=new BiliNavigator(service,lookup.query,lookup.page,lookup.exact);
                    return;
                }else if(reply!=null){
                    answer=reply;JmAnswers.claim(reply);began=now;phase="准备回复";
                    BubbleService.external(true);launched=false;banner();
                    if(reply.open!=null){
                        card=new JmCardCheck(service,reply.open,reply.route.owner?RootlessInboxStore.boundSender(service):reply.route.title,
                                reply.text,reply.route.group);phase="正在核对 B 站卡片";
                    }else if(!reply.route.owner)share=JmQqShare.forRoute(service,null,reply.text,reply.route);
                    else share=JmQqShare.forText(service,reply.text,RootlessInboxStore.boundSender(service),
                            JmInbox.prefs(service).getString("recipient",""));
                    return;
                }
                if(!p(service).edit().putString(task.token+side,ATTEMPT).commit())return;
                row=task;key=task.token+side;live=key;began=now;phase="正在准备";
                BubbleService.external(true);
                launched=false;banner();
                if(NOTE.equals(side)&&row.route.owner){folder=new JmFolder(service,row);}
                else if(!row.route.owner)share=JmQqShare.forRoute(service,row,null,row.route);
                else{
                    share=new JmQqShare(service,row,RootlessInboxStore.boundSender(service),
                            JmInbox.prefs(service).getString("recipient",""));
                }
                return;
            }
            if(lookup!=null?!lookup.live():answer==null?!matches(service,row):!answer.valid(service)){pause();return;}
            if(!launched){
                if(now<launchAt){schedule(launchAt-now);return;}
                var front=active();
                if(front==null||!HOME.contentEquals(String.valueOf(front.getPackageName()))){pause();return;}
                JmInbox.prefs(service).edit().putLong("lastIdleMs",now-idle).apply();
                if(navigation!=null)navigation.start();else if(card!=null)card.start();else if(folder!=null)folder.start();else share.start();
                launched=true;began=now;return;
            }
            if(now-began>105000){end("超时 · "+phase+"，请核对",false);return;}
            if(now-began<(navigation!=null?450:share!=null&&answer!=null?500:1300))return;
            AccessibilityNodeInfo root=active();
            if(navigation!=null){
                BiliSearch.Page found=navigation.tick(root);
                phase=navigation.phase();
                String display="资源中心 · "+phase+" · 点此停止";
                if(!display.contentEquals(banner.getText()))banner.setText(display);
                if(found!=null){
                    lookup.complete(found);
                    end("已核对 "+found.hits.size()+" 个视频",true);
                }
                return;
            }
            if(card!=null){
                String found=card.tick(root);
                if(found!=null){
                    JmRoute route=answer.route;
                    end("已识别 B 站卡片",true);
                    JmAnswers.submit(service,found,route);
                }
                return;
            }
            if(root==null)return;
            String pkg=String.valueOf(root.getPackageName());
            if(pkg.equals(HOME)&&now-began<3800)return;
            boolean expected=folder!=null?(pkg.equals(NoteinLink.NOTEIN)||pkg.equals("com.android.documentsui")):
                    (pkg.equals(RootlessNotice.QQ)||pkg.equals("com.huawei.android.internal.app")||pkg.equals("android"));
            if(!expected){end("已离开目标界面，请核对",false);return;}
            boolean done=folder!=null?folder.tick(root):share.tick(root);
            phase=folder!=null?folder.phase():share.phase();
            String display="资源中心 · "+phase+" · 点此停止";
            if(!display.contentEquals(banner.getText()))banner.setText(display);
            if(done)end(DONE,true);
        }catch(IOException ex){
            boolean returnOnError=false;
            if(navigation!=null||card!=null){
                var window=active();
                returnOnError=window!=null&&(navigation!=null?"tv.danmaku.bili":RootlessNotice.QQ)
                        .equals(String.valueOf(window.getPackageName()));
            }
            BiliApp origin=lookup;
            end(ex.getMessage()==null?"操作未确认":ex.getMessage(),false);
            if(returnOnError){
                if(origin!=null&&origin.manual)origin.restore();
                else service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            }
        }
        catch(RuntimeException ex){end("界面操作中断 · "+phase,false);}
    }
    private void end(String message,boolean success){
        if(!busy())return;
        handler.removeCallbacks(launch);
        onDesktop=false;
        BiliApp current=lookup;
        if(current!=null){
            if(!success)current.fail(message);
            if(!current.manual)JmAnswers.report(service,message);
        }else if(answer!=null){
            boolean more=success&&card==null&&answer.continueAfterReceipt(service);
            JmAnswers.report(service,more?"已发送部分结果，等待回传下一条":success&&card==null?"QQ 已确认回复":message);
        }
        else p(service).edit().putString(key,message).commit();
        if(folder!=null)JmDocuments.clear(service);
        if(banner!=null&&banner.isAttachedToWindow())service.getSystemService(android.view.WindowManager.class).removeView(banner);
        banner=null;
        row=null;answer=null;folder=null;share=null;card=null;lookup=null;navigation=null;live="";idle=SystemClock.elapsedRealtime();
        BubbleService.external(false);
        if(success&&current!=null&&current.manual)current.restore();
        else if(success)service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        schedule(480);
    }
}
