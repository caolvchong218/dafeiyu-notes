package io.github.dafeiyu.noteask;

import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.IOException;

/** Inspect only the matching incoming QQ mini-program card. Never open its contents. */
final class JmCardCheck {
    private static final String QQ=RootlessNotice.QQ, ID=QQ+":id/";
    private static final String INCOMING="发来[QQ小程序]", OUTGOING="发出[QQ小程序]";
    private static final long TIMEOUT=8_000L;
    private final NoteinAccessService service;
    private final String chat,title;
    private final boolean group;
    private PendingIntent open;
    private long deadline;
    private boolean scrolled;
    private long settle;
    private String clipped;
    private int clipFlags,clipWindow=-1;

    JmCardCheck(NoteinAccessService service,PendingIntent open,String chat,String title,boolean group){
        this.service=service;this.open=open;this.chat=chat;this.title=title;this.group=group;
    }

    void start()throws IOException{
        PendingIntent entry=open;
        open=null; // Opening even a cancelled notice is a single attempt.
        if(entry==null||chat==null||chat.trim().isEmpty()||title==null
                ||!(group&&title.isEmpty())&&!validTitle(title))
            throw new IOException("无法核对小程序通知");
        try{
            permitted();
            if(android.os.Process.myUid()/100000!=0||!QQ.equals(entry.getCreatorPackage())
                    ||!android.os.Process.myUserHandle().equals(entry.getCreatorUserHandle())
                    ||entry.getCreatorUid()!=service.getPackageManager().getApplicationInfo(QQ,0).uid)
                throw new IOException("通知来源不是主空间的普通 QQ");
            long until=SystemClock.elapsedRealtime()+TIMEOUT;
            entry.send();
            deadline=until;
        }catch(PendingIntent.CanceledException|PackageManager.NameNotFoundException|RuntimeException e){
            throw new IOException("QQ 原通知已失效或无法打开",e);
        }
    }

    private void permitted()throws IOException{
        if(!JmInbox.enabled(service)||!service.getSystemService(PowerManager.class).isInteractive()
                ||service.getSystemService(KeyguardManager.class).isKeyguardLocked())
            throw new IOException("资源监测已关闭或屏幕已锁定");
    }

    private void checkTime()throws IOException{
        if(deadline==0||SystemClock.elapsedRealtime()>=deadline)
            throw new IOException("未能在 8 秒内确认收到的 B 站卡片");
    }

    String tick(AccessibilityNodeInfo root)throws IOException{
        checkTime();
        try{
            permitted();
            if(root==null||!QQ.contentEquals(text(root.getPackageName()))||SystemClock.elapsedRealtime()<settle)return null;
            AccessibilityWindowInfo window=root.getWindow();
            if(window==null||!window.isActive()||window.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)return null;
            AccessibilityNodeInfo header=unique(root,"3xa",null);
            if(header==null||!chat.equals(text(header.getText())))return null;
            AccessibilityNodeInfo count=unique(root,"3x9",null);
            if(group){
                if(count==null||!text(count.getText()).matches("\\([1-9][0-9]{0,5}\\)"))return null;
            }else if(count!=null)throw new IOException("当前会话不是指定私聊");

            // Only an explicit group /解析 command can inspect a previous outgoing card.
            boolean latest=group&&title.isEmpty();
            AccessibilityNodeInfo card=clipped!=null?unique(root,"mld",clipped):latest?latestCard(root):unique(root,"mld",INCOMING+title);
            if(card==null){
                if(latest&&!scrolled&&deadline-SystemClock.elapsedRealtime()<TIMEOUT-1800){
                    for(var line:root.findAccessibilityNodeInfosByViewId(ID+"mjy")){
                        if(visible(line,root.getWindowId())&&text(line.getText()).matches("^@.+?\\s+/(?:解析|解析视频|(?i:card))$")){
                            reveal(line);break;
                        }
                    }
                }
                return null;
            }
            String expected=text(card.getContentDescription());
            boolean outgoing=latest&&expected.startsWith(OUTGOING);
            String prefix=outgoing?OUTGOING:INCOMING;
            if(!expected.startsWith(prefix))throw new IOException("不能确定小程序卡片的收发方向");
            String verified=expected.substring(prefix.length());
            if(!validTitle(verified)||!latest&&!title.equals(verified))
                throw new IOException("无法确认小程序卡片的完整标题");
            Rect screen=new Rect(),bounds=new Rect();
            window.getBoundsInScreen(screen);card.getBoundsInScreen(bounds);
            if(bounds.isEmpty()||!Rect.intersects(screen,bounds)
                    ||(outgoing?bounds.exactCenterX()<=screen.exactCenterX():bounds.exactCenterX()>=screen.exactCenterX()))
                throw new IOException("无法确认小程序卡片位置");
            // Labels must both belong to this exact card. Nearby cards and chat text do not count.
            int flags=labels(card,root.getWindowId(),0,new int[]{0});
            if(expected.equals(clipped)&&clipWindow==root.getWindowId())flags|=clipFlags;
            if(flags!=3){
                if(!scrolled&&bounds.top<screen.top+screen.height()/5){
                    clipped=expected;clipFlags=flags;clipWindow=root.getWindowId();reveal(card);
                }
                return null;
            }
            if(!header.refresh()||!chat.equals(text(header.getText()))||!card.refresh()
                    ||!expected.equals(text(card.getContentDescription()))||!card.isVisibleToUser()
                    ||!activeWindow(root.getWindowId()))throw new IOException("核对卡片时会话已变更");
            checkTime();
            deadline=0;
            return "[哔哩哔哩]"+verified;
        }catch(RuntimeException e){throw new IOException("无法核对 QQ 小程序界面",e);}
    }

