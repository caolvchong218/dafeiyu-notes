package io.github.dafeiyu.noteask;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.io.FileOutputStream;

public final class NoteinAccessService extends AccessibilityService {
    private static java.lang.ref.WeakReference<NoteinAccessService> active=new java.lang.ref.WeakReference<>(null);
    private android.widget.LinearLayout selectionTools;
    private android.view.WindowManager windowManager;
    private AccessibilityNodeInfo copyAction;
    private String selectionDocument;
    private Session captureSession;
    private boolean selectionMonitor;
    private boolean legacyCopyLayout;
    private int noteinWindowId=-1;
    private String noteinWindowTitle="";
    private RootlessAutomator rootless;
    private JmDelivery delivery;
    private QqFileQuickOpen quickOpen;
    private static final int EVENTS=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED|AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        |AccessibilityEvent.TYPE_VIEW_SELECTED|AccessibilityEvent.TYPE_VIEW_CLICKED|AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        |AccessibilityEvent.TYPE_VIEW_SCROLLED|AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED;
    static void refreshEvents(){
        NoteinAccessService s=active.get();if(s==null)return;
        var info=s.getServiceInfo();if(info==null)return;
        boolean reading=BackgroundControl.enabled(s);
        boolean documents=reading&&BackgroundControl.followsDocuments(s);
        boolean intake=reading&&!BuildConfig.NOTES_EDITION&&RootlessInboxStore.enabled(s);
        boolean task=s.delivery!=null&&s.delivery.watching();
        info.eventTypes=(documents||s.quickOpen!=null?EVENTS:0)|(task?AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED|AccessibilityEvent.TYPE_WINDOWS_CHANGED:0)
                |((task||intake)?AccessibilityEvent.TYPE_TOUCH_INTERACTION_START:0);
        info.notificationTimeout=task?60:s.quickOpen==null?500:s.quickOpen.trackingPreview()?0:120;
        info.packageNames=intake||task?null:s.quickOpen==null?new String[]{NoteinLink.NOTEIN}:!documents?new String[]{QqFileQuickOpen.QQ}:
            new String[]{NoteinLink.NOTEIN,QqFileQuickOpen.QQ};
        s.setServiceInfo(info);
    }
    static void resourceReady(){
        new android.os.Handler(android.os.Looper.getMainLooper()).post(NoteinAccessService::resourcesChanged);
    }
    static void resourcesChanged(){
        NoteinAccessService s=active.get();if(s==null)return;
        if(!BuildConfig.NOTES_EDITION&&(JmInbox.enabled(s)||BiliApp.peek()!=null)){
            if(s.delivery==null)s.delivery=new JmDelivery(s);
            s.delivery.wake();
        }else if(s.delivery!=null){s.delivery.close();s.delivery=null;}
        refreshEvents();
    }
    static void rootlessChanged(){backgroundChanged();}
    static void backgroundChanged(){NoteinAccessService s=active.get();if(s!=null){
        if(s.quickOpen!=null)s.quickOpen.close();
        s.quickOpen=QqFileQuickOpen.enabled(s)&&(!BuildConfig.NOTES_EDITION||QqFileQuickOpen.supported(s))?new QqFileQuickOpen(s):null;
        if(!BuildConfig.NOTES_EDITION&&BackgroundControl.enabled(s))ProfileIntake.start(s);else ProfileIntake.stop();
        s.handler.removeCallbacksAndMessages(null);s.selectionMonitor=false;resourcesChanged();
        if(!BuildConfig.NOTES_EDITION&&RootlessInboxStore.enabled(s)&&BackgroundControl.enabled(s)){if(s.rootless==null)s.rootless=new RootlessAutomator(s);}else{RootlessAutomator.shutdown();s.rootless=null;}
        if(!BackgroundControl.enabled(s)||!BackgroundControl.followsDocuments(s)){s.hideSelectionTools();s.captureSession=null;}
        if(BackgroundControl.enabled(s)&&(s.quickOpen!=null||BackgroundControl.followsDocuments(s)))s.handler.post(s.observe);
    }}
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable observe=new Runnable(){@Override public void run(){
        if(!BackgroundControl.enabled(NoteinAccessService.this)){hideSelectionTools();return;}
        if((delivery==null||!delivery.busy())&&rootless!=null)rootless.tick();
        if(!getSystemService(android.os.PowerManager.class).isInteractive()){hideSelectionTools();if(quickOpen!=null)quickOpen.close();handler.postDelayed(this,3500);return;}
        if(quickOpen!=null)quickOpen.observe();
        AccessibilityNodeInfo root=activeNoteinRoot();
        if(root!=null&&NoteinLink.NOTEIN.contentEquals(root.getPackageName()==null?"":root.getPackageName())){
            String title=readTitle();if(title!=null){
                selectionDocument=title;BubbleService.documentChanged(NoteinAccessService.this,title);}updateSelectionTools();
        }else{hideSelectionTools();}
        handler.postDelayed(this,600);
    }};
    static boolean connected(){return active.get()!=null;}
    static boolean noteinVisible(){
        NoteinAccessService service=active.get();
        try{return service!=null&&service.activeNoteinRoot()!=null;}catch(RuntimeException e){return false;}
    }
    static String currentTitle(){NoteinAccessService s=active.get();return s==null?null:s.readTitle();}
    @Override protected void onServiceConnected(){active=new java.lang.ref.WeakReference<>(this);windowManager=getSystemService(android.view.WindowManager.class);
        try{legacyCopyLayout=getPackageManager().getPackageInfo(NoteinLink.NOTEIN,0).getLongVersionCode()==360;
            noteinWindowTitle=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(NoteinLink.NOTEIN,0)).toString();}catch(Exception ignored){}
        backgroundChanged();BubbleService.ensure(this);}
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(delivery!=null&&delivery.watching())delivery.event(e);
        if(!BackgroundControl.enabled(this))return;
        if(rootless!=null)rootless.event(e);
        if(quickOpen!=null)quickOpen.event(e);
        if(BackgroundControl.followsDocuments(this)&&NoteinLink.NOTEIN.contentEquals(e.getPackageName()==null?"":e.getPackageName())){
            noteinWindowId=e.getWindowId();
            String title=readTitle();if(title!=null){BubbleService.documentChanged(this,title);selectionDocument=title;}else BubbleService.ensure(this);
            updateSelectionTools();
        }
    }
    private boolean isNoteinWindow(android.view.accessibility.AccessibilityWindowInfo window){
        // Never query our own overlay/IME roots from the UI thread: the accessibility
        // reply also needs that thread and can block input until the system timeout.
        return window.getType()==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
            &&(window.getId()==noteinWindowId||(!noteinWindowTitle.isEmpty()&&noteinWindowTitle.contentEquals(window.getTitle()==null?"":window.getTitle())));
    }
    private AccessibilityNodeInfo activeNoteinRoot(){
        if(!BackgroundControl.enabled(this)||!BackgroundControl.followsDocuments(this))return null;
        for(var window:getWindows())if(window.isActive()&&isNoteinWindow(window)){
            AccessibilityNodeInfo candidate=window.getRoot();if(candidate!=null&&NoteinLink.NOTEIN.contentEquals(candidate.getPackageName()==null?"":candidate.getPackageName()))return candidate;
        }return null;
    }
    private AccessibilityNodeInfo noteinRoot(){
        if(!BackgroundControl.enabled(this)||!BackgroundControl.followsDocuments(this))return null;
        for(var window:getWindows())if(isNoteinWindow(window)){
            AccessibilityNodeInfo candidate=window.getRoot();if(candidate!=null&&NoteinLink.NOTEIN.contentEquals(candidate.getPackageName()==null?"":candidate.getPackageName()))return candidate;
        }return null;
    }
    private String readTitle(){
        if(!BackgroundControl.enabled(this)||!BackgroundControl.followsDocuments(this))return null;
        for(var window:getWindows()){
        if(!isNoteinWindow(window))continue;
        AccessibilityNodeInfo root=window.getRoot();
        if(root==null||!NoteinLink.NOTEIN.contentEquals(root.getPackageName()==null?"":root.getPackageName()))continue;
        for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByViewId("com.orion.notein:id/tv_title")){
            AccessibilityNodeInfo parent=n.getParent();
            if(n.getText()!=null&&(n.isSelected()||(parent!=null&&parent.isSelected()))){
                String title=n.getText().toString();var prefs=new Config(this).p;
                if(!title.equals(prefs.getString("noteinTitle","")))prefs.edit().putString("noteinTitle",title).apply();return title;
            }
        }
        }
        return null;
    }
    private AccessibilityNodeInfo findCopy(AccessibilityNodeInfo node){
        if(node==null)return null;
        String text=node.getText()==null?"":node.getText().toString();String desc=node.getContentDescription()==null?"":node.getContentDescription().toString();String id=node.getViewIdResourceName();
        // Notein 2.1.54 exposes five unnamed buttons followed by a "More" node.
        // Gate this inspected fallback by exact app version and full tree shape.
        if(legacyCopyLayout&&"More".equals(desc)&&node.isVisibleToUser()){
            AccessibilityNodeInfo parent=node.getParent(),row=parent==null?null:parent.getParent();
            if((getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0)android.util.Log.d("NoteAskSelection","menu row="+(row==null?"null":row.getClassName()+" children="+row.getChildCount()));
            if(row!=null&&"android.widget.HorizontalScrollView".contentEquals(row.getClassName())&&row.getChildCount()==6){
                boolean valid=true;for(int i=0;i<5;i++){AccessibilityNodeInfo child=row.getChild(i);valid&=child!=null&&child.isClickable()&&"android.widget.Button".contentEquals(child.getClassName());}
                if(valid)return row.getChild(3);
            }
        }
        if(node.isVisibleToUser()&&("复制".equals(text)||"复制".equals(desc)||"Copy".equals(text)||(id!=null&&id.toLowerCase(java.util.Locale.ROOT).contains("copy")))){
            AccessibilityNodeInfo click=node;for(int i=0;i<3&&click!=null;i++,click=click.getParent())if(click.isClickable())return click;
        }
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo found=findCopy(node.getChild(i));if(found!=null)return found;}return null;
    }
    private void updateSelectionTools(){
        if(!BackgroundControl.floating(this)){hideSelectionTools();return;}
        copyAction=findCopy(noteinRoot());
        if(copyAction==null)for(var window:getWindows())if(isNoteinWindow(window)){AccessibilityNodeInfo root=window.getRoot();if(root!=null&&NoteinLink.NOTEIN.contentEquals(root.getPackageName()==null?"":root.getPackageName())){copyAction=findCopy(root);if(copyAction!=null)break;}}
        if(copyAction==null){hideSelectionTools();return;}
        android.graphics.Rect anchor=new android.graphics.Rect();AccessibilityNodeInfo row=copyAction.getParent();(row==null?copyAction:row).getBoundsInScreen(anchor);
        if(selectionTools==null){
            android.content.Context themed=new androidx.appcompat.view.ContextThemeWrapper(this,R.style.AppTheme);
            selectionTools=Ui.row(themed);selectionTools.setPadding(Ui.dp(this,5),Ui.dp(this,4),Ui.dp(this,5),Ui.dp(this,4));
            selectionTools.setBackground(Ui.bg(android.graphics.Color.rgb(237,242,255),16,this));selectionTools.setElevation(Ui.dp(this,8));
            for(String label:new String[]{"侧边提问","暂存标注"}){android.widget.TextView button=Ui.label(themed,label,13);button.setGravity(android.view.Gravity.CENTER);button.setPadding(Ui.dp(this,10),0,Ui.dp(this,10),0);button.setOnClickListener(v->collectSelection(label.equals("暂存标注")));selectionTools.addView(button,new android.widget.LinearLayout.LayoutParams(-2,Ui.dp(this,44)));}
            var lp=new android.view.WindowManager.LayoutParams(Ui.dp(this,204),Ui.dp(this,52),android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,android.graphics.PixelFormat.TRANSLUCENT);lp.gravity=android.view.Gravity.TOP|android.view.Gravity.LEFT;
            windowManager.addView(selectionTools,lp);
        }
        var size=windowManager.getMaximumWindowMetrics().getBounds();var lp=(android.view.WindowManager.LayoutParams)selectionTools.getLayoutParams();
        lp.x=anchor.right+Ui.dp(this,8);lp.y=anchor.top;
        if(lp.x+lp.width>size.width()-Ui.dp(this,8)){lp.x=Math.max(Ui.dp(this,8),Math.min(anchor.left,size.width()-lp.width-Ui.dp(this,8)));lp.y=Math.max(Ui.dp(this,8),anchor.top-lp.height-Ui.dp(this,8));}
        windowManager.updateViewLayout(selectionTools,lp);
        if(!selectionMonitor){selectionMonitor=true;handler.postDelayed(this::monitorSelection,450);}
    }
    private void monitorSelection(){selectionMonitor=false;if(selectionTools==null)return;AccessibilityNodeInfo root=activeNoteinRoot();
        if(root==null||!NoteinLink.NOTEIN.contentEquals(root.getPackageName()==null?"":root.getPackageName()))hideSelectionTools();else updateSelectionTools();}
    private void collectSelection(boolean mark){
        if(!BackgroundControl.enabled(this)){hideSelectionTools();return;}
        AccessibilityNodeInfo action=copyAction;String document=selectionDocument;
        if(action==null||document==null){hideSelectionTools();return;}
        long copiedAfter=System.currentTimeMillis()-100;
        boolean copied=action.performAction(AccessibilityNodeInfo.ACTION_CLICK);hideSelectionTools();
        if(!copied){android.widget.Toast.makeText(this,"未能读取选文，可先复制，再从＋里暂存。",android.widget.Toast.LENGTH_LONG).show();return;}
        handler.postDelayed(()->{if(BackgroundControl.enabled(this))startActivity(new Intent(this,ChatActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("action",mark?"mark":"askSelection").putExtra("document",document).putExtra("copiedAfter",copiedAfter));},250);
    }
    private void hideSelectionTools(){if(selectionTools!=null){windowManager.removeView(selectionTools);selectionTools=null;}copyAction=null;}
    static boolean captureCurrentPage(){
        NoteinAccessService service=active.get();if(service==null||!BackgroundControl.enabled(service)||Build.VERSION.SDK_INT<30)return false;
        service.captureSession=Session.get(service);service.hideSelectionTools();
        BubbleService.setCapturing(true);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(service::capture,650);return true;
    }
    @android.annotation.TargetApi(30) private void capture(){
        if(!BackgroundControl.enabled(this)){BubbleService.setCapturing(false);return;}
        AccessibilityNodeInfo root=activeNoteinRoot();
        if(root==null||!NoteinLink.NOTEIN.contentEquals(root.getPackageName()==null?"":root.getPackageName())){returnToChat("请先回到 Notein 正在阅读的页面，再点「当前页」。");return;}
        if(captureSession==null||!captureSession.documentTitle.equals(readTitle())){returnToChat("文档已切换，未附加截图，请重试。");return;}
        takeScreenshot(Display.DEFAULT_DISPLAY,getMainExecutor(),new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult result){
                if(!BackgroundControl.enabled(NoteinAccessService.this)){result.getHardwareBuffer().close();BubbleService.setCapturing(false);return;}
                try{
                    AccessibilityNodeInfo current=activeNoteinRoot();
                    if(current==null||!NoteinLink.NOTEIN.contentEquals(current.getPackageName()==null?"":current.getPackageName())||!captureSession.documentTitle.equals(readTitle())){result.getHardwareBuffer().close();returnToChat("页面已切换，未附加截图，请在 Notein 中重试。");return;}
                    Bitmap hardware=Bitmap.wrapHardwareBuffer(result.getHardwareBuffer(),result.getColorSpace());
                    if(hardware==null){result.getHardwareBuffer().close();throw new IllegalStateException();}
                    Bitmap bitmap=hardware.copy(Bitmap.Config.ARGB_8888,false);hardware.recycle();result.getHardwareBuffer().close();
                    File dir=new File(getFilesDir(),"attachments");if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException();
                    File file=new File(dir,java.util.UUID.randomUUID()+".jpg");try(var out=new FileOutputStream(file)){bitmap.compress(Bitmap.CompressFormat.JPEG,94,out);}finally{bitmap.recycle();}
                    Attachment a=new Attachment();a.path=file.getAbsolutePath();a.name="当前页-"+new Config(NoteinAccessService.this).p.getString("noteinTitle","Notein")+".jpg";a.mime="image/jpeg";a.image=true;a.size=file.length();
                    Session session=captureSession;if(session.attachments.size()>=4){returnToChat("本次附件已满，请先移除一个附件。");return;}
                    session.attachments.add(a);session.save();returnToChat("已附上 Notein 当前页（含屏幕上可见的批注）· 尚未上传");
                }catch(Exception e){returnToChat("无法保存当前页，请重试或从相册选图。");}
            }
            @Override public void onFailure(int error){returnToChat("系统未允许截取此页，请重试或从相册选图（"+error+"）。");}
        });
    }
    private void returnToChat(String message){BubbleService.setCapturing(false);Session s=captureSession==null?Session.get(this):captureSession;s.status=message;s.changed();BubbleService.open(this);}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){if(quickOpen!=null)quickOpen.close();if(delivery!=null)delivery.close();RootlessAutomator.shutdown();hideSelectionTools();handler.removeCallbacksAndMessages(null);if(active.get()==this){if(!BubbleService.running())ProfileIntake.stop();active.clear();}super.onDestroy();}
}
