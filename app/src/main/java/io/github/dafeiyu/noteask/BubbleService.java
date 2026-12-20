package io.github.dafeiyu.noteask;

import android.app.*;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.*;
import android.widget.ImageView;

public final class BubbleService extends Service {
    private static java.lang.ref.WeakReference<BubbleService> active = new java.lang.ref.WeakReference<>(null);
    private static final DocumentFollow documentFollow = new DocumentFollow();
    private OverlayChat panel;
    static boolean running(){return active.get()!=null;}
    static String foregroundApp(){BubbleService s=active.get();return s==null?"":s.foreground;}
    static void closePanel(){BubbleService s=active.get();if(s!=null&&s.panel!=null)s.panel.close();}
    static void ensure(android.content.Context c){ensure(c,false);}
    static void ensure(android.content.Context c,boolean explicitStart){if(BackgroundControl.enabled(c)&&(explicitStart||!running())&&new Config(c).p.getBoolean("assistantEnabled",true)&&Settings.canDrawOverlays(c))try{c.startForegroundService(new Intent(c,BubbleService.class));}catch(RuntimeException ignored){}}
    static void open(android.content.Context c){if(BackgroundControl.enabled(c)&&Settings.canDrawOverlays(c))c.startForegroundService(new Intent(c,BubbleService.class).setAction("open"));}
    static void openSide(android.content.Context c){if(BackgroundControl.enabled(c)&&Settings.canDrawOverlays(c))c.startForegroundService(new Intent(c,BubbleService.class).setAction("side"));}
    static void external(boolean value){BubbleService s=active.get();if(s!=null&&s.panel!=null)s.panel.external(value);}
    static void documentChanged(android.content.Context c,String title){
        if(!BackgroundControl.enabled(c))return;
        boolean follow=documentFollow.shouldFollow(title);
        BubbleService s=active.get();if(s!=null){s.foreground=NoteinLink.NOTEIN;if(follow&&s.panel!=null)s.panel.switchDocument(title);s.refreshVisibility();}
        if(follow)Session.selectDocument(c,title);ensure(c);
    }
    static void selectConversation(android.content.Context c,String title,String noteinBeforePicker){
        String current=NoteinAccessService.currentTitle();
        if(current==null)current=noteinBeforePicker;
        if(title.equals(current))documentFollow.resume();else documentFollow.hold(current);
        BubbleService s=active.get();if(s!=null&&s.panel!=null)s.panel.switchDocument(title);
        Session.selectDocument(c,title);
    }
    static boolean followCurrentDocument(android.content.Context c){
        // Modal dismissal can hide Notein's root beyond the next UI frame.
        // Resume now; the accessibility observer completes the switch when it returns.
        documentFollow.resume();
        String title=NoteinAccessService.currentTitle();
        if(title!=null)documentChanged(c,title);
        return title!=null||NoteinAccessService.connected();
    }
    static void setChatVisible(boolean visible) { BubbleService service=active.get();if(service!=null){service.chatVisible=visible;service.refreshVisibility();} }
    private WindowManager manager;
    private ImageView bubble;
    private boolean chatVisible;
    private boolean capturing;
    static void setCapturing(boolean capturing){BubbleService service=active.get();if(service!=null){service.capturing=capturing;if(service.panel!=null)service.panel.captureHidden(capturing);service.refreshVisibility();}}
    private String foreground="";
    private long scannedUntil;
    private final android.os.Handler monitor=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable watch=new Runnable(){@Override public void run(){pollForeground();monitor.postDelayed(this,900);}};
    @Override public void onCreate() {
        super.onCreate();
        active = new java.lang.ref.WeakReference<>(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("floating","大肥鱼伴读 浮动按钮",NotificationManager.IMPORTANCE_LOW));
        Intent close = new Intent(this,BackgroundActionReceiver.class).setAction("pause");
        PendingIntent closePi = PendingIntent.getBroadcast(this,2,close,PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this,1,new Intent(this,BackgroundControlActivity.class),PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this,"floating").setContentTitle("大肥鱼伴读 · 阅读助手已开启")
            .setContentText("点此管理悬浮助手与文档跟随").setSmallIcon(R.drawable.ic_noteask).setContentIntent(open)
            .setOngoing(true).addAction(new Notification.Action.Builder(null,"暂停阅读助手",closePi).build()).build();
        foregroundNotice(n);
        if (!BackgroundControl.enabled(this)||!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        ProfileIntake.start(this);
        manager = getSystemService(WindowManager.class);
        bubble = new ImageView(this);bubble.setImageResource(R.drawable.ic_deepseek_whale);
        bubble.setScaleType(ImageView.ScaleType.FIT_CENTER);int pad=Ui.dp(this,8);bubble.setPadding(pad,pad,pad,pad);
        bubble.setBackground(Ui.bg(Color.WHITE,28,this));bubble.setClipToOutline(true); bubble.setElevation(Ui.dp(this,8)); bubble.setContentDescription("打开大肥鱼伴读，拖动可移动");
        int size = Ui.dp(this,56);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        android.graphics.Point bounds = screenSize();
        params.x = Math.max(0,Math.min(getSharedPreferences("bubble",0).getInt("x",bounds.x-size-Ui.dp(this,20)),bounds.x-size));
        params.y = Math.max(0,Math.min(getSharedPreferences("bubble",0).getInt("y",Ui.dp(this,160)),bounds.y-size));
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float startX,startY; int x,y; boolean dragged;
            @Override public boolean onTouch(View v,MotionEvent e) {
                switch(e.getAction()) {
                    case MotionEvent.ACTION_DOWN: startX=e.getRawX(); startY=e.getRawY(); x=params.x; y=params.y; dragged=false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx=e.getRawX()-startX,dy=e.getRawY()-startY;
                        if(Math.abs(dx)+Math.abs(dy)>Ui.dp(BubbleService.this,6)) dragged=true;
                        if(dragged) {
                            var rect=screenSize();
                            params.x=Math.max(0,Math.min(rect.x-size,x+(int)dx)); params.y=Math.max(0,Math.min(rect.y-size,y+(int)dy)); manager.updateViewLayout(bubble,params);
                        } return true;
                    case MotionEvent.ACTION_UP:
                        if(!dragged) v.performClick();
                        else getSharedPreferences("bubble",0).edit().putInt("x",params.x).putInt("y",params.y).apply();
                        return true;
                    default: return false;
                }
            }
        });
        bubble.setOnClickListener(v -> {String title=NoteinAccessService.currentTitle();if(title!=null)documentChanged(this,title);showPanel();});
        bubble.setVisibility(View.GONE);
        try { manager.addView(bubble,params);monitor.post(watch); } catch (RuntimeException e) { stopSelf(); }
    }
    // Both assistant manifests declare specialUse. The standalone notebook shares source
    // with them but does not register this service or start a foreground process.
    @android.annotation.SuppressLint("ForegroundServiceType")
    private void foregroundNotice(Notification n){
        if(BuildConfig.NOTES_EDITION)throw new IllegalStateException("独立笔记不启动悬浮服务");
        if(Build.VERSION.SDK_INT>=34)startForeground(1,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1,n);
    }
    private void pollForeground(){
        if(!getSystemService(android.os.PowerManager.class).isInteractive()){refreshVisibility();return;}
        if(new Config(this).p.getBoolean("linkNotein",true)&&NoteinLink.permitted(this)){
            long now=System.currentTimeMillis(),start=scannedUntil==0?now-60000:scannedUntil-1000;
            try{
                android.app.usage.UsageEvents events=getSystemService(android.app.usage.UsageStatsManager.class).queryEvents(start,now);
                if(events!=null){android.app.usage.UsageEvents.Event event=new android.app.usage.UsageEvents.Event();
                    while(events.hasNextEvent()){events.getNextEvent(event);if(event.getEventType()==android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND)foreground=event.getPackageName();}
                }scannedUntil=now;
            }catch(RuntimeException ignored){foreground="";}
        }
        refreshVisibility();
    }
    private void refreshVisibility(){
        if(bubble==null)return;
        if(panel!=null)panel.documentLinkState(NoteinAccessService.connected());
        boolean unlocked=getSystemService(android.os.PowerManager.class).isInteractive()&&!getSystemService(KeyguardManager.class).isKeyguardLocked();
        if(panel!=null&&!capturing)panel.screenLocked(!unlocked);
        boolean show=!capturing&&NoteinLink.shouldShow(new Config(this).p.getBoolean("linkNotein",true),NoteinLink.permitted(this),foreground,chatVisible,unlocked);
        bubble.setVisibility(show?View.VISIBLE:View.GONE);
    }
    private android.graphics.Point screenSize(){android.graphics.Point p=new android.graphics.Point();manager.getDefaultDisplay().getSize(p);return p;}
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&"stop".equals(intent.getAction())){BackgroundControl.pause(this);stopSelf();return START_NOT_STICKY;}
        if(!BackgroundControl.enabled(this)){stopSelf();return START_NOT_STICKY;}
        ProfileIntake.start(this);
        if(intent!=null&&"open".equals(intent.getAction()))showPanel();
        if(intent!=null&&"side".equals(intent.getAction())){showPanel();panel.dock();}
        return START_STICKY;
    }
    private void showPanel(){
        if(panel==null)panel=new OverlayChat(this,()->{chatVisible=false;refreshVisibility();});
        chatVisible=true;panel.show();refreshVisibility();
    }
    @Override public void onTaskRemoved(Intent intent){if(BackgroundControl.enabled(this)&&new Config(this).p.getBoolean("assistantEnabled",true))RecoveryReceiver.schedule(this);super.onTaskRemoved(intent);}
    @Override public void onDestroy() {
        monitor.removeCallbacksAndMessages(null);if(panel!=null)panel.destroy();
        if(active.get()==this){active.clear();if(!NoteinAccessService.connected())ProfileIntake.stop();}
        if(bubble!=null&&bubble.isAttachedToWindow())manager.removeView(bubble);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