    private static boolean validTitle(String value){
        return !value.trim().isEmpty()&&value.length()<=1024&&value.codePoints().noneMatch(Character::isISOControl);
    }
    private void reveal(AccessibilityNodeInfo from){
        for(var list=from.getParent();list!=null;list=list.getParent()){
            if(!list.isScrollable()||!"androidx.recyclerview.widget.RecyclerView".contentEquals(text(list.getClassName())))continue;
            scrolled=true;
            if(visible(list,from.getWindowId())&&activeWindow(from.getWindowId())
                    &&list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))
                settle=SystemClock.elapsedRealtime()+550;
            break;
        }
    }

    private static AccessibilityNodeInfo latestCard(AccessibilityNodeInfo root)throws IOException{
        AccessibilityNodeInfo latest=null;
        int bottom=Integer.MIN_VALUE;
        boolean tie=false;
        Rect bounds=new Rect();
        for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByViewId(ID+"mld")){
            if(!visible(node,root.getWindowId())||!(ID+"mld").equals(node.getViewIdResourceName()))continue;
            String desc=text(node.getContentDescription());
            if(!desc.startsWith(INCOMING)&&!desc.startsWith(OUTGOING))continue;
            node.getBoundsInScreen(bounds);
            if(bounds.isEmpty())continue;
            if(bounds.bottom>bottom){latest=node;bottom=bounds.bottom;tie=false;}
            else if(bounds.bottom==bottom)tie=true;
        }
        if(tie)throw new IOException("无法确定最近一张小程序卡片");
        return latest;
    }

    private boolean activeWindow(int id){
        for(AccessibilityWindowInfo window:service.getWindows())
            if(window.isActive()&&window.getId()==id)return true;
        return false;
    }

    private static AccessibilityNodeInfo unique(AccessibilityNodeInfo root,String suffix,String desc)throws IOException{
        AccessibilityNodeInfo found=null;
        for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByViewId(ID+suffix)){
            if(!visible(n,root.getWindowId())||!(ID+suffix).equals(n.getViewIdResourceName()))continue;
            if(desc!=null&&!desc.equals(text(n.getContentDescription())))continue;
            if(found!=null)throw new IOException("存在多条相同的卡片或会话，已停止核对");
            found=n;
        }
        return found;
    }

    private static int labels(AccessibilityNodeInfo node,int window,int depth,int[] visited)throws IOException{
        if(depth>28||++visited[0]>320)throw new IOException("小程序卡片结构异常");
        if(node==null||node.getWindowId()!=window||!QQ.equals(text(node.getPackageName())))return 0;
        int flags=0;
        if(depth>0&&node.isVisibleToUser()){
            String label=text(node.getText());
            if("哔哩哔哩".equals(label))flags|=1;
            if("QQ小程序".equals(label))flags|=2;
        }
        for(int i=0;i<node.getChildCount()&&flags!=3;i++)
            flags|=labels(node.getChild(i),window,depth+1,visited);
        return flags;
    }

    private static boolean visible(AccessibilityNodeInfo n,int window){
        return n!=null&&n.isVisibleToUser()&&n.getWindowId()==window&&QQ.equals(text(n.getPackageName()));
    }
    private static String text(CharSequence value){return value==null?"":value.toString();}
}
