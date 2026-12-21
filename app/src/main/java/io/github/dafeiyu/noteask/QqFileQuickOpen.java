package io.github.dafeiyu.noteask;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

/**
 * User-operated handoff for the tablet's QQ preview. No chat notifications, directory
 * scanning, image capture, account automation or storage permission is needed.
 * This Huawei build opens the original PDF in HwPreview via the local application
 * branch of QQ's print menu. We never choose a printer, submit a job or tap a contact.
 */
final class QqFileQuickOpen {
    static final String QQ="com.tencent.mobileqq", HUAWEI="com.huawei.hwpreview",
        SHARE="com.huawei.android.internal.app", SETTING="qq_file_button";
    private static final int IDLE=0,MENU=1,LOCAL=2,PREVIEW=3,CHOOSER=4,APPS=5,RETURN=6;
    private final NoteinAccessService service;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private TextView chip;
    private String selected="";
    private int stage=IDLE,scrolls,frame,age,version=-1;
    private long end,armUntil,lastCycle,menuUntil;
    private final Runnable tick=this::advance;
    private boolean active;
    private AccessibilityNodeInfo otherAction;
    private int menuWindow=-1;
    private long previewUntil;
    private int attempts;
    private final Runnable checkPopup=new Runnable(){
        @Override public void run(){
            if(stage!=IDLE||!active||selected.isEmpty()||attempts--<=0)return;
            try{
                var root=service.getRootInActiveWindow();
                if(root!=null&&QQ.equals(str(root.getPackageName()))&&name(root).isEmpty()
                        &&rememberMenu(root,root.getWindowId(),SystemClock.uptimeMillis()))return;
            }catch(RuntimeException ignored){}
            main.postDelayed(this,64);
        }
    };
    private void observePopup(){
        main.removeCallbacks(checkPopup);attempts=6;main.postDelayed(checkPopup,30);
    }
    private boolean rememberMenu(AccessibilityNodeInfo root,int id,long now){
        if(selected.isEmpty())return false;
        var other=exact(root,"其他应用打开");
        if(other==null||exact(root,"保存到手机")==null)return false;
        menuUntil=now+2000;menuWindow=id;otherAction=null;
        for(var item=other;item!=null;item=item.getParent()){
            if(item.isClickable()&&item.isEnabled()){otherAction=item;break;}
        }
        hide();return true;
    }
    boolean trackingPreview(){return active;}
    private void track(boolean value){
        if(active==value)return;
        active=value;
        if(!active){otherAction=null;menuWindow=-1;previewUntil=menuUntil=armUntil=0;main.removeCallbacks(checkPopup);}
        NoteinAccessService.refreshEvents();
    }
    private static final String TAG="WhaleShare";
    QqFileQuickOpen(NoteinAccessService s){service=s;wm=s.getSystemService(WindowManager.class);}
    static boolean enabled(Context c){
        return !BuildConfig.PHONE_EDITION&&BackgroundControl.enabled(c)
            &&new Config(c).p.getBoolean(SETTING,!BuildConfig.NOTES_EDITION&&"HUAWEI".equalsIgnoreCase(android.os.Build.MANUFACTURER));
    }
    private static String str(CharSequence s){return s==null?"":s.toString();}
    private static String clean(CharSequence s){return str(s).replaceAll("\\s+","").replace("\u200b","");}
    private static boolean isPdf(String s){
        return s.length()>4&&s.length()<=255&&s.toLowerCase(Locale.ROOT).endsWith(".pdf")&&!s.contains("/");
    }
    static boolean supported(Context c){
        try{
            return "HUAWEI".equalsIgnoreCase(android.os.Build.MANUFACTURER)
                &&c.getPackageManager().getPackageInfo(QQ,0).getLongVersionCode()==17260;
        }catch(Exception ex){return false;}
    }
    private boolean platform(){
        if(version<0)version=supported(service)?1:0;
        return version==1;
    }
    private static AccessibilityNodeInfo view(AccessibilityNodeInfo root,String id){
        if(root==null)return null;
        for(var n:root.findAccessibilityNodeInfosByViewId(QQ+":id/"+id))
            if(n.isVisibleToUser())return n;
        return null;
    }
    private static AccessibilityNodeInfo exact(AccessibilityNodeInfo root,String label){
        if(root==null)return null;
        String needle=label.contains("其他应用")?"其他应用":label;
        for(var n:root.findAccessibilityNodeInfosByText(needle)){
            if(n.isVisibleToUser()&&(clean(n.getText()).equals(label)||clean(n.getContentDescription()).equals(label)))return n;
        }
        return null;
    }
    private static String name(AccessibilityNodeInfo r){
        if(r==null||!QQ.contentEquals(str(r.getPackageName())))return "";
        var f=view(r,"ivTitleName");
        return f==null?"":str(f.getText()).trim();
    }
    private boolean open(AccessibilityNodeInfo n){
        if(n==null||!n.isVisibleToUser())return false;
        Rect b=new Rect();n.getBoundsInScreen(b);
        if(b.isEmpty())return false;
        for(AccessibilityNodeInfo p=n;p!=null;p=p.getParent()){
            if(p.isClickable()&&p.isEnabled()){
                Rect owner=new Rect();p.getBoundsInScreen(owner);
                if(owner.height()>Ui.dp(service,160))break;
                if(p.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                break;
            }
        }
        return gesture(b.centerX(),b.centerY(),b.centerX(),b.centerY(),38);
    }
    private boolean gesture(float x,float y,float x2,float y2,long ms){
        Path p=new Path();p.moveTo(x,y);if(x!=x2||y!=y2)p.lineTo(x2,y2);
        return service.dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,ms)).build(),null,null);
    }
    private void schedule(long wait){main.removeCallbacks(tick);main.postDelayed(tick,wait);}
    private void state(int to,long wait){
        stage=to;frame=0;age=0;
        android.util.Log.i(TAG,"local handoff "+to);
        schedule(wait);
    }
    private void hide(){
        if(chip!=null){try{wm.removeViewImmediate(chip);}catch(RuntimeException ignored){}chip=null;}
    }
    void close(){
        main.removeCallbacksAndMessages(null);track(false);stage=IDLE;selected="";armUntil=0;menuUntil=0;hide();
    }
    private void stop(){
        close();Toast.makeText(service,"文件交接已停止，可从系统分享里选大肥鱼笔记",Toast.LENGTH_SHORT).show();
    }
    private void appear(AccessibilityNodeInfo r, String title){
        if(!isPdf(title)||view(r,"ivTitleBtnRightImage")==null){hide();return;}
        if(chip!=null&&selected.equals(title))return;
        hide();
        Rect menu=new Rect();view(r,"ivTitleBtnRightImage").getBoundsInScreen(menu);
        if(menu.isEmpty())return;
        selected=title;
        TextView button=Ui.label(service,"导入笔记",13);
        button.setGravity(Gravity.CENTER);
        int padding=Ui.dp(service,13);button.setPadding(padding,0,padding,0);
        button.setTextColor(0xff235bd6);button.setBackground(Ui.bg(0xffeaf1ff,20,service));
        button.setContentDescription("导入笔记");
        int h=Ui.dp(service,34);
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(-2,h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.END;p.x=Ui.dp(service,58);p.y=Math.max(0,menu.centerY()-h/2);
        button.setOnClickListener(v->begin());
        try{wm.addView(button,p);chip=button;}catch(RuntimeException ignored){}
    }
    private void begin(){
        if(stage!=IDLE||!enabled(service)||!platform())return;
        var root=service.getRootInActiveWindow();
        if(!isPdf(selected)||!selected.equals(name(root))){close();return;}
        hide();armUntil=0;end=SystemClock.uptimeMillis()+14_000;scrolls=0;
        if(open(view(root,"ivTitleBtnRightImage")))state(MENU,210);else stop();
    }
    void event(AccessibilityEvent e){
        String pkg=str(e.getPackageName());
        if(!QQ.equals(pkg))return;
        String cls=str(e.getClassName());int type=e.getEventType();
        if(stage!=IDLE)return;
        if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED&&cls.endsWith("FileBrowserActivityV2")){
            track(true);schedule(165);
        }
        if(!active)return;
        if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED&&!selected.isEmpty()
                &&!cls.endsWith("ForwardRecentActivity"))observePopup();
        if(type==AccessibilityEvent.TYPE_VIEW_CLICKED&&isPdf(selected)){
            boolean known=SystemClock.uptimeMillis()<menuUntil&&e.getWindowId()==menuWindow;
            boolean other="其他应用打开".equals(clean(e.getContentDescription()));
            for(CharSequence t:e.getText())if("其他应用打开".equals(clean(t)))other=true;
            if(!other)try{
                var item=e.getSource();
                if(item!=null&&(known&&item.equals(otherAction)||item.getChildCount()<=3&&exact(item,"其他应用打开")!=null))other=true;
            }catch(RuntimeException ignored){}
            if(other&&(known||SystemClock.uptimeMillis()<previewUntil)){
                main.removeCallbacks(checkPopup);armUntil=SystemClock.uptimeMillis()+2600;schedule(330);
            }else{
                armUntil=0;
                if(!known)observePopup();
            }
        }
        // Only handle the failed local VIEW redirect, never a normal QQ share.
        if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED&&cls.endsWith("ForwardRecentActivity")
                &&SystemClock.uptimeMillis()<armUntil&&isPdf(selected)&&platform()){
            armUntil=0;hide();scrolls=0;end=SystemClock.uptimeMillis()+15_000;state(RETURN,180);
        }
    }
    void observe(){
        if(stage!=IDLE||!enabled(service)||!platform())return;
        long now=SystemClock.uptimeMillis();
        if(now-lastCycle<420)return;lastCycle=now;
        try{
            for(var win:service.getWindows()){
                if(!win.isActive()||win.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
                String title=str(win.getTitle());
                if(!title.equals("QQ")&&!title.contains("QQ分身")&&!title.contains("文件预览")&&!(title.isEmpty()&&active))continue;
                var root=win.getRoot();
                if(root==null||!QQ.equals(str(root.getPackageName())))continue;
                String file=name(root);
                if(isPdf(file)){track(true);previewUntil=now+1450;appear(root,file);return;}
                if(active&&rememberMenu(root,win.getId(),now))return;
                if(now<armUntil){
                    hide();
                    if(exact(root,"选择好友")!=null&&exact(root,"发送给")!=null&&exact(root,"选择群聊")!=null){
                        armUntil=0;scrolls=0;end=now+15_000;state(RETURN,100);
                    }else schedule(425);
                    return;
                }
            }
        }catch(RuntimeException ignored){}
        if(now>=armUntil&&now>=menuUntil&&now>=previewUntil){hide();selected="";track(false);}
        else hide();
    }
    private boolean swipeApps(AccessibilityNodeInfo root){
        Rect row=new Rect();
        for(var n:root.findAccessibilityNodeInfosByViewId(SHARE+":id/text1")){
            Rect b=new Rect();if(!n.isVisibleToUser())continue;
            n.getBoundsInScreen(b);if(!b.isEmpty())row.union(b);
        }
        if(row.width()<Ui.dp(service,140)){
            // OEM variants sometimes use the platform's resource namespace.
            for(var n:root.findAccessibilityNodeInfosByViewId("android:id/text1")){
                if(!n.isVisibleToUser())continue;
                Rect b=new Rect();n.getBoundsInScreen(b);if(!b.isEmpty())row.union(b);
            }
        }
        if(row.width()<Ui.dp(service,140))return false;
        float y=row.centerY()-Ui.dp(service,26);
        return gesture(row.right-Ui.dp(service,24),y,row.left+Ui.dp(service,16),y,330);
    }
    private void advance(){
        if(!enabled(service)){close();return;}
        if(stage==IDLE){observe();return;}
        if(SystemClock.uptimeMillis()>end||!service.getSystemService(android.os.PowerManager.class).isInteractive()){
            stop();return;
        }
        try{
            var r=service.getRootInActiveWindow();
            if(r==null){schedule(145);return;}
            String pkg=str(r.getPackageName());
            if(!(QQ.equals(pkg)||HUAWEI.equals(pkg)||SHARE.equals(pkg))){
                if(++age>5){close();return;}
                schedule(135);return;
            }
            if(stage==RETURN&&QQ.equals(pkg)){
                if(selected.equals(name(r))){
                    if(open(view(r,"ivTitleBtnRightImage"))){state(MENU,250);return;}
                }else if(frame==0&&exact(r,"发送给")!=null&&exact(r,"选择好友")!=null&&open(exact(r,"取消"))){
                    frame++;schedule(500);return;
                }
            }else if(stage==MENU&&QQ.equals(pkg)){
                if(exact(r,"其他应用打开")!=null&&exact(r,"保存到手机")!=null&&open(exact(r,"打印"))){
                    state(LOCAL,270);return;
                }
            }else if(stage==LOCAL&&QQ.equals(pkg)){
                if(exact(r,"请选择打印方式")!=null&&exact(r,"系统打印")!=null&&open(exact(r,"第三方应用打印"))){
                    state(PREVIEW,400);return;
                }
            }else if(stage==PREVIEW&&HUAWEI.equals(pkg)){
                String stem=selected.substring(0,selected.length()-4);
                boolean matches=false;
                for(var n:r.findAccessibilityNodeInfosByText(stem))
                    if(stem.equals(str(n.getText()))||selected.equals(str(n.getText())))matches=true;
                if(matches&&open(exact(r,"分享"))){state(CHOOSER,380);return;}
            }else if((stage==CHOOSER||stage==APPS)&&SHARE.equals(pkg)){
                // The unified app routes both destinations from its own share entry.
                boolean direct=BuildConfig.NOTES_EDITION||ReadingBridge.newTarget(service);
                String dest=direct?"大肥鱼笔记":"大肥鱼伴读";
                var target=exact(r,dest);
                if(target==null&&!direct)target=exact(r,"大肥鱼文件接收");
                if(target!=null&&open(target)){close();android.util.Log.i(TAG,"local handoff selected");return;}
                if(stage==CHOOSER){
                    if(open(exact(r,"全部"))){state(APPS,440);return;}
                    if(scrolls<4&&swipeApps(r)){scrolls++;schedule(640);return;}
                }
            }
            if(++frame>20){stop();return;}
            schedule(155);
        }catch(RuntimeException ignored){schedule(220);}
    }
}
