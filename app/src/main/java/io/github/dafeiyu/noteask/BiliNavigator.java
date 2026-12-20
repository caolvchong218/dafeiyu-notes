package io.github.dafeiyu.noteask;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Rect;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Resolve a small, verified page using only the foreground Bilibili client's visible search results. */
final class BiliNavigator {
    private static final String APP="tv.danmaku.bili", ID=APP+":id/";
    private static final int SIZE=3;
    private static final Pattern BV=Pattern.compile("^(BV[A-Za-z0-9]{10})(?=[\\s\\p{Z}])");
    private static final Pattern PUNCT=Pattern.compile("[\\p{P}\\p{Z}\\s]+");
    private enum Step { NEW, LIST, DETAIL, INTRO, BACK, DONE, STOP }
    private final NoteinAccessService service;
    private final String query;
    private final int page;
    private final boolean exact;
    private final List<BiliSearch.Hit> hits=new ArrayList<>();
    private final HashMap<String,Integer> ranks=new HashMap<>();
    private final Set<String> opened=new HashSet<>();
    private Step step=Step.NEW;
    private long entered,after;
    private String title;
    private int scrolls,stalled;
    private boolean paused, canContinue;
    private BiliSearch.Page result;
    long gestureUntil; // No coordinate gestures are needed for native clickable video cards.

