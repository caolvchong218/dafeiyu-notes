package io.github.dafeiyu.noteask;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Enter the verified folder before asking Notein to import. Never use its default VIEW destination. */
final class JmFolder {
    private static final String NAME="本子", SHELF="伴读待导入";
    private final NoteinAccessService service;
    private final JmQueue.Row row;
    private final String file,title;
    private int step;
    private long next,entered;
    private boolean created;
    private boolean secondTap;
    long gestureUntil;
    private static final String[] PHASE={"打开笔记库","查看文件夹","查找本子","打开新建菜单",
            "填写文件夹名称","确认文件夹名称","查看新文件夹","核对目标文件夹","选择导入文档",
            "选择导入 PDF","打开文件来源","查找伴读待导入","核对待导入 PDF","核对文件夹内文档"};
    JmFolder(NoteinAccessService service,JmQueue.Row row){
        this.service=service;this.row=row;file=JmQueue.pdf(service,row.id).getName();title=file.substring(0,file.length()-4);
    }
    String phase(){return PHASE[step];}
    void start()throws IOException{
        try{
            if(service.getPackageManager().getPackageInfo(NoteinLink.NOTEIN,0).getLongVersionCode()!=362)
                throw new IOException("Notein 版本变更，需重新核对导入入口");
            Intent i=service.getPackageManager().getLaunchIntentForPackage(NoteinLink.NOTEIN);
            if(i==null)throw new IOException("找不到 Notein");
            service.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));go(0);
        }catch(android.content.pm.PackageManager.NameNotFoundException e){throw new IOException("请先安装 Notein");}
    }
    private void go(int state){step=state;entered=SystemClock.elapsedRealtime();next=entered+850;}
    private static String text(AccessibilityNodeInfo n){return n.getText()==null?"":n.getText().toString();}
    private static String id(AccessibilityNodeInfo n){
        String s=n.getViewIdResourceName();return s==null?"":s.substring(s.lastIndexOf('/')+1);
    }
    private static AccessibilityNodeInfo by(AccessibilityNodeInfo n,String name){
        if(n!=null)for(var x:n.findAccessibilityNodeInfosByViewId(n.getPackageName()+":id/"+name))
            if(x.isVisibleToUser())return x;
        return null;
    }
    private static AccessibilityNodeInfo label(AccessibilityNodeInfo n,String exact)throws IOException{
        if(n==null)return null;
        AccessibilityNodeInfo found=n.isVisibleToUser()&&(exact.equals(text(n))||exact.equals(String.valueOf(n.getContentDescription())))?n:null;
        for(int i=0;i<n.getChildCount();i++){
            var a=label(n.getChild(i),exact);
            if(a==null)continue;
            if(found!=null&&!found.equals(a))throw new IOException("界面存在多个同名选项，已暂停");
            found=a;
        }
        return found;
    }
    private static AccessibilityNodeInfo edit(AccessibilityNodeInfo n){
        if(n==null)return null;
        if((n.isEditable()||"android.widget.EditText".contentEquals(String.valueOf(n.getClassName())))&&n.isVisibleToUser())return n;
        for(int i=0;i<n.getChildCount();i++){var v=edit(n.getChild(i));if(v!=null)return v;}
        return null;
    }
    private void click(AccessibilityNodeInfo node,int dest)throws IOException{
        if(node==null)return;
        if((step==11||step==12||step==13)&&"com.android.documentsui".contentEquals(node.getPackageName())){
            String expected=step==11?SHELF:file;
            if(!node.refresh()||!node.isVisibleToUser()||!node.isEnabled()||!expected.equals(text(node)))throw new IOException("待选文件变化");
            android.graphics.Rect r=new android.graphics.Rect();node.getBoundsInScreen(r);
            var current=service.getRootInActiveWindow();
            if(r.isEmpty()||current==null||current.getWindowId()!=node.getWindowId())throw new IOException("文件窗口已切换");
            if(step==12||step==13){
                var tile=node.getParent();
                while(tile!=null&&!"item_root".equals(id(tile)))tile=tile.getParent();
                if(tile==null||!tile.isEnabled()||!tile.isVisibleToUser())throw new IOException("无法确认文件卡片");
                if(step==12&&tile.isClickable()&&tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)){go(13);return;}
                tile.getBoundsInScreen(r);
            }
            var path=new android.graphics.Path();path.moveTo(r.centerX(),r.centerY());
            gestureUntil=SystemClock.elapsedRealtime()+750;
            if(!service.dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(
                new android.accessibilityservice.GestureDescription.StrokeDescription(path,0,60)).build(),null,null))
                throw new IOException("无法点选待导入文件");
            go(dest);return;
        }
        for(int i=0;i<5&&node!=null;i++,node=node.getParent()){
            if(node.isEnabled()&&node.isVisibleToUser()&&node.isClickable()){
                if(!node.refresh()||!node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    throw new IOException(phase()+"未响应");
                go(dest);return;
            }
        }
        throw new IOException(phase()+"无法点击");
    }
    private static AccessibilityNodeInfo item(AccessibilityNodeInfo list,String title,boolean folder)throws IOException{
        if(list==null)return null;
        AccessibilityNodeInfo match=null;
        for(int i=0;i<list.getChildCount();i++){
            var child=list.getChild(i);var name=by(child,"title");
            if(name==null||!text(name).equals(title))continue;
            if((by(child,"folder_stack")!=null)!=folder||match!=null)throw new IOException("同名文件或文件夹冲突，已停止");
            match=child;
        }
        return match;
    }
    private static boolean inside(AccessibilityNodeInfo root)throws IOException{
        return label(by(root,"navbar"),NAME)!=null&&by(root,"fab_add")!=null;
    }
    boolean tick(AccessibilityNodeInfo root)throws IOException{
        long now=SystemClock.elapsedRealtime();
        if(now<next)return false;
        long wait=now-entered;
        if(wait>(step==13?55000:14500))throw new IOException(phase()+"超时，请核对");
        boolean note=NoteinLink.NOTEIN.contentEquals(root.getPackageName());
        if(step==13&&!note&&wait>4000&&!secondTap&&label(by(root,"toolbar"),SHELF)!=null){
            var entry=label(by(root,"dir_list"),file);
            if(entry!=null&&"title".equals(id(entry))){secondTap=true;click(entry,13);}
            return false;
        }
        if((step>=10&&step<=12)==note)return false;
        var all=by(root,"sidebar_row_all");
        var list=by(root,"item_list");
        switch(step){
            case 0:
                if(by(root,"input_name")!=null&&label(root,"新建文件夹")!=null){go(4);break;}
                if(inside(root)){go(7);break;}
                if(all!=null&&by(root,"category_selector")!=null){
                    if(all.isSelected())go(1);else click(all,1);
                }
                break;
            case 1:
                if(all!=null&&all.isSelected())click(label(by(root,"category_selector"),"文件夹"),2);
                break;
            case 2:
            case 6:
                if(inside(root)){go(7);break;}
                if(all==null||!all.isSelected()||list==null)break;
                var found=item(list,NAME,true);
                if(found!=null){click(found,7);break;}
                if(created||wait<1800)break;
                if(list.isScrollable()||list.getChildCount()>0&&by(list,"folder_stack")==null)
                    throw new IOException("未能核对全部文件夹，请先在笔记库打开「本子」");
                click(by(root,"fab_add"),3);break;
            case 3:click(label(root,"新文件夹"),4);break;
            case 4:
                if(label(root,"新建文件夹")==null)break;
                var field=edit(by(root,"input_name"));if(field==null)break;
                if(!text(field).isEmpty()&&!text(field).equals("文件夹名称"))throw new IOException("新文件夹名称已有内容");
                Bundle b=new Bundle();b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,NAME);
                if(!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b))throw new IOException("未能填写文件夹名");
                go(5);break;
            case 5:
                var filled=edit(by(root,"input_name"));
                if(filled!=null&&text(filled).equals(NAME)&&label(root,"新建文件夹")!=null){
                    click(label(root,"创建"),6);created=true;
                }break;
            case 7:
                if(!inside(root))break;
                if(item(list,title,false)!=null||item(list,file,false)!=null)return true;
                if(service.getSharedPreferences("jm_delivery",0).getBoolean(row.token+"picked",false))
                    throw new IOException("此前已选择过文件，请先核对文件夹");
                JmDocuments.stage(service,row.id);
                click(by(root,"fab_add"),8);break;
            case 8:click(label(root,"导入文档"),9);break;
            case 9:click(label(root,"导入PDF"),10);break;
            case 10:
                if(label(by(root,"toolbar"),SHELF)!=null){go(12);break;}
                if(label(root,SHELF)!=null){go(11);break;}
                click(label(by(root,"toolbar"),"显示根目录"),11);break;
            case 11:click(label(root,SHELF),12);break;
            case 12:
                if(wait<2100)break;
                if(label(by(root,"toolbar"),SHELF)==null&&label(by(root,"horizontal_breadcrumb"),SHELF)==null)break;
                var entry=label(by(root,"dir_list"),file);
                if(entry!=null&&"title".equals(id(entry))&&
                   service.getSharedPreferences("jm_delivery",0).edit().putBoolean(row.token+"picked",true).commit())
                    click(entry,13);
                break;
            case 13:
                if(inside(root)&&(item(list,title,false)!=null||item(list,file,false)!=null))return true;
                break;
        }
        return false;
    }
}
