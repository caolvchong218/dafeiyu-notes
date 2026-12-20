package io.github.dafeiyu.noteask;

import android.accessibilityservice.*;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.accessibility.*;
import org.json.*;

/** Visible, bounded UI workflow. Uses only notification intents and accessibility actions. */
final class RootlessAutomator {
    private static RootlessAutomator active;
    private final NoteinAccessService service;
    private String id="",name="",sender="",front="",home="com.huawei.android.launcher";
    private int phase,scrolls,frontWindow=-1,chatBacks,namedScrolls,unresolvedScrolls,batchTailScrolls;
    private long lastInput=SystemClock.elapsedRealtime(),started,nextAction,ownActionUntil,noticeTime;
    private String lastDiagnostic="";
    private long imageBaseline,imageSaveTime,handedAt,qqProfileSelectedAt;
    private boolean returnHome,imageOriginalRequested;
    private boolean chatScrollGesture,searchUiConfirmed,searchClickPending;
    private long touchGuardUntil;
    private long searchTransitionUntil;
    private int searchButtonWindow=-1;
    private final Rect searchButtonBounds=new Rect();
    private final java.util.Set<Integer> ownWindows=new java.util.HashSet<>();
    private String handoffMessage="";
    private String ownSearchText="";
    private android.widget.TextView progress;
    RootlessAutomator(NoteinAccessService s){service=s;active=this;try{var r=s.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0);if(r!=null)home=r.activityInfo.packageName;}catch(Exception ignored){}}
    static void shutdown(){if(active!=null){active.stop("自动处理已暂停，原文件保留");active=null;}}
    static boolean busy(){return active!=null&&(!active.id.isEmpty()||active.returnHome||RootlessTransfer.waiting(SystemClock.elapsedRealtime()));}
    static String incomingId(){String job=RootlessTransfer.consume(SystemClock.elapsedRealtime());return job==null?"":job;}
    static boolean matches(String job,String filename){return active!=null&&active.id.equals(job)&&active.name.equals(filename);}
    static boolean canHandoff(String job){return active!=null&&active.id.equals(job)&&active.allowed()&&active.unlocked();}
    static void finished(String job,boolean handed,String message){if(job!=null&&!job.isEmpty()&&active!=null&&active.id.equals(job)){
        if(handed){active.phase=20;active.handedAt=SystemClock.elapsedRealtime();active.handoffMessage=message;active.nextAction=active.handedAt+1500;}
        else active.finish("needs_manual",message);
    }}
    private boolean allowed(){return BackgroundControl.enabled(service)&&RootlessInboxStore.enabled(service);}
    private boolean unlocked(){return service.getSystemService(PowerManager.class).isInteractive()&&!service.getSystemService(KeyguardManager.class).isKeyguardLocked();}
    void event(AccessibilityEvent event){
        String pkg=event.getPackageName()==null?"":event.getPackageName().toString();int type=event.getEventType();long now=SystemClock.elapsedRealtime();
        if((type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED||type==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)&&event.getWindowId()>=0){
            if(service.getPackageName().equals(pkg))ownWindows.add(event.getWindowId());
            for(var window:service.getWindows())if(window.isActive()&&window.getId()==event.getWindowId()&&actionWindow(window)&&!pkg.isEmpty()){setFront(pkg,window.getId(),now);break;}
        }
        // QQ/Huawei pickers emit scroll events while expanding themselves, without any touch.
        boolean profileExpansion=phase==0&&verifiedHuaweiProfileDevice()&&profileSystemPackage(pkg);
        boolean searchResultsScroll=type==AccessibilityEvent.TYPE_VIEW_SCROLLED&&expectedSearchResultsScroll(event,pkg);
        // The image pager lays out its first page after a cold download, without a gesture.
        // Physical touch events remain interruptions; only this expected pager scroll is exempt.
        boolean imagePreviewLayout=type==AccessibilityEvent.TYPE_VIEW_SCROLLED&&phase==10
            &&"com.tencent.mobileqq".equals(pkg)&&"androidx.viewpager.widget.ViewPager".contentEquals(event.getClassName()==null?"":event.getClassName());
        boolean searchButtonClick=type==AccessibilityEvent.TYPE_VIEW_CLICKED&&expectedLibrarySearchClick(event,pkg,now);
        boolean input=(type==AccessibilityEvent.TYPE_VIEW_CLICKED&&!searchButtonClick)||type==AccessibilityEvent.TYPE_VIEW_LONG_CLICKED||(type==AccessibilityEvent.TYPE_VIEW_SCROLLED&&phase!=3&&phase!=20&&!searchResultsScroll&&!imagePreviewLayout&&!profileExpansion&&!(phase==0&&now-started<5000))||type==AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED||type==AccessibilityEvent.TYPE_TOUCH_INTERACTION_START;
        boolean ownSearchChange=type==AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED&&(phase==22||(id.isEmpty()&&returnHome))&&pkg.equals(NoteinLink.NOTEIN)&&event.getText().size()==1&&ownSearchText.contentEquals(event.getText().get(0));
        boolean neverSynthetic=(type==AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED&&!ownSearchChange)
            ||(type==AccessibilityEvent.TYPE_TOUCH_INTERACTION_START&&now<=touchGuardUntil&&!chatScrollGesture);
        if(input&&!ownSearchChange&&(neverSynthetic||now>ownActionUntil)){if(returnHome)RootlessInboxStore.prefs(service).edit().putString("continuation_event",AccessibilityEvent.eventTypeToString(type)+", package="+pkg+", class="+String.valueOf(event.getClassName())).apply();lastInput=now;returnHome=false;if(!id.isEmpty()){var source=event.getSource();RootlessInboxStore.prefs(service).edit().putString("interrupt_event",AccessibilityEvent.eventTypeToString(type)+", phase="+phase+", package="+pkg+", class="+String.valueOf(event.getClassName())+", sourceClass="+(source==null?"null":String.valueOf(source.getClassName()))+", viewId="+(source==null?"null":String.valueOf(source.getViewIdResourceName()))).apply();stop("检测到界面操作，已停止点击。文件可能已交接，请先核对 Notein 后重试");}}
    }
    void tick(){
        if(!allowed()||!unlocked()){returnHome=false;if(!id.isEmpty())stop("已锁屏或暂停，原文件保留");return;}
        long now=SystemClock.elapsedRealtime();
        if(!refreshFront(now)){if(!id.isEmpty()&&now-started>180000)stop("下载或交接超时，原文件保留，请核对 QQ 后重试");return;}
        if(id.isEmpty()){
            if(returnHome){
                if(front.equals(home)){returnHome=false;lastInput=now;return;}
                if(front.equals(NoteinLink.NOTEIN)&&currentWindow()&&now>=nextAction){returnHome=false;ownActionUntil=now+1000;service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);}
                else if(!front.equals(NoteinLink.NOTEIN)&&!front.equals(service.getPackageName()))returnHome=false;
                return;
            }
            if(!front.equals(home)||now-lastInput<3000||!currentWindow()||RootlessTransfer.waiting(now))return;
            JSONObject job=RootlessInboxStore.pending(service);if(job==null)return;
            String candidate=job.optString("id");PendingIntent entry=RootlessQqNotifications.pendingIntent(candidate);
            if(!RootlessInboxStore.claim(service,candidate))return;
            id=candidate;name=job.optString("name");sender=job.optString("sender");noticeTime=job.optLong("postTime");phase=0;scrolls=0;chatBacks=0;namedScrolls=0;unresolvedScrolls=0;batchTailScrolls=0;chatScrollGesture=false;searchUiConfirmed=false;searchClickPending=false;searchTransitionUntil=0;searchButtonWindow=-1;searchButtonBounds.setEmpty();ownSearchText="";touchGuardUntil=0;qqProfileSelectedAt=0;imageOriginalRequested=false;started=now;ownActionUntil=now+1000;nextAction=now+1000;
            RootlessInboxStore.prefs(service).edit().remove("interrupt_event").remove("unexpected_front").remove("continuation_event").apply();
            BubbleService.external(true);showProgress();String opening=id;
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                if(!id.equals(opening)||!allowed()||!unlocked())return;
                try{if(entry!=null)entry.send();else openQq();status("正在打开普通 QQ，核对发件人和文件");}catch(Exception e){try{openQq();}catch(Exception unavailable){stop("无法打开普通 QQ，请检查登录状态");}}
            },500);return;
        }
        if(now-started>180000){stop("下载或交接超时，原文件保留，请核对 QQ 后重试");return;}
        if(now<nextAction)return;
        if(phase>=20&&phase<=22){
            if(front.equals(NoteinLink.NOTEIN)){
                var note=externalRoot();String title=name.substring(0,name.lastIndexOf('.'));
                diagnostic(note);
                if(note==null)return;
                if(documentVisible(note,title)&&now-handedAt>=1800){finish("handed",handoffMessage);return;}
                if(phase==20&&now-handedAt>=3500){var field=searchField(note);if(field!=null){searchUiConfirmed=true;phase=21;}else{var search=librarySearchButton(note);if(search!=null){phase=21;tapLibrarySearch(search);return;}}}
                if(phase==21){var field=searchField(note);if(field!=null){
                    searchUiConfirmed=true;ownSearchText=title;ownActionUntil=Math.max(ownActionUntil,now+1500);touchGuardUntil=Math.max(ownActionUntil,searchTransitionUntil);nextAction=now+1500;phase=22;
                    Bundle query=new Bundle();query.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,title);
                    if(!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,query))stop("Notein 搜索不可用，请在笔记库核对导入结果");
                    else {String searching=id;new Handler(Looper.getMainLooper()).postDelayed(()->{if(!id.equals(searching)||phase!=22||!allowed()||!unlocked())return;for(var window:service.getWindows())if(window.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD){ownActionUntil=Math.max(ownActionUntil,SystemClock.elapsedRealtime()+1000);touchGuardUntil=Math.max(ownActionUntil,searchTransitionUntil);service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);break;}},400);}
                }}
            }
            return;
        }
        if(front.equals(service.getPackageName())||front.equals(NoteinLink.NOTEIN))return;
        if(!front.equals("com.tencent.mobileqq")&&!front.equals("android")&&!front.equals("com.android.intentresolver")&&!front.equals("com.huawei.android.internal.app")){
            if(now-started>5000&&currentWindow()){RootlessInboxStore.prefs(service).edit().putString("unexpected_front","phase="+phase+", package="+front+", window="+frontWindow).apply();stop("当前界面已离开本次导入流程，停止自动点击");}return;
        }
        AccessibilityNodeInfo root=externalRoot();diagnostic(root);if(root==null)return;
        String pkg=String.valueOf(root.getPackageName());if(!pkg.equals(front))return;
        if(phase==0){
            if(!pkg.equals("com.tencent.mobileqq")){
                var ordinary=ordinaryQqProfile(root,pkg);
                if(ordinary!=null){
                    if(qqProfileSelectedAt==0){qqProfileSelectedAt=now;tap(ordinary);status("正在进入普通 QQ 核对文件");}
                    else if(now-qqProfileSelectedAt>5000)stop("普通 QQ 尚未打开，请手动核对分身选择后重试");
                    return;
                }
                if(now-started<3000&&verifiedHuaweiProfileDevice()&&profileSystemPackage(pkg))return;
                stop("QQ 出现未验证的账号或分身选择，请先在普通 QQ 打开目标聊天后重试");return;
            }
            if(!chatTitle(root,sender)){
                if(loginScreen(root)){stop("QQ 需要登录或验证，请先在普通 QQ 完成后再重试");return;}
                var chat=senderRow(root);if(chat!=null){tap(chat);return;}
                if(now-started>=3000&&chatBacks<2&&currentWindow()&&allowed()&&unlocked()){
                    chatBacks++;ownActionUntil=now+900;touchGuardUntil=now+1100;nextAction=now+1100;
                    if(!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))stop("无法返回 QQ 聊天，请手动打开绑定聊天后重试");
                    return;
                }
                if(now-started>15000)stop("未确认目标发件人聊天，未点击文件");return;
            }
            if(name.isEmpty()){
                int unresolved=RootlessInboxStore.unresolvedCount(service,id);
                var batchNames=timedFileNames(root);
                var anchoredNames=recentAnchoredFiles(root);
                if(anchoredNames!=null)batchNames=anchoredNames;
                String latest=latestConversationName(root);
                // Equal notification/card counts are insufficient if the actual latest file is offscreen.
                if(unresolved>1&&!latest.isEmpty()&&(batchNames.isEmpty()||!latest.equals(batchNames.get(batchNames.size()-1)))){
                    if(findFiles(root,latest).isEmpty()){
                        if(batchTailScrolls<3&&scrollChat(root,false)){batchTailScrolls++;return;}
                        stop("批量文件末尾尚未完整显示，未按部分卡片导入，请在 QQ 核对");return;
                    }
                    // Latest is visible; the missing evidence is above us, not farther below.
                    batchNames=java.util.Collections.emptyList();anchoredNames=null;
                }
                if(RootlessInboxStore.resolveBatchNames(service,id,batchNames,anchoredNames!=null||completeMinuteBlock(root,batchNames))){
                    var rows=RootlessInboxStore.jobs(service);for(int i=0;i<rows.length();i++){var row=rows.optJSONObject(i);if(row!=null&&id.equals(row.optString("id")))name=row.optString("name");}
                }
                String resolved=name;
                boolean latestAllowed=unresolved<=1&&singleUnassignedMinute();
                if(resolved.isEmpty()&&latestAllowed)resolved=latestConversationName(root);
                if(resolved.isEmpty()){
                    var candidate=latestAllowed?latestTimedFile(root):null;
                    if(candidate==null){
                        if(unresolved>1&&unresolvedScrolls<3&&scrollChat(root,true)){unresolvedScrolls++;return;}
                        if(now-started>15000)stop("通知未带文件名，聊天中未找到唯一且接收时间相符的文件，请手动核对");return;
                    }
                    resolved=candidate.getText().toString().replace("\n","").trim();
                }
                if(!RootlessInboxStore.resolveName(service,id,resolved)){stop("文件名核对结果无法保存，未打开文件");return;}
                name=resolved;
            }
            var matches=findFiles(root,name);if(matches.size()>1){stop("聊天中有多个同名文件，请手动选择以免导入错文件");return;}
            if(matches.size()==1){
                boolean picture=InboxFiles.mime(name).startsWith("image/");
                if(picture&&!RootlessImages.allowed(service)){stop("图片导入需要相册读取权限，请在 QQ 本地自动导入设置中开启后重试");return;}
                phase=picture?10:1;tap(matches.get(0));status("正在等待 QQ 下载与预览");return;}
            if(namedScrolls<6&&scrollChat(root,olderDirection(root))){namedScrolls++;return;}
            if(now-started>15000)stop("未找到这份文件卡片，请在 QQ 核对后重试");return;
        }
        if(phase==10){
            var original=find(root,"查看原图",true);
            if(original!=null&&!imageOriginalRequested){imageOriginalRequested=true;tap(original);nextAction=now+650;return;}
            if(imageOriginalRequested&&find(root,"已完成",false)==null)return;
            phase=11;longPress(root);return;
        }else if(phase==11){
            var save=find(root,"保存到手机",false);if(save!=null){
                try{imageBaseline=RootlessImages.latestId(service);imageSaveTime=System.currentTimeMillis();phase=12;tap(save);nextAction=now+1000;}catch(Exception e){stop("无法读取 QQ 新保存图片，请检查相册权限");}
            }
        }else if(phase==12){
            try{var uri=RootlessImages.newSaved(service,imageBaseline,imageSaveTime);if(uri!=null){RootlessTransfer.begin(id,now);phase=13;RootlessImages.launch(service,uri,name);status("正在把 QQ 图片保存为独立笔记");}}
            catch(Exception e){stop("新保存图片无法唯一核对，原图保留，请手动导入");}
        }else if(phase==1){
            if(find(root,name,false)==null)return;
            AccessibilityNodeInfo download=find(root,"下载",false);if(download==null)download=find(root,"下载文件",false);
            if(download!=null){tap(download);nextAction=now+2500;return;}
            var open=find(root,"其他应用打开",false);if(open!=null){share(open,now);return;}
            var menu=find(root,"菜单",false);if(menu==null)menu=find(root,"更多",false);if(menu!=null){phase=2;tap(menu);return;}
        }else if(phase==2){if(!pkg.equals("com.tencent.mobileqq"))return;var open=find(root,"其他应用打开",false);if(open!=null){share(open,now);}}
        else if(phase==3){
            if(pkg.equals("com.tencent.mobileqq")&&find(root,"即将离开QQ",true)!=null){var allow=find(root,"允许",false);if(allow!=null){tap(allow);return;}}
            var target=find(root,"大肥鱼文件接收",false);if(target!=null){phase=4;tap(target);return;}
            if(find(root,"仅此一次",false)!=null&&scrolls<6){var list=scrollable(root);if(list!=null){ownActionUntil=now+900;list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);nextAction=now+1000;scrolls++;}}}
        else if(phase==4){var once=find(root,"仅此一次",false);if(once!=null){phase=5;tap(once);return;}if(find(root,"即将离开QQ",true)!=null){var allow=find(root,"允许",false);if(allow!=null){phase=6;tap(allow);}}}
        else if(phase==5&&find(root,"即将离开QQ",true)!=null){var allow=find(root,"允许",false);if(allow!=null){phase=6;tap(allow);}}
    }
    private void status(String message){RootlessInboxStore.prefs(service).edit().putString("status",message).apply();}
    private void diagnostic(AccessibilityNodeInfo root){
        String value="phase="+phase+", front="+front+", window="+frontWindow+", root="+(root!=null);
        if(root!=null&&phase==1)value+=", nameVisible="+(find(root,name,false)!=null)+", menuVisible="+(find(root,"菜单",false)!=null||find(root,"更多",false)!=null);
        if(!value.equals(lastDiagnostic)){lastDiagnostic=value;RootlessInboxStore.prefs(service).edit().putString("diagnostic",value).apply();}
    }
    private void share(AccessibilityNodeInfo open,long now){RootlessTransfer.begin(id,now);phase=3;tap(open);status("正在通过 QQ 的正常分享交接文件");}
    private void openQq(){Intent intent=service.getPackageManager().getLaunchIntentForPackage("com.tencent.mobileqq");if(intent==null)throw new IllegalStateException("QQ unavailable");service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
    private boolean knownNoteinLibraryVersion(){
        try{long version=service.getPackageManager().getPackageInfo(NoteinLink.NOTEIN,0).getLongVersionCode();return version==360||version==362;}catch(Exception ignored){return false;}
    }
    private boolean verifiedLibrary(AccessibilityNodeInfo root){
        return root!=null&&NoteinLink.NOTEIN.equals(String.valueOf(root.getPackageName()))&&knownNoteinLibraryVersion()
            &&visibleResource(root,"sidebar_row_all")&&visibleResource(root,"main_root")&&visibleResource(root,"nav_host_fragment");
    }
    private static boolean visibleResource(AccessibilityNodeInfo root,String id){
        for(var node:root.findAccessibilityNodeInfosByViewId(NoteinLink.NOTEIN+":id/"+id))if(node.isVisibleToUser())return true;return false;
    }
    private static boolean withinResource(AccessibilityNodeInfo node,String id){
        String expected=NoteinLink.NOTEIN+":id/"+id;
        for(int depth=0;node!=null&&depth<16;depth++,node=node.getParent())if(expected.equals(node.getViewIdResourceName()))return true;return false;
    }
    /** Exact library-search field inspected in formats_search25.xml and search_quiet17b.xml. */
    private AccessibilityNodeInfo searchField(AccessibilityNodeInfo root){
        if(!verifiedLibrary(root)||!visibleResource(root,"open_search_view_root"))return null;
        AccessibilityNodeInfo result=null;
        for(var field:root.findAccessibilityNodeInfosByViewId(NoteinLink.NOTEIN+":id/open_search_view_edit_text")){
            if(!field.isVisibleToUser()||!field.isEditable()||!"android.widget.EditText".contentEquals(field.getClassName())
                    ||!NoteinLink.NOTEIN.equals(String.valueOf(field.getPackageName()))||!withinResource(field,"open_search_view_toolbar")||!withinResource(field,"open_search_view_root"))continue;
            if(result!=null)return null;result=field;
        }
        return result;
    }
    private boolean expectedSearchResultsScroll(AccessibilityEvent event,String pkg){
        if(returnHome&&id.isEmpty()&&NoteinLink.NOTEIN.equals(pkg)&&front.equals(pkg)&&event.getWindowId()==frontWindow&&currentWindow())return true;
        if((id.isEmpty()&&!returnHome)||!searchUiConfirmed||(phase!=21&&phase!=22&&!returnHome)||!NoteinLink.NOTEIN.equals(pkg)||!knownNoteinLibraryVersion())return false;
        // Expansion also scrolls/detaches the underlying library; its event source may be gone.
        // Only this confirmed search window is exempt. Touch/click events still interrupt.
        return front.equals(NoteinLink.NOTEIN)&&event.getWindowId()==frontWindow&&currentWindow();
    }
    private boolean expectedLibrarySearchClick(AccessibilityEvent event,String pkg,long now){
        if(!searchClickPending||(id.isEmpty()&&!returnHome)||!searchUiConfirmed||(phase!=21&&phase!=22&&!returnHome)||now>searchTransitionUntil
                ||!NoteinLink.NOTEIN.equals(pkg)||event.getWindowId()!=searchButtonWindow)return false;
        var source=event.getSource();
        if(source!=null&&!"android.widget.Button".equals(String.valueOf(source.getClassName())))return false;
        // Compose can detach or reposition the clicked toolbar node during a cold search expansion.
        // Consume only the single event belonging to our outstanding semantic click. Any physical
        // touch still interrupts immediately, including during this acknowledgement interval.
        searchClickPending=false;return true;
    }
    /** Search expansion can report its click after the animation; real touches still stop it. */
    private void tapLibrarySearch(AccessibilityNodeInfo node){
        if(!currentWindow()||!allowed()||!unlocked()){stop("搜索界面已变化，停止操作");return;}
        Rect rect=new Rect();node.getBoundsInScreen(rect);if(rect.isEmpty()||!node.isVisibleToUser()){stop("搜索按钮不可见，已停止");return;}
        long now=SystemClock.elapsedRealtime();searchTransitionUntil=now+15000;ownActionUntil=now+3000;searchClickPending=true;touchGuardUntil=searchTransitionUntil;nextAction=now+1100;searchUiConfirmed=true;searchButtonWindow=frontWindow;searchButtonBounds.set(rect);
        // A semantic click emits no synthetic touch, so every real touch can still interrupt.
        if(!node.performAction(AccessibilityNodeInfo.ACTION_CLICK))stop("无法打开 Notein 搜索，请手动核对导入结果");
    }
    private static boolean documentVisible(AccessibilityNodeInfo node,String title){
        if(node.isVisibleToUser()&&!node.isEditable()&&node.getText()!=null&&compact(node.getText()).equals(compact(title))){var parent=node.getParent();if(parent==null||!parent.isEditable())return true;}
        for(int i=0;i<node.getChildCount();i++){var child=node.getChild(i);if(child!=null&&documentVisible(child,title))return true;}return false;
    }
    /** Inspected Notein library toolbar: three unnamed Buttons to the right of the sync icon. */
    private AccessibilityNodeInfo librarySearchButton(AccessibilityNodeInfo root){
        if(!verifiedLibrary(root))return null;
        Rect bounds=new Rect();root.getBoundsInScreen(bounds);java.util.List<AccessibilityNodeInfo> buttons=new java.util.ArrayList<>();collectLibraryButtons(root,bounds,buttons,0);
        buttons.sort(java.util.Comparator.comparingInt(n->{Rect b=new Rect();n.getBoundsInScreen(b);return b.left;}));
        RootlessInboxStore.prefs(service).edit().putString("notein_check","toolbarButtons="+buttons.size()).apply();
        return buttons.size()==3?buttons.get(0):null;
    }
    private static void collectLibraryButtons(AccessibilityNodeInfo node,Rect area,java.util.List<AccessibilityNodeInfo> out,int depth){
        if(depth>30)return;Rect b=new Rect();node.getBoundsInScreen(b);
        if(node.isVisibleToUser()&&node.isClickable()&&"android.widget.Button".contentEquals(node.getClassName())&&b.centerX()>area.left+area.width()*.8&&b.bottom<area.top+area.height()*.13)out.add(node);
        for(int i=0;i<node.getChildCount();i++){var child=node.getChild(i);if(child!=null)collectLibraryButtons(child,area,out,depth+1);}
    }
    private void stop(String reason){returnHome=false;if(!id.isEmpty())finish("needs_manual",reason);}
    private void finish(String state,String message){
        RootlessInboxStore.finish(service,id,state,message);id="";phase=0;lastInput=SystemClock.elapsedRealtime();
        returnHome="handed".equals(state)&&RootlessInboxStore.pending(service)!=null;nextAction=lastInput+1200;
        // The document has already been verified. Return before delayed list/search animations
        // can cancel the batch; the next file still requires an unlocked, idle desktop.
        if(returnHome&&allowed()&&unlocked()&&front.equals(NoteinLink.NOTEIN)&&currentWindow()){
            ownActionUntil=lastInput+700;
            if(service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))returnHome=false;
        }
        hideProgress();BubbleService.external(false);
    }
    private void showProgress(){
        if(progress!=null)return;
        progress=new android.widget.TextView(service);progress.setText("正在导入 QQ 文件 · 点此暂停");progress.setTextColor(Color.WHITE);progress.setTextSize(13);progress.setPadding(24,14,24,14);progress.setBackground(Ui.bg(Color.rgb(77,107,254),14,service));
        progress.setOnClickListener(v->{RootlessInboxStore.setEnabled(service,false);NoteinAccessService.rootlessChanged();});
        var params=new android.view.WindowManager.LayoutParams(-2,-2,android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        params.gravity=android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL;params.y=Ui.dp(service,26);
        try{service.getSystemService(android.view.WindowManager.class).addView(progress,params);}catch(Exception e){progress=null;}
    }
    private void hideProgress(){if(progress!=null){try{service.getSystemService(android.view.WindowManager.class).removeView(progress);}catch(Exception ignored){}progress=null;}}
    private void longPress(AccessibilityNodeInfo root){
        if(!currentWindow()||!allowed()||!unlocked()){stop("图片界面已变化，停止操作");return;}
        Rect rect=new Rect();root.getBoundsInScreen(rect);if(rect.isEmpty())return;
        long now=SystemClock.elapsedRealtime();ownActionUntil=now+2000;nextAction=now+1500;
        Path path=new Path();path.moveTo(rect.exactCenterX(),rect.exactCenterY());
        if(!service.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,750)).build(),null,null))stop("无法打开图片菜单");
    }
    private AccessibilityNodeInfo senderRow(AccessibilityNodeInfo root){
        AccessibilityNodeInfo result=null;for(var row:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/aua")){
            if(row.isVisibleToUser()&&row.getContentDescription()!=null&&row.getContentDescription().toString().startsWith(sender+",")){if(result!=null)return null;result=row;}
        }return result;
    }
    private static boolean loginScreen(AccessibilityNodeInfo root){
        for(String label:new String[]{"登录","登录QQ","登录 QQ","重新登录","手机号登录","密码登录","验证码登录","安全验证","身份验证"})if(find(root,label,false)!=null)return true;
        for(String label:new String[]{"登录已失效","登录状态已失效","请输入验证码","请输入密码","账号已被冻结"})if(find(root,label,true)!=null)return true;
        return false;
    }
    private static boolean verifiedHuaweiProfileDevice(){
        return Build.VERSION.SDK_INT==31&&"Huawei".equalsIgnoreCase(Build.MANUFACTURER)&&"DMG-W00".equals(Build.MODEL);
    }
    private static boolean profileSystemPackage(String pkg){
        return "com.huawei.android.internal.app".equals(pkg)||"android".equals(pkg);
    }
    /** On this inspected Huawei layout the ordinary QQ is left and the badged clone is right. */
    private AccessibilityNodeInfo ordinaryQqProfile(AccessibilityNodeInfo root,String pkg){
        if(!verifiedHuaweiProfileDevice()||!profileSystemPackage(pkg)||android.os.Process.myUid()/100000!=0)return null;
        java.util.List<AccessibilityNodeInfo> texts=new java.util.ArrayList<>();collectText(root,texts,0);
        AccessibilityNodeInfo title=null,cancel=null;java.util.List<AccessibilityNodeInfo> choices=new java.util.ArrayList<>();
        for(var node:texts){String text=node.getText().toString();
            if("使用以下方式打开".equals(text)){if(title!=null)return null;title=node;}
            else if("取消".equals(text)){if(cancel!=null)return null;cancel=node;}
            else if("QQ".equals(text))choices.add(node);
            else if("仅此一次".equals(text)||"始终".equals(text))return null;
        }
        if(title==null||cancel==null||choices.size()!=2)return null;
        choices.sort(java.util.Comparator.comparingInt(n->{Rect b=new Rect();n.getBoundsInScreen(b);return b.left;}));
        Rect left=new Rect(),right=new Rect(),heading=new Rect(),bottom=new Rect(),window=new Rect();
        choices.get(0).getBoundsInScreen(left);choices.get(1).getBoundsInScreen(right);title.getBoundsInScreen(heading);cancel.getBoundsInScreen(bottom);root.getBoundsInScreen(window);
        if(left.isEmpty()||right.isEmpty()||left.right>=right.left||Math.abs(left.centerY()-right.centerY())>Ui.dp(service,8)
                ||left.centerX()>=window.centerX()||right.centerX()<=window.centerX()
                ||heading.bottom>Math.min(left.top,right.top)||bottom.top<Math.max(left.bottom,right.bottom)
                ||!window.contains(left)||!window.contains(right))return null;
        return choices.get(0);
    }
    /** Prefer the relative order of already assigned queue files over a blind search direction. */
    private boolean olderDirection(AccessibilityNodeInfo root){
        var rows=RootlessInboxStore.jobs(service);int target=-1;
        for(int i=0;i<rows.length();i++){var row=rows.optJSONObject(i);if(row!=null&&id.equals(row.optString("id"))){target=i;break;}}
        int nearest=-1,distance=Integer.MAX_VALUE;
        if(target>=0)for(int i=0;i<rows.length();i++){
            var row=rows.optJSONObject(i);if(row==null||i==target||!sender.equals(row.optString("sender"))||row.optString("name").isEmpty())continue;
            if(findFiles(root,row.optString("name")).isEmpty())continue;
            int delta=Math.abs(i-target);if(delta<distance){distance=delta;nearest=i;}
        }
        return nearest>=0?target<nearest:namedScrolls<3;
    }
    /** Scroll only a bounded message viewport beneath the verified chat header, never the sidebar. */
    private boolean scrollChat(AccessibilityNodeInfo root,boolean older){
        if(!currentWindow()||!allowed()||!unlocked()||!chatTitle(root,sender))return false;
        Rect area=new Rect();root.getBoundsInScreen(area);Rect header=null;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa"))if(title.isVisibleToUser()&&compact(title.getText()).equals(compact(sender))){header=new Rect();title.getBoundsInScreen(header);break;}
        if(header==null)return false;
        int left=area.left;
        if(header.left>area.left+area.width()/5)left=Math.max(left,header.left-Ui.dp(service,48));
        java.util.List<AccessibilityNodeInfo> candidates=new java.util.ArrayList<>();collectChatScrollers(root,candidates,0);
        AccessibilityNodeInfo selected=null;Rect viewport=null;long selectedArea=0;
        for(var node:candidates){
            Rect b=new Rect();node.getBoundsInScreen(b);
            if(b.left<left||b.top<header.bottom-Ui.dp(service,12)||b.right>area.right+2||b.bottom>area.bottom+2
                    ||b.width()<Ui.dp(service,160)||b.height()<Ui.dp(service,100)||b.centerX()<(left+area.right)/2)continue;
            long size=(long)b.width()*b.height();if(size>selectedArea){selected=node;viewport=b;selectedArea=size;}
        }
        if(selected==null||viewport==null)return false;
        float x=viewport.left+viewport.width()*.7f, middle=viewport.exactCenterY(), step=Math.min(Ui.dp(service,180),viewport.height()*.30f);
        float from=middle+(older?-step/2:step/2),to=middle+(older?step/2:-step/2);
        long now=SystemClock.elapsedRealtime();ownActionUntil=now+1300;touchGuardUntil=now+1600;nextAction=now+1400;chatScrollGesture=true;
        String job=id;Path path=new Path();path.moveTo(x,from);path.lineTo(x,to);
        boolean sent=service.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,400)).build(),new AccessibilityService.GestureResultCallback(){
            @Override public void onCompleted(GestureDescription d){if(id.equals(job))chatScrollGesture=false;}
            @Override public void onCancelled(GestureDescription d){if(id.equals(job)){chatScrollGesture=false;stop("滚动被系统或用户打断，已停止自动处理");}}
        },null);
        if(!sent){chatScrollGesture=false;stop("无法滚动 QQ 聊天，请核对辅助服务后重试");}
        return sent;
    }
    private static void collectChatScrollers(AccessibilityNodeInfo node,java.util.List<AccessibilityNodeInfo> out,int depth){
        if(depth>30||out.size()>60)return;if(node.isVisibleToUser()&&node.isScrollable())out.add(node);
        for(int i=0;i<node.getChildCount();i++){var child=node.getChild(i);if(child!=null)collectChatScrollers(child,out,depth+1);}
    }
    private boolean singleUnassignedMinute(){
        var rows=RootlessInboxStore.jobs(service);for(int i=0;i<rows.length();i++){var row=rows.optJSONObject(i);if(row!=null&&!id.equals(row.optString("id"))&&sender.equals(row.optString("sender"))&&row.optLong("postTime")/60000==noticeTime/60000)return false;}return true;
    }
    private java.util.List<String> timedFileNames(AccessibilityNodeInfo root){
        java.util.List<AccessibilityNodeInfo> labels=new java.util.ArrayList<>();collectText(root,labels,0);
        java.util.List<AccessibilityNodeInfo> files=new java.util.ArrayList<>();java.util.Set<String> seen=new java.util.HashSet<>();
        Rect area=new Rect();root.getBoundsInScreen(area);int chatLeft=area.left;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa")){Rect b=new Rect();title.getBoundsInScreen(b);chatLeft=Math.max(chatLeft,b.left);}
        for(String resource:new String[]{"com.tencent.mobileqq:id/kbs","com.tencent.mobileqq:id/mif"})for(var file:root.findAccessibilityNodeInfosByViewId(resource)){
            if(!file.isVisibleToUser()||file.getText()==null)continue;Rect b=new Rect();file.getBoundsInScreen(b);
            if(b.left<chatLeft||b.centerX()>=(chatLeft+area.right)/2||!seen.add(b.toShortString()+file.getText()))continue;
            int bottom=-1;String clock="";for(var label:labels){Rect t=new Rect();label.getBoundsInScreen(t);if(t.left>chatLeft&&t.bottom<=b.top&&t.bottom>bottom&&label.getText().toString().matches(".*\\d{1,2}[:：]\\d{2}.*")){bottom=t.bottom;clock=label.getText().toString();}}
            if(RootlessClockLabel.matches(clock,noticeTime,System.currentTimeMillis(),java.util.TimeZone.getDefault()))files.add(file);
        }
        files.sort(java.util.Comparator.comparingInt(n->{Rect b=new Rect();n.getBoundsInScreen(b);return b.top;}));
        java.util.List<String> names=new java.util.ArrayList<>();for(var f:files)names.add(f.getText().toString().replace("\n","").trim());return names;
    }
    /** A coalesced notice may represent extra files only when both ends of its batch are visible. */
    private java.util.List<String> recentAnchoredFiles(AccessibilityNodeInfo root){
        String latest=latestConversationName(root);if(latest.isEmpty())return null;
        Rect area=new Rect();root.getBoundsInScreen(area);int chatLeft=area.left;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa")){Rect b=new Rect();title.getBoundsInScreen(b);chatLeft=Math.max(chatLeft,b.left);}
        java.util.List<AccessibilityNodeInfo> cards=new java.util.ArrayList<>();java.util.Set<String> seen=new java.util.HashSet<>();
        for(String resource:new String[]{"com.tencent.mobileqq:id/kbs","com.tencent.mobileqq:id/mif"})for(var file:root.findAccessibilityNodeInfosByViewId(resource)){
            if(!file.isVisibleToUser()||file.getText()==null)continue;Rect b=new Rect();file.getBoundsInScreen(b);
            if(b.left<chatLeft||b.centerX()>=(chatLeft+area.right)/2)continue;
            String label=file.getText().toString().replace("\n","").trim();
            if(!RootlessNotice.validFileName(label)||!seen.add(label))return null;cards.add(file);
        }
        cards.sort(java.util.Comparator.comparingInt(n->{Rect b=new Rect();n.getBoundsInScreen(b);return b.top;}));
        if(cards.size()<2||!latest.equals(cards.get(cards.size()-1).getText().toString().replace("\n","").trim()))return null;
        int anchor=-1;long anchorTime=0;var rows=RootlessInboxStore.jobs(service);
        for(int i=0;i<cards.size()-1;i++){
            String filename=cards.get(i).getText().toString().replace("\n","").trim();
            for(int j=0;j<rows.length();j++){
                var row=rows.optJSONObject(j);if(row==null||!sender.equals(row.optString("sender"))||!filename.equals(row.optString("name")))continue;
                long earlier=row.optLong("postTime");
                // QQ omits intervening time headings for nearby messages. A previously verified
                // file and the exact latest conversation row bound this short, fully visible tail.
                if(earlier/60000<noticeTime/60000&&noticeTime-earlier<=5*60000L&&"handed".equals(row.optString("state"))){anchor=i;anchorTime=earlier;}
            }
        }
        if(anchor<0||cards.size()-anchor-1>10||!RootlessBatchNames.clearAfterAnchor(rows,sender,anchorTime,noticeTime))return null;
        java.util.List<String> names=new java.util.ArrayList<>();
        for(int i=anchor+1;i<cards.size();i++)names.add(cards.get(i).getText().toString().replace("\n","").trim());
        return names;
    }
    /** Visible timestamp boundary plus the exact latest conversation file. */
    private boolean completeMinuteBlock(AccessibilityNodeInfo root,java.util.List<String> names){
        if(names.size()<2||names.size()>10||!names.get(names.size()-1).equals(latestConversationName(root)))return false;
        var first=findFiles(root,names.get(0));if(first.size()!=1)return false;
        Rect firstBounds=new Rect();first.get(0).getBoundsInScreen(firstBounds);
        java.util.List<AccessibilityNodeInfo> labels=new java.util.ArrayList<>();collectText(root,labels,0);
        Rect heading=null;int chatLeft=0;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa")){Rect b=new Rect();title.getBoundsInScreen(b);chatLeft=Math.max(chatLeft,b.left);}
        for(var label:labels){Rect b=new Rect();label.getBoundsInScreen(b);
            if(b.left>chatLeft&&b.bottom<=firstBounds.top&&(heading==null||b.bottom>heading.bottom)
                &&RootlessClockLabel.matches(label.getText().toString(),noticeTime,System.currentTimeMillis(),java.util.TimeZone.getDefault()))heading=b;
        }
        if(heading==null)return false;
        // A previously queued file from an older minute proves the top boundary is in view.
        var rows=RootlessInboxStore.jobs(service);
        for(int i=0;i<rows.length();i++){
            var row=rows.optJSONObject(i);if(row==null||!sender.equals(row.optString("sender"))||row.optString("name").isEmpty()
                ||row.optLong("postTime")/60000>=noticeTime/60000)continue;
            var prior=findFiles(root,row.optString("name"));if(prior.size()!=1)continue;
            Rect b=new Rect();prior.get(0).getBoundsInScreen(b);if(b.bottom<=heading.top)return true;
        }
        return false;
    }
    private void tap(AccessibilityNodeInfo node){
        if(!currentWindow()||!allowed()||!unlocked()){stop("界面或开关已变化，已停止点击");return;}
        long now=SystemClock.elapsedRealtime();ownActionUntil=now+1000;nextAction=now+1100;
        Rect rect=new Rect();node.getBoundsInScreen(rect);if(rect.isEmpty()||!node.isVisibleToUser()){stop("目标控件不可见，已停止");return;}
        Path path=new Path();path.moveTo(rect.exactCenterX(),rect.exactCenterY());
        boolean sent=service.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,60)).build(),new AccessibilityService.GestureResultCallback(){@Override public void onCancelled(GestureDescription d){stop("点击被系统或用户打断，已停止自动处理");}},null);
        if(!sent)stop("无法执行系统辅助点击，请检查辅助服务权限");
    }
    private static boolean actionWindow(AccessibilityWindowInfo window){return window.getType()==AccessibilityWindowInfo.TYPE_APPLICATION||window.getType()==AccessibilityWindowInfo.TYPE_SYSTEM;}
    private void setFront(String pkg,int window,long now){
        if((!front.equals(pkg)||frontWindow!=window)&&id.isEmpty())lastInput=now;
        front=pkg;frontWindow=window;
    }
    /** Active window roots, not late animation/IME events, decide where a tick may act. */
    private boolean refreshFront(long now){
        for(var window:service.getWindows()){
            if(!window.isActive()||!actionWindow(window))continue;
            // Querying our own UI root from this UI thread can deadlock its accessibility reply.
            if(ownWindows.contains(window.getId())){setFront(service.getPackageName(),window.getId(),now);return true;}
            var root=window.getRoot();if(root==null||root.getPackageName()==null)continue;
            String pkg=root.getPackageName().toString();if(pkg.isEmpty())continue;
            setFront(pkg,window.getId(),now);return true;
        }
        return false;
    }
    private boolean currentWindow(){for(var window:service.getWindows())if(window.isActive()&&window.getId()==frontWindow&&actionWindow(window))return true;return false;}
    private AccessibilityNodeInfo externalRoot(){
        for(var window:service.getWindows())if(window.isActive()
                &&(window.getId()==frontWindow||(front.equals("com.tencent.mobileqq")&&"QQ".contentEquals(window.getTitle()==null?"":window.getTitle())))
                &&(window.getType()==AccessibilityWindowInfo.TYPE_APPLICATION||window.getType()==AccessibilityWindowInfo.TYPE_SYSTEM)){
            frontWindow=window.getId();return window.getRoot();
        }
        return null;
    }
    private static String compact(CharSequence s){return s==null?"":s.toString().replaceAll("\\s+","");}
    private static AccessibilityNodeInfo find(AccessibilityNodeInfo root,String text,boolean partial){return find(root,compact(text),partial,0);}
    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n,String text,boolean partial,int depth){if(depth>30)return null;String a=compact(n.getText()),b=compact(n.getContentDescription());if(n.isVisibleToUser()&&(partial?(a.contains(text)||b.contains(text)):(a.equals(text)||b.equals(text))))return n;for(int i=0;i<n.getChildCount();i++){var c=n.getChild(i);if(c!=null){var result=find(c,text,partial,depth+1);if(result!=null)return result;}}return null;}
    private static boolean chatTitle(AccessibilityNodeInfo root,String sender){for(var n:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa"))if(compact(n.getText()).equals(compact(sender)))return true;return false;}
    private static java.util.List<AccessibilityNodeInfo> findFiles(AccessibilityNodeInfo root,String name){
        java.util.List<AccessibilityNodeInfo> result=new java.util.ArrayList<>();Rect area=new Rect();root.getBoundsInScreen(area);int left=area.left;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa")){Rect b=new Rect();title.getBoundsInScreen(b);left=Math.max(left,b.left);}
        for(String id:new String[]{"com.tencent.mobileqq:id/kbs","com.tencent.mobileqq:id/mif"})for(var n:root.findAccessibilityNodeInfosByViewId(id))if(n.isVisibleToUser()&&n.getText()!=null&&n.getText().toString().replace("\r","").replace("\n","").trim().equals(name)){Rect b=new Rect();n.getBoundsInScreen(b);if(b.left>=left&&b.centerX()<(left+area.right)/2)result.add(n);}
        return result;
    }
    private String latestConversationName(AccessibilityNodeInfo root){
        String found="";int count=0;
        for(var row:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/aua"))if(row.isVisibleToUser()&&row.getContentDescription()!=null){
            String label=RootlessChatNotice.fileName(row.getContentDescription().toString(),sender,noticeTime,System.currentTimeMillis(),java.util.TimeZone.getDefault());
            if(!label.isEmpty()){count++;found=label;}
        }
        return count==1?found:"";
    }
    private AccessibilityNodeInfo latestTimedFile(AccessibilityNodeInfo root){
        java.util.List<AccessibilityNodeInfo> files=new java.util.ArrayList<>();
        java.util.Set<String> seen=new java.util.HashSet<>();
        Rect window=new Rect();root.getBoundsInScreen(window);int chatLeft=window.left;
        for(var title:root.findAccessibilityNodeInfosByViewId("com.tencent.mobileqq:id/3xa")){Rect b=new Rect();title.getBoundsInScreen(b);chatLeft=Math.max(chatLeft,b.left);}
        for(String resource:new String[]{"com.tencent.mobileqq:id/kbs","com.tencent.mobileqq:id/mif"})for(var node:root.findAccessibilityNodeInfosByViewId(resource)){
            if(!node.isVisibleToUser()||node.getText()==null)continue;
            String label=node.getText().toString().replace("\n","").trim();Rect b=new Rect();node.getBoundsInScreen(b);
            if(InboxFiles.mime(label)!=null&&b.left>=chatLeft&&b.centerX()<(chatLeft+window.right)/2&&seen.add(b.toShortString()+label))files.add(node);
        }
        if(files.isEmpty())return null;
        files.sort(java.util.Comparator.comparingInt(n->{Rect b=new Rect();n.getBoundsInScreen(b);return b.top;}));
        var latest=files.get(files.size()-1);Rect last=new Rect();latest.getBoundsInScreen(last);
        java.util.List<AccessibilityNodeInfo> labels=new java.util.ArrayList<>();collectText(root,labels,0);
        int matchedBottom=-1;String nearestTime="";long wall=System.currentTimeMillis();
        for(var label:labels){Rect b=new Rect();label.getBoundsInScreen(b);
            if(b.left>chatLeft&&b.bottom<=last.top&&b.bottom>matchedBottom
                &&label.getText().toString().matches(".*\\d{1,2}[:：]\\d{2}.*")){matchedBottom=b.bottom;nearestTime=label.getText().toString();}
        }
        if(matchedBottom<0||!RootlessClockLabel.matches(nearestTime,noticeTime,wall,java.util.TimeZone.getDefault()))return null;
        int count=0;for(var file:files){Rect b=new Rect();file.getBoundsInScreen(b);if(b.top>=matchedBottom)count++;}
        return count==1?latest:null;
    }
    private static void collectText(AccessibilityNodeInfo node,java.util.List<AccessibilityNodeInfo> out,int depth){
        if(depth>30||out.size()>400)return;if(node.isVisibleToUser()&&node.getText()!=null)out.add(node);
        for(int i=0;i<node.getChildCount();i++){var child=node.getChild(i);if(child!=null)collectText(child,out,depth+1);}
    }
    private static AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n){if(n.isVisibleToUser()&&n.isScrollable())return n;for(int i=0;i<n.getChildCount();i++){var c=n.getChild(i);if(c!=null){var found=scrollable(c);if(found!=null)return found;}}return null;}
}