    BiliNavigator(NoteinAccessService service,String query,int page,boolean exact){
        this.service=service;this.query=query;this.page=page;this.exact=exact;
    }
    String phase(){
        return switch(step){
            case NEW,LIST -> "正在核对 B 站搜索结果";
            case DETAIL -> "正在核对视频详情";
            case INTRO -> "正在读取视频编号";
            case BACK -> "正在返回搜索列表";
            case DONE -> "B 站搜索完成";
            case STOP -> "B 站搜索已停止";
        };
    }
    static String normalize(String s){
        return PUNCT.matcher(Normalizer.normalize(s,Normalizer.Form.NFKC)).replaceAll("");
    }
    static String videoId(String s){
        if(s==null)return null;
        var match=BV.matcher(s);
        return match.find()?match.group(1):null;
    }
    static boolean validQuery(String s){
        return s!=null&&!s.trim().isEmpty()&&s.codePointCount(0,s.length())<=80
            &&s.codePoints().noneMatch(c->Character.isISOControl(c)||c>=0xd800&&c<=0xdfff||c==0x2028||c==0x2029);
    }
    private static void require(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    private void awake()throws IOException{
        require(service.getSystemService(PowerManager.class).isInteractive()
                &&!service.getSystemService(KeyguardManager.class).isKeyguardLocked(),"屏幕已锁定，B 站搜索停止");
    }
    private void go(Step next,long delay){
        step=next;entered=SystemClock.elapsedRealtime();after=entered+delay;
    }
    void start()throws IOException{
        require(step==Step.NEW,"B 站搜索已经启动");
        step=Step.STOP;
        require(validQuery(query)&&page>=1&&page<=1000&&(!exact||!normalize(query).isEmpty()),"B 站搜索词或页码无效");
        awake();
        try{
            service.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("bilibili://search?keyword="+Uri.encode(query)))
                    .setPackage(APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            go(Step.LIST,700);
        }catch(RuntimeException e){throw new IOException("请安装并打开官方哔哩哔哩客户端");}
    }
    BiliSearch.Page tick(AccessibilityNodeInfo root)throws IOException{
        if(step==Step.DONE)return result;
        require(step!=Step.NEW&&step!=Step.STOP,"B 站搜索未启动或已停止");
        long now=SystemClock.elapsedRealtime();
        if(now<after)return null;
        try{
            awake();
            if(now-entered>12500){
                // A slow or incompatible detail page does not invalidate the other search rows.
                if(!hits.isEmpty())return finish(canContinue);
                throw new IOException(phase()+"超时，请检查 B 站客户端");
            }
            if(root==null)return null;
            require(APP.equals(str(root.getPackageName())),"已离开 B 站客户端，搜索停止");
            switch(step){
                case LIST,BACK -> {return list(root,now-entered);}
                case DETAIL,INTRO -> {return detail(root,now-entered);}
                default -> throw new IOException("B 站搜索状态异常");
            }
        }catch(IOException e){step=Step.STOP;throw e;}
        catch(RuntimeException e){String text=phase()+"时界面已变化";step=Step.STOP;throw new IOException(text);}
    }

    static boolean hasLaterPage(boolean exact, int page, int ranked, boolean scrollable){
        return !exact && page >= 1 && page < 1000 && (ranked > page * SIZE || scrollable);
    }
    private BiliSearch.Page finish(boolean more){
        step=Step.DONE;result=new BiliSearch.Page(hits,!exact&&page<1000&&more);return result;
    }
    private static String str(CharSequence value){return value==null?"":value.toString();}
    // The client renders icon placeholders as leading spaces before some detail titles.
    private static String text(AccessibilityNodeInfo n){return str(n.getText()).trim();}
    private static boolean visible(AccessibilityNodeInfo n){
        return n!=null&&n.isVisibleToUser()&&APP.equals(str(n.getPackageName()));
    }
    private static List<AccessibilityNodeInfo> all(AccessibilityNodeInfo n,String id){
        List<AccessibilityNodeInfo> out=new ArrayList<>();
        for(var item:n.findAccessibilityNodeInfosByViewId(ID+id))if(visible(item))out.add(item);
        return out;
    }
    private static AccessibilityNodeInfo one(AccessibilityNodeInfo n,String id){
        var found=all(n,id);return found.size()==1?found.get(0):null;
    }
    private static boolean has(AccessibilityNodeInfo n,String id,String label){
        for(var item:all(n,id))if(label.equals(text(item)))return true;
        return false;
    }
    private void active(AccessibilityNodeInfo n)throws IOException{
        require(n.refresh()&&visible(n)&&n.isEnabled(),"B 站控件已失效");
        for(var w:service.getWindows())if(w.isActive()&&w.getId()==n.getWindowId())return;
        throw new IOException("B 站活动窗口已切换");
    }
    private static final class Card {
        final AccessibilityNodeInfo row;
        final String title,key;
        final Rect bounds=new Rect();
        Card(AccessibilityNodeInfo row,String title,String up){
            this.row=row;this.title=title;key=title+'\u0000'+up;row.getBoundsInScreen(bounds);
        }
    }
    private static Card card(AccessibilityNodeInfo title){
        if(text(title).trim().isEmpty())return null;
        var row=title.getParent();
        for(int i=0;i<7&&row!=null;i++,row=row.getParent()){
            if(row.isScrollable())break;
            if(!visible(row)||!row.isClickable()||!str(row.getViewIdResourceName()).isEmpty())continue;
            var label=one(row,"title");
            var up=one(row,"upuser");
            if(label==null||!title.equals(label)||up==null||one(row,"cover")==null||one(row,"play_num")==null)continue;
            for(var badge:row.findAccessibilityNodeInfosByText("广告"))
                if(visible(badge)&&"广告".equals(text(badge)))return null;
            return new Card(row,text(title),text(up));
        }
        return null;
    }
    private static AccessibilityNodeInfo listOf(AccessibilityNodeInfo row){
        for(int i=0;i<12&&row!=null;i++,row=row.getParent()){
            if(visible(row)&&row.isScrollable()&&(ID+"recycler_view").equals(row.getViewIdResourceName()))return row;
        }
        return null;
    }
    private BiliSearch.Page list(AccessibilityNodeInfo root,long elapsed)throws IOException{
        var header=one(root,"search_fake_text");
        if(header==null||!query.equals(text(header)))return null;
        if(exact&&step==Step.BACK)return finish(false);
        List<Card> cards=new ArrayList<>();
        for(var t:all(root,"title")){
            Card c=card(t);
            if(c!=null)cards.add(c);
        }
        if(cards.isEmpty()){
            if(elapsed>=6000)return finish(false);
            return null;
        }
        cards.sort(Comparator.comparingInt((Card c)->c.bounds.top).thenComparingInt(c->c.bounds.left));
        int before=ranks.size(),offset=(page-1)*SIZE;
        Card pick=null;
        for(Card c:cards){
            if(exact){
                if(!normalize(query).equals(normalize(c.title)))continue;
                if(pick!=null)return finish(false);
                pick=c;
            }else{
                int rank=ranks.computeIfAbsent(c.key,k->ranks.size());
                if(rank>=offset&&rank<offset+SIZE&&!opened.contains(c.key)&&pick==null)pick=c;
            }
        }
        var list=listOf(cards.get(0).row);
        boolean canScroll=list!=null&&list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        canContinue=hasLaterPage(exact,page,ranks.size(),canScroll);
        if(pick!=null){
            active(header);active(pick.row);
            var current=one(pick.row,"title");
            var up=one(pick.row,"upuser");
            require(query.equals(text(header))&&current!=null&&up!=null&&pick.title.equals(text(current))
                    &&pick.key.equals(text(current)+'\u0000'+text(up))&&pick.row.isClickable()
                    &&one(pick.row,"cover")!=null&&one(pick.row,"play_num")!=null,"搜索结果已变化，未打开视频");
            title=pick.title;opened.add(pick.key);paused=false;
            require(pick.row.performAction(AccessibilityNodeInfo.ACTION_CLICK),"B 站结果行暂时不可打开");
            go(Step.DETAIL,340);return null;
        }
        if(exact)return finish(false);
        if(opened.size()>=SIZE||ranks.size()>offset+SIZE)return finish(canContinue);
        if(!canScroll||scrolls>=24)return finish(false);
        stalled=ranks.size()>before||step==Step.BACK?0:stalled+1;
        if(stalled>=3)return finish(false);
        active(header);active(list);
        require(query.equals(text(header))&&list.isScrollable(),"B 站搜索列表已变化");
        if(!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return finish(false);
        scrolls++;go(Step.LIST,750);return null;
    }
    private BiliSearch.Page detail(AccessibilityNodeInfo root,long elapsed)throws IOException{
        if(one(root,"fl_intro_container")==null||!has(root,"tab_title","简介"))return null;
        AccessibilityNodeInfo label=null;
        for(var candidate:all(root,"title"))if(title.equals(text(candidate))){
            require(label==null,"视频详情中存在多个同名标题");label=candidate;
        }
        if(label==null)return null;
        active(label);
        require(title.equals(text(label)),"视频标题已改变");
        pauseMatchingVideo();
        if(step==Step.DETAIL&&all(root,"desc").stream().noneMatch(n->videoId(text(n))!=null)){
            var expand=label.getParent();
            for(int i=0;i<6&&expand!=null;i++,expand=expand.getParent()){
                if(!visible(expand)||!expand.isClickable()||one(expand,"arrow")==null)continue;
                if(!expander(str(expand.getContentDescription()),title))continue;
                active(expand);
                require(expander(str(expand.getContentDescription()),title)
                        &&expand.performAction(AccessibilityNodeInfo.ACTION_CLICK),"无法展开视频简介");
                go(Step.INTRO,300);return null;
            }
            if(elapsed<2400)return null;
        }else{
            String found=null;
            for(var n:all(root,"desc")){
                String id=videoId(text(n));if(id==null)continue;
                require(found==null||found.equals(id),"视频简介编号不唯一");found=id;
            }
            if(found==null&&elapsed<2000)return null;
            if(found!=null){
                boolean duplicate=false;
                for(var h:hits)if(found.equals(h.id))duplicate=true;
                if(!duplicate)hits.add(new BiliSearch.Hit(found,title));
            }
        }
        active(label);
        require(title.equals(text(label))&&service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK),
                "无法从视频详情返回搜索结果");
        go(Step.BACK,570);return null;
    }
    static boolean expander(String description,String title){
        return description.equals(title+"，展开")||description.endsWith("，"+title+"，展开");
    }
    private void pauseMatchingVideo(){
        if(paused)return;
        try{
            var manager=service.getSystemService(MediaSessionManager.class);
            MediaController match=null;
            for(var media:manager.getActiveSessions(new ComponentName(service,RootlessQqNotifications.class))){
                if(!APP.equals(media.getPackageName()))continue;
                var meta=media.getMetadata();var state=media.getPlaybackState();
                if(meta==null||!title.equals(meta.getString(MediaMetadata.METADATA_KEY_TITLE))||state==null
                        ||state.getState()!=PlaybackState.STATE_PLAYING||(state.getActions()&PlaybackState.ACTION_PAUSE)==0)continue;
                if(match!=null)return;
                match=media;
            }
            if(match!=null){match.getTransportControls().pause();paused=true;}
        }catch(RuntimeException ignored){/* No session access or no reliable target. Never dispatch a global key. */}
    }
}
