package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

public final class DeskActivity extends WhaleUi {
    FrameLayout screen,desk,aiWindow;
    LinearLayout column,top,penBar,tabs,strip,panes;
    HorizontalScrollView tabsScroll,toolsScroll;
    FrameLayout tabArea;
    TextView zoomText;
    final Map<PaperViewport,FrameLayout> holders=new LinkedHashMap<>();
    final Map<PaperViewport,PageHandle> handles=new LinkedHashMap<>();
    final Map<String,Book> titles=new LinkedHashMap<>();
    final ArrayDeque<String> backstack=new ArrayDeque<>(),forward=new ArrayDeque<>();
    PaperViewport primary,secondary,active;
    DeskAi ai;
    DeskTools tools;
    DeskNavigator navigator;
    ExportHub export;
    View divider,handle,resize,openBar,loading;
    Symbol undoButton,redoButton,bookButton,aiButton,layoutSymbol,zoomLock,focusZoomLock,focusToolsButton,focusAiButton,focusUndo;
    TextView undoLabel;
    TextView layoutValue;
    DeskChapters chapters;
    boolean restoreAi,focusWriting;
    int closeAfterOpen=-1;
    LinearLayout bubble;
    PaperViewport popupOwner;
    boolean aiVisible,floating,minimal,dragging,ready;
    boolean conversationOnly;
    private String resumeFocus;
    private DeskSession opening;
    private String pageBook,pageId;
    float ratio=.347f,split=.5f,fx,fy,fw,fh;
    int oldWidth,oldHeight;
    String mainId,secondId;
    Bundle restored;
    final Handler main=new Handler(Looper.getMainLooper());
    private int generation;
    private final Runnable hideBadge=()->{if(zoomText!=null)zoomText.animate().alpha(0).setDuration(175).start();};
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);restored=saved;export=new ExportHub(this);tools=new DeskTools(this);navigator=new DeskNavigator(this);
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){backFromDesk();}
        });
        screen=new FrameLayout(this);screen.setBackgroundColor(base);column=col();screen.addView(column,new FrameLayout.LayoutParams(-1,-1));
        top=pad(row(),7,2,8,2);top.setBackgroundColor(white);column.addView(top,-1,dp(48));
        penBar=pad(row(),8,0);penBar.setBackgroundColor(white);column.addView(penBar,-1,dp(46));
        desk=new FrameLayout(this);column.addView(desk,new LinearLayout.LayoutParams(-1,0,1));
        panes=row();desk.addView(panes,new FrameLayout.LayoutParams(-1,-1));
        divider=new View(this);divider.setBackgroundColor(stroke);desk.addView(divider,new FrameLayout.LayoutParams(dp(1),-1));
        aiWindow=new FrameLayout(this);aiWindow.setBackgroundColor(white);desk.addView(aiWindow,new FrameLayout.LayoutParams(dp(350),-1));
        handle=icon("grip-vertical","调整伴读宽度",muted,14,null);
        handle.setBackground(panel(white,14));handle.setElevation(dp(2));desk.addView(handle,new FrameLayout.LayoutParams(dp(19),dp(48)));
        resize=icon("grip-horizontal","调整悬浮伴读大小",muted,17,null);resize.setBackground(bg(soft,8));
        desk.addView(resize,new FrameLayout.LayoutParams(dp(50),dp(15)));
        handle.setOnTouchListener(drag(0));resize.setOnTouchListener(drag(2));
        zoomText=pad(text("",12,Color.WHITE,true),13,6);zoomText.setBackground(bg(0xc9283345,16));zoomText.setAlpha(0);
        var zoomLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);zoomLp.topMargin=dp(10);desk.addView(zoomText,zoomLp);
        var quiet=pad(row(),3,2);openBar=quiet;quiet.setBackground(panel(white,17));quiet.setElevation(dp(3));
        tool(quiet,"minimize-2","退出专注模式",()->minimal(false));
        focusToolsButton=tool(quiet,"pen-line","显示或收起书写工具",()->{
            focusWriting=!focusWriting;applyReadingBars();
        });
        tool(quiet,"scaling","布局与缩放",()->{if(active!=null)tools.layout(active);});
        focusZoomLock=tool(quiet,"lock-open","锁定缩放",this::toggleZoomLock);
        focusUndo=tool(quiet,"undo-2","撤销上一步",()->historyStep(false));
        focusAiButton=tool(quiet,"sparkles","伴读",()->{if(aiVisible)hideAi();else showAi(false);});
        openBar.setVisibility(View.GONE);
        var openLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);openLp.setMargins(dp(10),dp(10),0,0);desk.addView(openBar,openLp);
        loading=new ProgressBar(this);desk.addView(loading,new FrameLayout.LayoutParams(dp(35),dp(35),Gravity.CENTER));
        ratio=options.getFloat("aiRatio",.347f);split=options.getFloat("split",.5f);aiVisible=options.getBoolean("aiDefault",true);
        floating=options.getBoolean("floatChat",false);
        if(saved!=null){aiVisible=saved.getBoolean("aiVisible");floating=saved.getBoolean("floating");minimal=saved.getBoolean("minimal");restoreAi=saved.getBoolean("restoreAi");focusWriting=saved.getBoolean("focusWriting");}
        conversationOnly=saved==null?BookContinuity.TALK.equals(getIntent().getAction()):saved.getBoolean("conversationOnly");
        if(conversationOnly)aiVisible=true;
        divider.setVisibility(View.GONE);handle.setVisibility(View.GONE);resize.setVisibility(View.GONE);aiWindow.setVisibility(View.GONE);
        desk.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)layoutDesk();});
        setContentView(screen);WindowCompat.setDecorFitsSystemWindows(getWindow(),true);
        ViewCompat.setOnApplyWindowInsetsListener(screen,(v,insets)->{
            var system=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            var ime=insets.getInsets(WindowInsetsCompat.Type.ime());
            if(Build.VERSION.SDK_INT>=35)v.setPadding(system.left,system.top,system.right,Math.max(system.bottom,ime.bottom));
            return insets;
        });
        // Android recreation always restores the live desk, even in close-on-exit mode.
        DeskSession session;
        if(saved!=null&&saved.containsKey(DeskSession.KEY))session=DeskSession.decode(saved.getString(DeskSession.KEY));
        else if(saved!=null&&saved.getStringArrayList("visibleTabs")!=null)
            session=new DeskSession(saved.getStringArrayList("visibleTabs"),saved.getString("primary"),saved.getString("secondary"),saved.getString("focus"));
        else session=DeskSession.load(options).select(getIntent().getStringExtra("id"));
        if(saved==null)requestPage(getIntent());
        else{pageBook=saved.getString("pageBook");pageId=saved.getString("pageId");}
        restoreTabs(session);
    }
    // An explicit page belongs to a book, not to the first pane that finishes loading.
    private void requestPage(Intent intent){
        pageId=intent.getStringExtra("page");
        pageBook=pageId==null?null:intent.getStringExtra("id");
        intent.removeExtra("page");
    }
    private void jumpRequested(PaperViewport paper){
        if(paper.closed||!paper.doc.book.id.equals(pageBook)||pageId==null)return;
        if(!paper.initialized){
            paper.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                    if(!paper.initialized&&!paper.closed)return;
                    v.removeOnLayoutChangeListener(this);
                    jumpRequested(paper);
                }
            });
            return;
        }
        int page=paper.doc.number(pageId);
        pageBook=pageId=null;
        if(page>=0)paper.jump(page,false);
    }
    private void restoreTabs(DeskSession session){
        opening=session;
        int job=++generation;
        loading.setVisibility(View.VISIBLE);
        Shelf.IO.execute(()->{
            var available=new LinkedHashMap<String,Book>();
            for(String id:session.tabs)try{
                var b=Book.open(this,id);
                if(!b.trashed())available.put(id,b);
            }catch(IOException ignored){}
            runOnUiThread(()->{
                if(job!=generation||isDestroyed()||isFinishing())return;
                titles.clear();titles.putAll(available);
                opening=session.retain(available.keySet());
                if(!available.containsKey(pageBook))pageBook=pageId=null;
                if(opening.primary==null){info("文档已移除或无法读取");finish();return;}
                mainId=opening.primary;secondId=opening.secondary;resumeFocus=opening.focus;
                open(mainId,false,null);
            });
        });
    }
    private DeskSession snapshot(){
        if(!ready)return opening;
        return new DeskSession(titles.keySet(),mainId,secondary==null?secondId:secondary.doc.book.id,
                resumeFocus!=null?resumeFocus:active.doc.book.id);
    }
    private void saveTabs(){
        if(ready&&!isFinishing())snapshot().save(options,true);
    }
    @Override public void finish(){
        DeskSession state=snapshot();
        if(!isFinishing()&&options!=null&&state!=null)state.save(options,false);
        super.finish();
    }
    static Intent read(android.content.Context c,String id){
        return new Intent(c,DeskActivity.class).setAction(Intent.ACTION_VIEW).putExtra("id",id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    }
    private void backToLibrary(){
        if(isTaskRoot())startActivity(new Intent(this,LibraryActivity.class));
        finish();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        boolean talk=BookContinuity.TALK.equals(intent.getAction());
        if(!talk&&!Intent.ACTION_VIEW.equals(intent.getAction()))return;
        String id=intent.getStringExtra("id");if(!Book.validId(id))return;
        requestPage(intent);
        boolean pendingRight=ready&&id.equals(secondId);
        hideKeyboard();hideBubble(null);if(ai!=null)ai.save();
        generation++;loading.setVisibility(View.GONE);secondId=null;resumeFocus=null;
        if(!talk&&conversationOnly){conversationOnly=false;minimal(minimal);}
        conversationOnly=talk;if(talk)aiVisible=true;
        boolean found=false;
        for(var v:holders.keySet())if(id.equals(v.doc.book.id)){active(v);found=true;break;}
        if(!ready){restoreTabs(opening.select(id));return;}
        if(found){jumpRequested(active);saveTabs();BookContinuity.touch(this,active.doc.book);if(aiVisible)showAi(false);layoutDesk();}
        else{
            if(pendingRight){secondId=id;resumeFocus=id;}
            open(id,pendingRight,null);
        }
    }
    void expandConversation(){
        if(active==null)return;
        hideKeyboard();hideBubble(null);conversationOnly=true;showAi(false);
    }
    void returnToPage(){
        if(!conversationOnly)return;
        conversationOnly=false;hideKeyboard();minimal(minimal);layoutDesk();
        if(active!=null){BookContinuity.touch(this,active.doc.book);active.requestFocus();}
        if(ai!=null)ai.renderSoon();
    }
    void chooseConversation(){
        hideKeyboard();
        Shelf.IO.execute(()->{
            var books=BookContinuity.recent(this);
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                var m=menu("文档对话");
                for(var b:books){
                    boolean selected=active!=null&&b.id.equals(active.doc.book.id);
                    String folder=b.data.optString("folder","");
                    String where=(folder.isEmpty()?"":folder+"  ·  ")+"第 "+(b.data.optInt("current")+1)+" 页";
                    m.option(selected?"check":"book-open",b.title(),where,()->{if(!selected)open(b.id,active==secondary&&secondary!=null,null);});
                }
                m.divider().option("files","打开资料库",this::backToLibrary).show();
            });
        });
    }
    private void open(String id,boolean asSecond,String targetPage){
        if(id==null||!Book.validId(id)){info("无法打开笔记");if(primary==null)finish();return;}
        if(ready&&pageBook!=null&&!id.equals(pageBook)&&!pageBook.equals(mainId)
                &&(secondary==null||!pageBook.equals(secondary.doc.book.id)))pageBook=pageId=null;
        if(ready&&(!asSecond||!id.equals(secondId))){secondId=null;resumeFocus=null;}
        for(var view:holders.keySet())if(view.doc.book.id.equals(id)){
            generation++;loading.setVisibility(View.GONE);active(view);if(targetPage!=null)view.jump(view.doc.number(targetPage),true);return;
        }
        int job=++generation;loading.setVisibility(View.VISIBLE);
        if(asSecond&&secondary!=null)secondary.save();else if(!asSecond&&primary!=null)primary.save();
        Shelf.IO.execute(()->{
            DeskBook doc;
            try{
                Book b=Book.open(this,id);if(b.trashed())throw new IOException("这份笔记已在回收站中");
                doc=new DeskBook(this,b,msg->runOnUiThread(()->info(msg)));
            }catch(Exception|OutOfMemoryError e){
                runOnUiThread(()->{
                    if(job!=generation||isDestroyed()||isFinishing())return;
                    loading.setVisibility(View.GONE);info("文档读取失败，原件仍在资料库");
                    if(id.equals(pageBook))pageBook=pageId=null;
                    secondId=null;resumeFocus=null;
                    if(primary==null||!titles.containsKey(primary.doc.book.id)){
                        // A damaged active document must not block access to the other tabs.
                        titles.remove(id);
                        opening=snapshot().retain(titles.keySet());
                        if(opening.primary==null)finish();
                        else open(opening.primary,false,null);
                    }else saveTabs();
                });return;
            }
            runOnUiThread(()->{
                if(job!=generation||isDestroyed()||isFinishing()){doc.close();return;}
                loading.setVisibility(View.GONE);attach(doc,asSecond);
                var v=asSecond?secondary:primary;
                if(closeAfterOpen==job){closeAfterOpen=-1;keepOnly(v);}
                jumpRequested(v);
                if(targetPage!=null){int page=doc.number(targetPage);if(page>=0)v.post(()->v.jump(page,false));}
                if(!asSecond&&secondId!=null&&!secondId.equals(mainId)&&secondary==null)open(secondId,true,null);
            });
        });
    }
    void attach(DeskBook doc,boolean right){
        hideBubble(null);if(right&&primary==null)right=false;
        if(right)release(secondary);else release(primary);
        var surface=new FrameLayout(this);var paper=new PaperViewport(this,doc);var tab=new PageHandle(paper);
        surface.addView(paper,new FrameLayout.LayoutParams(-1,-1));surface.addView(tab,new FrameLayout.LayoutParams(-1,-1));
        holders.put(paper,surface);handles.put(paper,tab);
        if(right)secondary=paper;else{primary=paper;mainId=doc.book.id;getIntent().putExtra("id",mainId);}
        titles.put(doc.book.id,doc.book);
        active=paper;
        if(right&&resumeFocus!=null&&primary!=null&&resumeFocus.equals(primary.doc.book.id))active=primary;
        if(right||secondId==null){secondId=null;resumeFocus=null;}
        BookContinuity.touch(this,active.doc.book);
        if(secondary!=null&&aiVisible&&sw()<1080)floating=true;
        assemblePanes();ready=true;opening=null;saveTabs();configureBars();minimal(minimal);
        if(aiVisible)showAi(false);else{if(ai!=null)ai.bind(active);layoutDesk();}
        desk.post(this::layoutDesk);main.postDelayed(()->{if(!paper.closed)paper.save();},480);
    }
    void assemblePanes(){
        panes.removeAllViews();if(primary==null)return;
        panes.addView(holders.get(primary),new LinearLayout.LayoutParams(0,-1,secondary==null?1:split));
        if(secondary!=null){
            var sash=icon("grip-vertical","调整两篇笔记宽度",muted,13,null);sash.setBackgroundColor(white);
            sash.setOnTouchListener(drag(3));panes.addView(sash,dp(15),-1);
            panes.addView(holders.get(secondary),new LinearLayout.LayoutParams(0,-1,1-split));
        }
    }
    void release(PaperViewport v){
        if(v==null)return;
        if(v.doc.book.id.equals(pageBook))pageBook=pageId=null;
        if(ai!=null&&ai.paper==v)ai.save();
        var surface=holders.remove(v);handles.remove(v);if(surface!=null)panes.removeView(surface);v.close();
    }
    void closeSecond(){
        if(secondary==null)return;
        release(secondary);secondary=null;active=primary;saveTabs();BookContinuity.touch(this,active.doc.book);assemblePanes();configureBars();if(ai!=null)ai.bind(active);layoutDesk();
    }
    void readOther(Book book,boolean side){open(book.id,side,null);}
    void linked(String id,String page){
        if(id.equals(active.doc.book.id)){int p=active.doc.number(page);if(p>=0)active.jump(p,true);else info("目标页面已移除");}
        else{remember(active);open(id,secondary!=null&&active==secondary,page);}
    }
    void active(PaperViewport paper){
        if(active==paper||paper==null||paper.closed)return;
        hideBubble(null);active=paper;saveTabs();BookContinuity.touch(this,active.doc.book);if(ai!=null)ai.bind(active);configureBars();
    }
    void configureBars(){
        top.removeAllViews();if(active==null)return;
        tool(top,"chevron-left","返回资料库",this::backToLibrary);
        tool(top,"panel-left","目录和页面",()->navigator.open(active,"页面"));
        if(sw()>=530)tool(top,"search","查找原文",()->navigator.open(active,"搜索"));
        gap(top,4);tabsScroll=new HorizontalScrollView(this);tabsScroll.setHorizontalScrollBarEnabled(false);
        tabs=row();tabsScroll.addView(tabs);flex(top,tabsScroll);rebuildTabs();
        if(!compact())tool(top,"plus","打开其他笔记",()->navigator.other(false));
        gap(top,4);
        bookButton=sw()<530?null:tool(top,"bookmark","书签",()->toggleBookmark(active));
        if(!compact())tool(top,"columns-2","双文档",()->{if(secondary!=null)closeSecond();else navigator.other(true);});
        chapters=DeskChapters.attach(this,active);
        layoutControl();
        zoomLock=tool(top,"lock-open","锁定缩放",this::toggleZoomLock);
        tool(top,"maximize-2","专注模式",()->minimal(true));
        aiButton=tool(top,"sparkles","伴读",()->{if(aiVisible)hideAi();else showAi(true);});
        tool(top,"ellipsis","更多",this::more);
        tools.build();state();
    }
    void rebuildTabs(){
        tabs.removeAllViews();for(Book b:titles.values()){
            boolean selected=b.id.equals(active.doc.book.id);
            var part=pad(row(),11,1,6,1);part.setBackground(bg(selected?pale:Color.TRANSPARENT,10));
            var title=shortText(text(b.title(),14,selected?blue:muted,selected));
            title.setMaxWidth(dp(compact()?134:titles.size()==1?350:212));part.addView(title);gap(part,3);
            if(titles.size()>1)part.addView(icon("x","关闭标签",muted,14,()->closeTab(b)),dp(25),dp(30));else gap(part,6);
            tap(part,()->{if(selected)navigator.open(active,"大纲");else open(b.id,active==secondary,null);});
            part.setOnLongClickListener(v->{tabMenu(b);return true;});tabs.addView(part,-2,dp(35));gap(tabs,3);
            if(selected)part.post(()->tabsScroll.smoothScrollTo(Math.max(0,part.getLeft()-dp(18)),0));
        }
    }
    void tabMenu(Book b){
        menu(b.title()).option("columns-2","对照阅读",()->{if(holders.keySet().stream().anyMatch(p->p.doc.book.id.equals(b.id)))navigator.other(true);else readOther(b,true);})
            .option("share-2","导出与分享",()->export.choose(List.of(b)))
            .option("panels-top-left","关闭其他标签页",()->keepTab(b))
            .option("x","关闭标签",()->closeTab(b)).show();
    }
    void keepTab(Book book){
        for(var v:new ArrayList<>(holders.keySet()))if(v.doc.book.id.equals(book.id)){keepOnly(v);return;}
        // Keep the old workspace until the requested tab actually opened successfully.
        open(book.id,false,null);closeAfterOpen=generation;
    }
    void keepOnly(PaperViewport keep){
        if(keep==null||keep.closed||!holders.containsKey(keep))return;
        if(!keep.doc.book.id.equals(pageBook))pageBook=pageId=null;
        generation++;closeAfterOpen=-1;secondId=null;resumeFocus=null;loading.setVisibility(View.GONE);
        if(ai!=null)ai.save();hideBubble(null);
        for(var v:new ArrayList<>(holders.keySet()))if(v!=keep)release(v);
        primary=active=keep;secondary=null;mainId=keep.doc.book.id;getIntent().putExtra("id",mainId);
        titles.clear();titles.put(mainId,keep.doc.book);saveTabs();
        BookContinuity.touch(this,keep.doc.book);assemblePanes();configureBars();
        if(ai!=null)ai.bind(keep);layoutDesk();keep.save();
    }
    void closeTab(Book b){
        if(titles.remove(b.id)==null)return;
        if(!titles.containsKey(pageBook))pageBook=pageId=null;
        generation++;closeAfterOpen=-1;secondId=null;resumeFocus=null;loading.setVisibility(View.GONE);
        if(titles.isEmpty()){backToLibrary();return;}
        saveTabs();
        if(secondary!=null&&b.id.equals(secondary.doc.book.id)){closeSecond();return;}
        if(!titles.containsKey(primary.doc.book.id)){
            if(secondary!=null){release(primary);primary=secondary;secondary=null;active=primary;mainId=primary.doc.book.id;getIntent().putExtra("id",mainId);BookContinuity.touch(this,primary.doc.book);
                assemblePanes();configureBars();if(ai!=null)ai.bind(active);layoutDesk();}
            else{rebuildTabs();open(new ArrayList<>(titles.keySet()).get(titles.size()-1),false,null);}
        }else rebuildTabs();
    }
    void more(){
        var m=menu(active.doc.book.title());
        if(chapters!=null&&chapters.available())m.option("list",chapters.label(),chapters::open);
        if(compact())m.option("book-open","切换文档",()->navigator.other(false)).option("columns-2",secondary==null?"双文档":"关闭对照",()->{if(secondary==null)navigator.other(true);else closeSecond();});
        if(sw()<530)m.option("search","查找原文",()->navigator.open(active,"搜索")).option("bookmark","书签",()->toggleBookmark(active));
        if(titles.size()>1)m.option("panels-top-left","关闭其他标签页",()->keepOnly(active));
        m.option("layout-grid","页面管理",()->tools.pageMenu(active)).option("scaling","布局与缩放",()->tools.layout(active))
            .option(dark?"sun":"moon",dark?"日间模式":"夜间模式",this::toggleNight)
            .option("layers","图层",()->tools.layers(active))
            .option("file-down","导出与分享",()->{active.save();export.choose(List.of(active.doc.book));})
            .option("maximize-2","专注模式",()->minimal(true))
            .option("history","跳转历史",this::history)
            .option("settings","设置",()->startActivity(new Intent(this,NotebookSettings.class))).show();
    }
    void state(){
        if(active==null)return;
        if(chapters!=null)chapters.page();
        boolean marked=active.current().bookmark();
        if(bookButton!=null){bookButton.tint(marked?blue:ink);bookButton.solid(marked);}
        viewportChanged(active);
        if(focusAiButton!=null)focusAiButton.tint(aiVisible?blue:ink);
        if(aiButton!=null)aiButton.tint(aiVisible?blue:ink).fill(aiVisible?pale:Color.TRANSPARENT);
        boolean canUndo=!active.doc.ink.undo.isEmpty();
        if(undoButton!=null){undoButton.setEnabled(canUndo);undoButton.tint(canUndo?blue:muted);}
        if(undoLabel!=null){undoLabel.setEnabled(canUndo);undoLabel.setTextColor(canUndo?blue:muted);}
        if(focusUndo!=null){focusUndo.setEnabled(canUndo);focusUndo.tint(canUndo?blue:muted);}
        if(redoButton!=null)redoButton.setEnabled(!active.doc.ink.redo.isEmpty());
    }
    void modelChanged(PaperViewport v){if(active==v)state();}
    void pageChanged(PaperViewport v){if(v.closed)return;var tab=handles.get(v);if(tab!=null)tab.refresh();if(v==active)state();}
    void moved(PaperViewport v){pageChanged(v);repositionBubble(v);}
    void zoomed(PaperViewport v){
        viewportChanged(v);badge(Math.round(v.zoom*100)+"%");
    }
    void temporaryEraser(PaperViewport v){if(v==active)badge("临时橡皮");}
    void badge(String text){
        zoomText.setText(text);zoomText.animate().cancel();zoomText.setAlpha(1);main.removeCallbacks(hideBadge);main.postDelayed(hideBadge,750);
    }
    void remember(PaperViewport view){
        String record=view.doc.book.id+"#"+view.current().id;if(!record.equals(backstack.peekLast()))backstack.addLast(record);
        while(backstack.size()>75)backstack.removeFirst();forward.clear();
    }
    void history(){
        var m=menu("跳转历史");var refs=new ArrayList<>(backstack);Collections.reverse(refs);
        if(refs.isEmpty()){info("还没有跳转记录");return;}
        for(var r:refs){
            String[] pair=r.split("#",2);Book b=titles.get(pair[0]);int p=active.doc.number(pair[1]);
            m.option("history",(b==null?"笔记":b.title())+(p<0?"":" · 第 "+(p+1)+" 页"),()->linked(pair[0],pair[1]));
        }m.show();
    }
    void askPage(PaperViewport view){
        ask("跳转到  ·  共 "+view.size()+" 页","页码",String.valueOf(view.page()+1),true,s->{
            int n;try{n=Integer.parseInt(s);}catch(Exception e){throw new IllegalArgumentException("请输入页码");}
            if(n<1||n>view.size())throw new IllegalArgumentException("可选 1 至 "+view.size()+" 页");
            hideKeyboard();view.jump(n-1,true);
        });
    }
    void toggleBookmark(PaperViewport v){
        Book.Page p=v.current();Book.put(p.data,"bookmark",!p.bookmark());v.doc.save(false);state();
    }
    void lockIndicator(Symbol lock,PaperViewport paper,String pct){
        if(lock==null)return;
        boolean frozen=paper.doc.locked;
        if(!Boolean.valueOf(frozen).equals(lock.getTag())){
            String action=frozen?"解锁缩放":"锁定缩放";
            lock.setTag(frozen);lock.setSelected(frozen);
            lock.name(frozen?"lock-keyhole":"lock-open").tint(frozen?blue:muted)
                .fill(frozen?pale:Color.TRANSPARENT);
            lock.setTooltipText(action);lock.setContentDescription(action);
        }
        String state=(frozen?"已锁定 ":"可缩放 ")+pct;
        if(!state.equals(lock.getStateDescription()))lock.setStateDescription(state);
    }
    void toggleZoomLock(){
        if(active!=null&&!active.closed)active.setZoomLocked(!active.doc.locked);
    }
    void layoutControl(){
        LinearLayout chip=pad(row(),8,1,7,1);
        chip.setBackground(bg(soft,11));chip.setGravity(Gravity.CENTER);
        layoutSymbol=icon("scaling","",muted,17,null);
        if(sw()>=500)chip.addView(layoutSymbol,dp(22),dp(30));
        layoutValue=shortText(text("",12,ink,true));layoutValue.setGravity(Gravity.CENTER);
        chip.addView(layoutValue,dp(sw()<455?46:78),dp(34));
        if(sw()>=455)chip.addView(icon("chevron-down","",muted,13,null),dp(15),dp(28));
        chip.setContentDescription("布局与缩放");chip.setTooltipText("点按布局，拖动缩放");
        top.addView(chip,-2,dp(36));
        tap(chip,()->tools.layout(active));
        chip.setOnTouchListener(new View.OnTouchListener(){
            float x,y,initial;boolean scaling,locked;PaperViewport owner;
            @Override public boolean onTouch(View view,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=e.getRawX();y=e.getRawY();owner=active;
                        initial=owner.zoom;scaling=false;locked=owner.doc.locked;view.setPressed(true);return true;
                    case MotionEvent.ACTION_MOVE:
                        if(owner!=active||owner==null||owner.closed)return true;
                        float dx=e.getRawX()-x,dy=y-e.getRawY(),distance=Math.abs(dx)>Math.abs(dy)?dx:dy;
                        if(!scaling&&Math.abs(distance)>dp(5)){
                            scaling=true;view.setPressed(false);
                            if(locked)badge("缩放已锁定");
                            else{owner.scaling=true;owner.fling.forceFinished(true);}
                        }
                        if(scaling&&!locked)owner.userZoom((float)(initial*Math.pow(2,distance/dp(128))));
                        return true;
                    case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        if(owner!=null&&!owner.closed&&scaling){owner.scaling=false;owner.settle();}
                        else if(e.getActionMasked()==MotionEvent.ACTION_UP&&!scaling&&active==owner)view.performClick();
                        owner=null;return true;
                    default:return true;
                }
            }
        });
    }
    void viewportChanged(PaperViewport v){
        if(v!=active||layoutValue==null)return;
        String pct=Math.round(v.zoom*100)+"%";
        String label=v.infinite()?"无界":v.single()?"单页":v.free()?"自由":"布局";
        String caption=(sw()<455?"":label+"  ")+pct;
        if(!caption.contentEquals(layoutValue.getText()))layoutValue.setText(caption);
        lockIndicator(zoomLock,v,pct);lockIndicator(focusZoomLock,v,pct);
        String glyph=v.infinite()?"expand":v.single()?"file-text":v.free()?"move":"scaling";
        if(!glyph.equals(layoutSymbol.getTag())){
            layoutSymbol.setTag(glyph);layoutSymbol.name(glyph).tint(muted);
        }
        View parent=(View)layoutValue.getParent();
        String description=label+" "+pct+(v.doc.locked?" 已锁定":"");
        if(!description.equals(parent.getTag())){
            parent.setTag(description);parent.setStateDescription(description);
        }
    }
    void applyReadingBars(){
        boolean quiet=minimal&&!conversationOnly;
        top.setVisibility(minimal||conversationOnly?View.GONE:View.VISIBLE);
        penBar.setVisibility(conversationOnly||minimal&&!focusWriting?View.GONE:View.VISIBLE);
        openBar.setVisibility(quiet?View.VISIBLE:View.GONE);
        focusUndo.setVisibility(focusWriting?View.GONE:View.VISIBLE);
        focusToolsButton.tint(focusWriting?blue:ink).fill(focusWriting?pale:Color.TRANSPARENT);
        var bar=WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        if(quiet&&options.getBoolean("immersive",true)){
            bar.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bar.hide(WindowInsetsCompat.Type.systemBars());
        }else bar.show(WindowInsetsCompat.Type.systemBars());
    }
    void minimal(boolean on){
        boolean changing=minimal!=on;
        if(changing){hideKeyboard();hideBubble(null);}
        if(changing&&on){
            restoreAi=aiVisible;focusWriting=false;
            if(ai!=null)ai.save();
            aiVisible=false;
        }
        minimal=on;applyReadingBars();
        if(changing&&!on){
            if(restoreAi)showAi(false);
            else if(aiVisible)hideAi();
            restoreAi=false;
        }
        if(ready){layoutDesk();state();}
    }
    void bareTap(PaperViewport v){if(minimal)hideBubble(v);}
    void showAi(boolean focus){
        if(active==null)return;
        if(ai==null){
            ai=new DeskAi(this);aiWindow.addView(ai.root,new FrameLayout.LayoutParams(-1,-1));
            if(restored!=null){ai.pickerOwner=restored.getString("pickerOwner");restored=null;}
            ai.header.setOnTouchListener(drag(1));ai.model.setOnTouchListener(drag(1));
        }
        ai.bind(active);aiVisible=true;if(sw()<690)floating=true;layoutDesk();state();ai.renderSoon();
        if(focus)ai.input.post(()->showKeyboard(ai.input));
    }
    void hideAi(){
        if(conversationOnly){returnToPage();return;}
        hideKeyboard();if(ai!=null)ai.save();aiVisible=false;layoutDesk();state();if(active!=null)active.requestFocus();
    }
    void toggleFloat(){
        if(conversationOnly){returnToPage();return;}
        if(floating&&sw()<620){info("屏幕较窄，横屏可使用分栏");return;}
        floating=!floating;options.edit().putBoolean("floatChat",floating).apply();layoutDesk();
    }
    static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(x,hi));}
    private void frame(View v,int x,int y,int w,int h){
        var p=(FrameLayout.LayoutParams)v.getLayoutParams();if(p.leftMargin==x&&p.topMargin==y&&p.width==w&&p.height==h)return;
        p.leftMargin=x;p.topMargin=y;p.width=w;p.height=h;v.setLayoutParams(p);
    }
    void layoutDesk(){
        int w=desk.getWidth(),h=desk.getHeight();if(w<=0||h<=0)return;
        if(conversationOnly&&ai!=null){
            top.setVisibility(View.GONE);penBar.setVisibility(View.GONE);openBar.setVisibility(View.GONE);
            panes.setVisibility(View.INVISIBLE);aiWindow.setVisibility(View.VISIBLE);divider.setVisibility(View.GONE);
            handle.setVisibility(View.GONE);resize.setVisibility(View.GONE);
            frame(aiWindow,0,0,-1,-1);aiWindow.setBackgroundColor(white);
            aiWindow.setElevation(0);aiWindow.setClipToOutline(false);
            int gutter=Math.max(0,(w-dp(760))/2);
            ai.root.setPadding(gutter,0,gutter,0);
            return;
        }
        panes.setVisibility(View.VISIBLE);
        boolean shown=aiVisible&&ai!=null;boolean floatNow=floating||w<dp(620);
        if(!shown){aiWindow.setVisibility(View.GONE);divider.setVisibility(View.GONE);handle.setVisibility(View.GONE);resize.setVisibility(View.GONE);
            frame(panes,0,0,-1,-1);return;}
        aiWindow.setVisibility(View.VISIBLE);divider.setVisibility(floatNow?View.GONE:View.VISIBLE);
        handle.setVisibility(floatNow?View.GONE:View.VISIBLE);resize.setVisibility(floatNow?View.VISIBLE:View.GONE);
        if(!floatNow){
            int aw=(int)clamp(ratio*w,dp(293),Math.max(dp(295),w-dp(293)));
            frame(panes,0,0,w-aw-dp(1),-1);frame(divider,w-aw-dp(1),0,dp(1),-1);
            frame(aiWindow,w-aw,0,aw,-1);frame(handle,w-aw-dp(10),Math.max(0,h/2-dp(25)),dp(19),dp(50));
            aiWindow.setBackgroundColor(white);aiWindow.setClipToOutline(false);aiWindow.setElevation(0);ai.root.setPadding(0,0,0,0);
        }else{
            frame(panes,0,0,-1,-1);
            if(fw==0){
                fw=options.getFloat("fw",Math.min(dp(397),w-dp(16)));fh=options.getFloat("fh",Math.min(dp(540),h-dp(18)));
                fx=options.getFloat("fx",w-fw-dp(14));fy=options.getFloat("fy",dp(10));
            }
            float tw=clamp(fw,Math.min(dp(285),w-dp(8)),w-dp(8));float th=clamp(fh,Math.min(dp(210),h-dp(6)),h-dp(6));
            int tx=(int)clamp(fx,dp(3),w-tw-dp(3)),ty=(int)clamp(fy,dp(3),h-th-dp(3));
            frame(aiWindow,tx,ty,(int)tw,(int)th);aiWindow.setBackground(panel(white,21));aiWindow.setClipToOutline(true);aiWindow.setElevation(dp(11));
            ai.root.setPadding(1,1,1,dp(11));resize.setElevation(dp(13));frame(resize,(int)(tx+tw/2)-dp(28),(int)(ty+th)-dp(15),dp(56),dp(15));
        }
        oldWidth=w;oldHeight=h;
    }
    View.OnTouchListener drag(int mode){
        return new View.OnTouchListener(){
            float x,y,bx,by,bw,bh,baseRatio;boolean dragged;
            public boolean onTouch(View target,MotionEvent e){
                if(conversationOnly)return false;
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN -> {
                        x=e.getRawX();y=e.getRawY();bx=aiWindow.getLeft();by=aiWindow.getTop();bw=aiWindow.getWidth();bh=aiWindow.getHeight();
                        baseRatio=mode==3?split:ratio;dragged=false;dragging=true;target.getParent().requestDisallowInterceptTouchEvent(true);return true;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        float dx=e.getRawX()-x,dy=e.getRawY()-y;if(!dragged&&Math.hypot(dx,dy)<dp(5))return true;dragged=true;
                        if(mode==0)ratio=clamp(baseRatio-dx/Math.max(desk.getWidth(),1),.24f,.69f);
                        if(mode==1){if(!floating){floating=true;fw=bw;fh=Math.max(dp(220),bh-dp(16));}fx=bx+dx;fy=by+dy;}
                        if(mode==2){fw=clamp(bw+dx*2,dp(275),desk.getWidth()-dp(10));fh=clamp(bh+dy,dp(210),desk.getHeight()-dp(8));fx=bx-(fw-bw)*.5f;fy=by;}
                        if(mode==3&&secondary!=null){
                            split=clamp(baseRatio+dx/Math.max(1,panes.getWidth()),.23f,.77f);
                            ((LinearLayout.LayoutParams)holders.get(primary).getLayoutParams()).weight=split;
                            ((LinearLayout.LayoutParams)holders.get(secondary).getLayoutParams()).weight=1-split;panes.requestLayout();
                        }else layoutDesk();return true;
                    }
                    case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                        dragging=false;target.getParent().requestDisallowInterceptTouchEvent(false);
                        if(!dragged&&mode==1&&target==ai.model&&e.getActionMasked()==MotionEvent.ACTION_UP)ai.modelSettings();
                        var ed=options.edit().putFloat("aiRatio",ratio).putFloat("split",split).putBoolean("floatChat",floating);
                        if(fw>0)ed.putFloat("fw",fw).putFloat("fh",fh).putFloat("fx",fx).putFloat("fy",fy);ed.apply();return true;
                    }
                }return false;
            }
        };
    }
    void hideBubble(PaperViewport v){
        if(v!=null&&popupOwner!=v)return;
        if(bubble!=null)desk.removeView(bubble);bubble=null;popupOwner=null;
    }
    void action(String glyph,String label,boolean prominent,Runnable job){
        if(bubble==null)return;
        LinearLayout b=pad(row(),compact()?5:8,0);int color=prominent?blue:ink;
        if(!glyph.isEmpty())b.addView(icon(glyph,label,color,17,null),dp(21),dp(34));
        if(!label.isEmpty()){if(!glyph.isEmpty())gap(b,3);b.addView(text(label,compact()?12:13,color,prominent));}
        b.setBackground(bg(prominent?pale:Color.TRANSPARENT,11));b.setContentDescription(label);tap(b,job);
        bubble.addView(b,-2,dp(36));
    }
    void bubble(PaperViewport p){
        hideBubble(null);popupOwner=p;bubble=pad(row(),5,5);bubble.setBackground(panel(white,15));bubble.setElevation(dp(10));
        desk.addView(bubble,new FrameLayout.LayoutParams(-2,-2));bubble.post(()->repositionBubble(p));
    }
    void repositionBubble(PaperViewport p){
        if(p!=popupOwner||bubble==null||!holders.containsKey(p)||!p.initialized)return;
        RectF area;if(p.words.has()){area=p.words.area();p.matrix(p.words.p).mapRect(area);}
        else if(!p.ink.selection.isEmpty())area=p.ink.selectedScreen();else return;
        float width=bubble.getWidth(),height=bubble.getHeight();if(width<=0)return;
        float off=holders.get(p).getLeft();float x=off+area.centerX()-width/2,y=area.top-height-dp(13);
        if(area.bottom<0||area.top>p.getHeight()){bubble.setVisibility(View.INVISIBLE);return;}bubble.setVisibility(View.VISIBLE);
        if(y<dp(5))y=area.bottom+dp(12);if(y>desk.getHeight()-height-dp(5))y=dp(9);
        x=clamp(x,Math.max(dp(4),off),Math.min(desk.getWidth(),Math.max(off+p.getWidth(),off+width))-width-dp(4));
        bubble.setX(x);bubble.setY(y);
    }
    void selectionBubble(PaperViewport p){
        if(!p.words.has()||p.closed)return;active(p);bubble(p);
        action("sparkles","问 AI",true,()->{showAi(false);ai.submitQuote(p,false);});
        action("","暂存",false,()->{
            Session s=DeskAi.session(p);String t=p.words.quote();s.addExcerpt(t);
            if(s.excerpts.contains(t)){p.words.temporary();p.words.clear();if(ai!=null)ai.renderSoon();}
            else info(s.status);
        });
        action("","翻译",false,()->{showAi(false);ai.submitQuote(p,true);});
        action("","批注",false,()->tools.annotation(p,null,p.words.p));
        action("","高亮",false,()->p.words.mark("highlight",p.ink.markerColor));
        action("","复制",false,()->{copyText(p.words.plain());p.words.clear();});
        action("ellipsis","",false,()->menu("选文")
            .option("underline","下划线",()->p.words.mark("underline",p.ink.color))
            .option("strikethrough","删除线",()->p.words.mark("strike",0xffdd4648))
            .option("text-select","全选本页",()->{var w=p.words;w.set(w.p,w.map,0,w.map.glyphs.size()-1);selectionBubble(p);})
            .option("image","截取选区",()->tools.crop(p)).show());
    }
    void inkBubble(PaperViewport p){
        if(p.ink.selection.isEmpty())return;active(p);bubble(p);
        action("copy","复制",true,()->tools.copy(p));
        action("","改色",false,()->tools.colors(p.ink.color,p.ink::recolor));
        action("","识别",false,()->tools.recognize(p));
        action("trash-2","",false,()->p.ink.replaceSelection(List.of(),false));
        action("ellipsis","",false,()->tools.selected(p));
    }
    void showLookup(PaperViewport p){if(p!=active||p.closed)return;zoomText.setText("识别中");zoomText.setAlpha(1);main.removeCallbacks(hideBadge);}
    void endLookup(PaperViewport p){if("识别中".contentEquals(zoomText.getText()))zoomText.setAlpha(0);}
    void noText(PaperViewport p,int page,PointF at){emptyLocation(p,page,at);}
    void emptyLocation(PaperViewport p,int page,PointF at){
        var m=menu("");if(tools.hasClipboard())m.option("clipboard-paste","粘贴",()->tools.paste(p,page,at));
        m.option("sparkles","问这一页",()->{p.jump(page,false);showAi(true);ai.scope="current";ai.render();})
            .option("scan-text","识别此页",()->tools.ocr(p,page)).option("type","插入文字",()->textAt(p,page,at,"text",null))
            .option("sticky-note","插入便签",()->textAt(p,page,at,"comment",null)).show();
    }
    void copyText(String s){getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("笔记",s));info("已复制");}
    boolean openObject(PaperViewport p,int page,InkMark m){return tools.openObject(p,page,m);}
    void textAt(PaperViewport p,int page,PointF at,String kind,InkMark old){tools.textAt(p,page,at,kind,old);}
    void insertText(PaperViewport p,int page,PointF at,String kind,String text,InkMark old){tools.insertText(p,page,at,kind,text,old);}
    void openUrl(String url){
        if(url==null||!url.startsWith("https://"))return;var uri=Uri.parse(url);if(uri.getHost()==null)return;
        confirm("打开外部链接？",uri.getHost(),"打开",()->guarded(()->startActivity(new Intent(Intent.ACTION_VIEW,uri))));
    }
    @Override protected void onActivityResult(int req,int res,Intent intent){
        super.onActivityResult(req,res,intent);if(res!=RESULT_OK)return;
        if(export.result(req,intent))return;
        if((req==DeskAi.PHOTO||req==DeskAi.FILE)&&intent!=null&&ai!=null)ai.receive(intent);
        else tools.result(req,intent);
    }
    @Override public void onRequestPermissionsResult(int req,String[] permissions,int[] results){
        super.onRequestPermissionsResult(req,permissions,results);if(tools!=null)tools.permissions(req,results);
    }
    static final String PEN_DOUBLE_PRESS="com.huawei.stylus.action.BUTTON_DOUBLE_PRESSED";
    boolean listeningForPen,readerResumed;
    long lastPenPress=-1000;
    final BroadcastReceiver penReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent event){
            if(event!=null&&PEN_DOUBLE_PRESS.equals(event.getAction())&&!isInitialStickyBroadcast())
                penDoublePress(SystemClock.uptimeMillis());
        }
    };
    void registerPen(boolean focused){
        boolean requested=focused&&readerResumed&&!isFinishing()&&!isDestroyed();
        if(requested==listeningForPen)return;
        if(requested){
            try{
                androidx.core.content.ContextCompat.registerReceiver(this,penReceiver,
                    new IntentFilter(PEN_DOUBLE_PRESS),androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
                listeningForPen=true;
            }catch(SecurityException ignored){}
        }else{
            listeningForPen=false;
            try{unregisterReceiver(penReceiver);}catch(IllegalArgumentException ignored){}
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        registerPen(focused);
        if(focused&&chapters!=null)chapters.page();
    }
    void penDoublePress(long now){
        if(!readerResumed||!hasWindowFocus()||conversationOnly||active==null||active.closed||
                !active.initialized||active.ink.active||active.scaling||active.sliding||
                getCurrentFocus() instanceof EditText||now-lastPenPress<390||
                !options.getBoolean("penDoubleUndo",true))return;
        try{if(android.provider.Settings.Global.getInt(getContentResolver(),"double_click_switch_mode",0)==3)return;}
        catch(SecurityException ignored){}
        lastPenPress=now;
        if(active.doc.ink.undo.isEmpty()){badge("没有可撤销的操作");return;}
        historyStep(false);
        active.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);badge("已撤销");
    }
    void historyStep(boolean redo){
        var v=active;
        if(v==null||v.closed||v.ink.active||conversationOnly)return;
        if(redo?v.doc.ink.redo.isEmpty():v.doc.ink.undo.isEmpty())return;
        v.ink.clearSelection();v.words.clear();hideBubble(v);
        if(redo)v.doc.ink.redo();else v.doc.ink.undo();
        state();
    }
    @Override protected void onResume(){
        super.onResume();if(FishTheme.dark(this)!=dark){recreate();return;}
        if(options.getBoolean("awake",false))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        for(var v:holders.keySet()){v.touchTheme();v.ink.loadInput();handles.get(v).refresh();}
        saveTabs();
        if(active!=null&&!conversationOnly){BookContinuity.touch(this,active.doc.book);tools.build();applyReadingBars();if(chapters!=null)chapters.page();}
        if(ai!=null)ai.resume();readerResumed=true;registerPen(hasWindowFocus());
    }
    @Override protected void onPause(){
        readerResumed=false;registerPen(false);
        if(ai!=null)ai.save();for(var v:holders.keySet()){v.ink.cancelHold();v.save();}if(tools!=null)tools.pause();super.onPause();
    }
    @Override public boolean onKeyDown(int k,KeyEvent e){
        if(active!=null&&(ai==null||!ai.input.hasFocus())){
            if(e.isCtrlPressed()&&k==KeyEvent.KEYCODE_Z){historyStep(e.isShiftPressed());return true;}
            if(k==KeyEvent.KEYCODE_PAGE_DOWN||k==KeyEvent.KEYCODE_PAGE_UP){active.jump(active.page()+(k==KeyEvent.KEYCODE_PAGE_DOWN?1:-1),false);return true;}
            if(e.isCtrlPressed()&&k==KeyEvent.KEYCODE_F){navigator.open(active,"搜索");return true;}
            if(e.isCtrlPressed()&&k==KeyEvent.KEYCODE_V){tools.paste(active,active.page(),active.center());return true;}
        }
        return super.onKeyDown(k,e);
    }
    private void backFromDesk(){
        if(conversationOnly){returnToPage();return;}
        if(active!=null&&(active.words.has()||!active.ink.selection.isEmpty())){active.words.clear();active.ink.clearSelection();return;}
        if(minimal){minimal(false);return;}if(secondary!=null){closeSecond();return;}
        if(aiVisible&&(floating||compact())){hideAi();return;}
        backToLibrary();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putBoolean("restoreAi",restoreAi);out.putBoolean("focusWriting",focusWriting);
        out.putString(DeskSession.KEY,snapshot().select(pageBook).encode());
        out.putString("pageBook",pageBook);out.putString("pageId",pageId);
        if(ai!=null)out.putString("pickerOwner",ai.pickerOwner);
        out.putBoolean("conversationOnly",conversationOnly);
        out.putBoolean("aiVisible",aiVisible);out.putBoolean("floating",floating);out.putBoolean("minimal",minimal);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy(){
        readerResumed=false;registerPen(false);
        main.removeCallbacksAndMessages(null);if(navigator!=null)navigator.close();if(tools!=null)tools.close();if(ai!=null)ai.close();
        for(PaperViewport v:new ArrayList<>(holders.keySet()))release(v);super.onDestroy();
    }
}
