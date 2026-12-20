package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.OverScroller;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Scrolling is calculated in window pixels, annotations and selection in immutable paper coordinates. */
final class PaperViewport extends View implements AutoCloseable {
    final DeskActivity ui;
    final DeskBook doc;
    final PageTiles tiles;
    final PaperPaint.Brush brush=new PaperPaint.Brush();
    final InkInput ink;
    final WordSelection words;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final OverScroller fling;
    final GestureDetector gestures;
    final PaperTouch touch=new PaperTouch(this);
    final ExecutorService look=Executors.newSingleThreadExecutor();
    final float gap;
    float[] starts={},lengths={},scales={};
    float total,zoom,main,cross;
    boolean initialized,scaling,sliding,multi,closed,night;
    private boolean ignorePalm;
    int index;
    long interaction;
    boolean isHorizontal(){return doc.horizontal&&!infinite();}
    boolean infinite(){return "infinite".equals(doc.layout);}
    boolean single(){return doc.single&&!infinite();}
    boolean localPage(){return single()||infinite();}
    boolean free(){return "free".equals(doc.layout);}
    boolean fixed(){return "fixed".equals(doc.layout);}
    int primary(){return isHorizontal()?getWidth():getHeight();}
    int across(){return isHorizontal()?getHeight():getWidth();}
    int size(){return doc.pages.size();}
    int page(){return Math.max(0,Math.min(size()-1,index));}
    Book.Page current(){return doc.pages.get(page());}
    float dp(float n){return ui.dp(n);}
    PaperViewport(DeskActivity host,DeskBook model){
        super(host);ui=host;doc=model;tiles=new PageTiles(this,model);fling=new OverScroller(host);
        gap=dp(11);index=model.at();zoom=clamp((float)doc.book.data.optDouble("zoom",1),minZoom(),maxZoom());
        doc.refresh=()->{if(!closed){invalidate();ui.modelChanged(this);}};
        ink=new InkInput(this);words=new WordSelection(this);setFocusable(true);setClickable(true);
        setContentDescription("笔记阅读区");setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);setWillNotDraw(false);
        touchTheme();
        gestures=new GestureDetector(host,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                if(!multi&&!closed)single(e.getX(),e.getY());return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){
                if(!doc.locked&&!multi){zoomAt(Math.abs(zoom-1)<.16f?1.85f:1,e.getX(),e.getY());settle();}return true;
            }
            @Override public void onLongPress(MotionEvent e){
                if(multi||closed||ink.active||scaling||sliding)return;
                int p=hit(e.getX(),e.getY());if(p<0)return;
                PointF at=coord(p,e.getX(),e.getY());InkMark m=ink.pick(p,at);
                if(m!=null&&!m.marker()&&!m.kind.equals("underline")&&!m.kind.equals("strike")){ink.select(p,List.of(m));return;}
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);words.start(p,at,true);
            }
            @Override public boolean onScroll(MotionEvent a,MotionEvent now,float dx,float dy){
                if(multi||scaling||ink.active||words.dragging()||ink.stylusWrites&&InkInput.isPen(now,0))return false;
                sliding=true;move(dx,dy);return true;
            }
            @Override public boolean onFling(MotionEvent a,MotionEvent up,float vx,float vy){
                if(ink.active||multi||scaling||words.dragging()||ink.stylusWrites&&InkInput.isPen(up,0))return false;
                int min=fixed()?0:-24000000,max=fixed()?(int)Math.ceil(maxMain()):24000000;
                int bound=(int)crossLimit();
                if(!fixed())bound=24000000;
                fling.fling((int)main,(int)cross,(int)-(isHorizontal()?vx:vy),(int)-(isHorizontal()?vy:vx),min,max,-bound,bound);
                postInvalidateOnAnimation();return true;
            }
        });

    }
    void touchTheme(){night=ui.dark&&ui.options.getBoolean("invertText",true);tiles.theme(night);invalidate();}
    static float clamp(float n,float lo,float hi){return Math.max(lo,Math.min(hi,n));}
    int locate(float v){
        if(localPage())return page();if(starts.length==0)return 0;
        int i=Arrays.binarySearch(starts,v);if(i<0)i=-i-2;return Math.max(0,Math.min(size()-1,i));
    }
    float maxMain(){return Math.max(0,total-primary());}
    float portion(int p){
        if(!initialized||p>=starts.length||p<0)return 0;
        return (main+(isHorizontal()?getWidth():getHeight())*.34f-starts[p])/Math.max(1,lengths[p]);
    }
    float offset(){
        if(!initialized||page()>=starts.length)return 0;
        return (main-starts[page()])/Math.max(1,lengths[page()]);
    }
    float crossLimit(){
        if(!initialized||page()>=scales.length)return 0;
        var p=current();float width=(isHorizontal()?p.h():p.w())*scales[page()]*(1+2*doc.margin);
        return Math.max(0,(width-across()+dp(24))*.5f);
    }
    float usable(){return Math.max(dp(48),across()-dp(fixed()?24:34));}
    float minZoom(){return fixed()?.12f:.05f;}
    float maxZoom(){return 12f;}
    void sizes(){
        int count=size();
        if(scales.length!=count){scales=new float[count];starts=new float[count];lengths=new float[count];}
        float start=gap,unit=usable()*zoom/(1+doc.margin*2f);
        boolean sideways=isHorizontal(),local=localPage();
        for(int i=0;i<count;i++){
            var p=doc.pages.get(i);float w=sideways?p.h():p.w(),h=sideways?p.w():p.h();
            scales[i]=Math.min(80,unit/Math.max(1,w));
            starts[i]=local?gap:start;lengths[i]=h*scales[i];start+=lengths[i]+gap;
        }
        total=local?lengths[page()]+gap*2:start;
        if(single()){
            for(int i=0;i<count;i++)starts[i]=Math.max(gap,(primary()-lengths[i])*.5f);
        }else if(!infinite()&&total<primary()){
            for(int i=0;i<count;i++)starts[i]+=(primary()-total)*.5f;
        }
        initialized=true;
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);if(w<=0||h<=0||size()<1)return;
        int i=page();boolean was=initialized;
        float fraction=was?offset():(float)doc.book.data.optDouble("offset",-9999);
        float sideways=was?cross/Math.max(1,isHorizontal()?oh:ow):(float)doc.book.data.optDouble("cross",0);
        sizes();main=fraction<-9900?starts[i]-gap:starts[i]+fraction*lengths[i];
        cross=sideways*across();bounds();invalidate();notifyPage(true);
    }
    void recalc(int p,boolean reset){
        if(!initialized)return;ink.interrupt();fling.forceFinished(true);float frac=offset();index=Math.max(0,Math.min(p,size()-1));
        ink.clearSelection();words.clear();sizes();main=starts[index]+(reset?-gap:frac*lengths[index]);if(reset)cross=0;
        bounds();notifyPage(true);invalidate();settle();
    }
    void bounds(){
        if(fixed())main=clamp(main,0,maxMain());else main=clamp(main,-24000000f,24000000f);
        if(fixed()){float lim=crossLimit();cross=clamp(cross,-lim,lim);}else cross=clamp(cross,-24000000f,24000000f);
    }
    float mainStart(int p){return starts[p]-main;}
    Matrix matrix(int i){
        var p=doc.pages.get(i);float sc=scales[i];
        Matrix m=p.rotation();m.postScale(sc,sc);
        if(isHorizontal())m.postTranslate(mainStart(i),(getHeight()-p.h()*sc)/2-cross);
        else m.postTranslate((getWidth()-p.w()*sc)/2-cross,mainStart(i));
        return m;
    }
    RectF rect(int i){var p=doc.pages.get(i);RectF b=new RectF(0,0,p.width,p.height);matrix(i).mapRect(b);return b;}
    PointF coord(int p,float x,float y){
        Matrix inv=new Matrix();matrix(p).invert(inv);float[] a={x,y};inv.mapPoints(a);return new PointF(a[0],a[1]);
    }
    PointF screen(int p,float x,float y){float[] a={x,y};matrix(p).mapPoints(a);return new PointF(a[0],a[1]);}
    int hit(float x,float y){
        if(!initialized||starts.length!=size())return -1;
        int p=locate(main+(isHorizontal()?x:y));if(infinite())return p;
        RectF r=rect(p);if(isHorizontal())r.inset(0,-r.height()*doc.margin);else r.inset(-r.width()*doc.margin,0);
        return r.contains(x,y)?p:-1;
    }
    PointF center(){
        var p=coord(page(),getWidth()*.5f,getHeight()*.5f);
        if(!infinite()){p.x=clamp(p.x,0,current().width*.85f);p.y=clamp(p.y,0,current().height*.86f);}
        return p;
    }
    void setZoomLocked(boolean locked){
        if(closed||!initialized||doc.locked==locked)return;
        doc.locked=locked;save();ui.viewportChanged(this);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        ui.badge(locked?"锁定 "+Math.round(zoom*100)+"%":"已解锁缩放");
    }
    void zoomAt(float z,float x,float y){zoomBetween(z,x,y,x,y);}
    /** Keep one paper coordinate under the moving finger midpoint, including rotated pages. */
    void zoomBetween(float z,float x,float y,float toX,float toY){
        if(!initialized||!Float.isFinite(z)||!Float.isFinite(toX)||!Float.isFinite(toY))return;
        float next=doc.locked?zoom:clamp(z,minZoom(),maxZoom());
        if(Math.abs(zoom-next)<.00001f){move(x-toX,y-toY);return;}
        int pos=locate(main+(isHorizontal()?x:y));var raw=coord(pos,x,y);
        zoom=next;sizes();var after=screen(pos,raw.x,raw.y);
        move(after.x-toX,after.y-toY);ui.zoomed(this);
    }
    void userZoom(float ratio){
        if(!initialized)return;
        if(doc.locked){ui.badge("缩放已锁定");return;}
        fling.forceFinished(true);
        zoomAt(ratio,getWidth()*.5f,getHeight()*.5f);
    }
    void fit(){
        if(!initialized||doc.locked)return;
        int p=page();float fraction=offset();fling.forceFinished(true);
        zoom=1;cross=0;sizes();
        main=starts[p]+(localPage()?-gap:clamp(fraction*lengths[p],-gap,Math.max(-gap,lengths[p]-primary()*.34f)));
        if(single()&&total<=primary())main=0;
        bounds();notifyPage(true);settle();invalidate();ui.zoomed(this);
    }
    float pageRatio(int p){
        var paper=doc.pages.get(p);float w=isHorizontal()?paper.h():paper.w(),h=isHorizontal()?paper.w():paper.h();
        return clamp(Math.min(1f,Math.max(1,primary()-2*gap)*w*(1+2*doc.margin)/(Math.max(1,h)*usable())),minZoom(),maxZoom());
    }
    void fitPage(){
        if(!initialized||doc.locked)return;
        int p=page();fling.forceFinished(true);zoom=pageRatio(p);sizes();cross=0;
        main=starts[p]+(lengths[p]-primary())*.5f;
        bounds();notifyPage(true);settle();invalidate();ui.zoomed(this);
    }
    void allInk(){
        if(!initialized||!infinite()||doc.locked)return;
        int p=page();RectF content=new RectF(0,0,current().width,current().height);
        boolean hasBackdrop=current().source>=0||current().data.has("image");
        boolean first=!hasBackdrop;
        for(var m:doc.ink.require(current().id))if(doc.visible(m.layer)){
            if(first){content.set(m.paintBounds());first=false;}else content.union(m.paintBounds());
        }
        if(first){fitPage();return;}
        fling.forceFinished(true);RectF box=new RectF(content);matrix(p).mapRect(box);
        float z=zoom*Math.min(Math.max(1,getWidth()-dp(56))/Math.max(1,box.width()),Math.max(1,getHeight()-dp(56))/Math.max(1,box.height()));
        zoom=clamp(z,minZoom(),maxZoom());sizes();
        PointF mid=screen(p,content.centerX(),content.centerY());move(mid.x-getWidth()*.5f,mid.y-getHeight()*.5f);
        settle();ui.zoomed(this);
    }
    void mode(String key){
        if(!key.matches("fixed|free|infinite"))return;
        int p=page();doc.layout=key;if(!fixed())doc.single=false;
        if(!doc.locked)zoom=1;
        cross=0;recalc(p,true);
        if(single()&&!doc.locked)fitPage();
        save();ui.viewportChanged(this);
    }
    void direction(boolean horizontal,boolean one){
        int p=page();
        if(infinite()||one)doc.layout="fixed";
        doc.horizontal=horizontal;doc.single=one;if(!doc.locked)zoom=1;cross=0;
        recalc(p,true);if(one&&!doc.locked)fitPage();save();ui.viewportChanged(this);
    }
    void home(){
        int p=page();
        doc.layout="fixed";doc.horizontal=false;doc.single=false;doc.locked=false;doc.margin=0;
        zoom=1;cross=0;recalc(p,true);save();ui.viewportChanged(this);ui.badge("固定居中  ·  100%");
    }
    void move(float dx,float dy){
        main+=isHorizontal()?dx:dy;cross+=isHorizontal()?dy:dx;
        bounds();notifyPage(false);invalidate();
    }
    void jump(int p,boolean remember){
        if(closed||!initialized||p<0||p>=size())return;
        if(remember&&page()!=p)ui.remember(this);fling.forceFinished(true);ink.clearSelection();words.clear();
        index=p;if(localPage())sizes();main=single()&&total<=primary()?0:starts[index]-gap;if(!fixed()||zoom<=1.02f)cross=0;bounds();notifyPage(true);settle();invalidate();
    }
    void reveal(int p,RectF box){
        if(p<0||p>=size())return;
        if(page()!=p)jump(p,true);
        RectF copy=new RectF(box);matrix(p).mapRect(copy);
        if(copy.top<dp(36)||copy.bottom>getHeight()-dp(36)||copy.left<0||copy.right>getWidth())
            move(copy.centerX()-getWidth()*.5f,copy.centerY()-getHeight()*.42f);
        settle();
    }
    final Runnable warm=this::warmNow;
    void warmNow(){if(!closed)doc.index.warm(page()+1,ui.options.getBoolean("warmOcr",true));}
    void notifyPage(boolean force){
        int p=locate(main+Math.min(primary()*.34f,Math.max(0,total-main-1)));
        boolean changed=index!=p;index=p;doc.book.set("current",page());
        if(changed||force){
            removeCallbacks(warm);postDelayed(warm,force?55:330);
            ui.pageChanged(this);
        }
        if(words!=null&&words.has()||ink!=null&&!ink.selection.isEmpty())ui.repositionBubble(this);
    }
    void save(){
        if(!closed&&initialized)doc.savePosition(page(),zoom,offset(),cross/Math.max(1,across()));
    }
    private final Runnable autosave=this::save;
    void settle(){
        if(closed)return;sliding=false;removeCallbacks(autosave);postDelayed(autosave,380);
        removeCallbacks(warm);postDelayed(warm,180);invalidate();ui.moved(this);
    }
    @Override public void computeScroll(){
        if(fling.computeScrollOffset()){
            main=fling.getCurrX();cross=fling.getCurrY();bounds();notifyPage(false);
            if(fling.isFinished())settle();postInvalidateOnAnimation();
        }
    }
    @Override protected void onDraw(Canvas c){
        int bg=night?0xff111418:ui.dark?0xff151821:0xffe9ecf1;
        c.drawColor(bg);if(closed||!initialized||size()!=scales.length)return;
        boolean moving=scaling||!fling.isFinished();
        tiles.start();
        int begin=localPage()?page():locate(main-gap),end=localPage()?page():locate(main+primary()+gap);
        if(infinite())drawGrid(c);
        for(int i=begin;i<=Math.min(end,begin+32);i++)drawPage(c,i,moving);
        tiles.end();words.handles(c);ink.overlay(c);
    }
    void drawGrid(Canvas c){
        c.drawColor(night?0xff191c22:0xfff8fafc);float spacing=dp(22)*zoom;
        while(spacing<dp(12))spacing*=2;while(spacing>dp(44))spacing/=2;
        paint.setStyle(Paint.Style.FILL);paint.setColor(night?0xff333f53:0xffd9dee8);
        for(float x=(getWidth()/2f-cross)%spacing;x<getWidth();x+=spacing)
            for(float y=(-main+gap)%spacing;y<getHeight();y+=spacing)c.drawCircle(x,y,dp(.85f),paint);
    }
    void drawPage(Canvas c,int i,boolean moving){
        var p=doc.pages.get(i);var transform=matrix(i);RectF rim=rect(i);
        if(isHorizontal())rim.inset(0,-rim.height()*doc.margin);else rim.inset(-rim.width()*doc.margin,0);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0x15132437);
        if(!infinite()||p.source>=0)c.drawRoundRect(rim.left-1,rim.top+1,rim.right+1,rim.bottom+dp(1.1f),dp(2),dp(2),paint);
        paint.setColor(night?0xff20252d:Color.WHITE);
        if(!infinite()||p.source>=0||p.data.has("image"))c.drawRect(rim,paint);
        c.save();if(!infinite())c.clipRect(rim);c.concat(transform);
        var clip=new RectF(c.getClipBounds());
        if(p.source>=0){
            if(clip.intersects(0,0,p.width,p.height))tiles.paint(c,p,clip,scales[i],moving);
        }else if(!infinite()||p.data.has("image")||!"blank".equals(p.data.optString("template","blank"))){
            if(night&&!p.data.has("image"))PaperPaint.pattern(c,p.width,p.height,p.data.optString("template","blank"),0xff242934,(float)p.data.optDouble("spacing",p.width/29f));
            else PaperPaint.backdrop(c,doc.book,p);
        }
        var marks=doc.ink.get(p.id);
        if(marks!=null){
            for(var m:marks){
                if(!doc.visible(m.layer)||!RectF.intersects(clip,m.paintBounds()))continue;
                ink.drawMark(c,m,i);
            }
        }
        words.paint(c,i);ink.paint(c,i);c.restore();
    }
    void single(float x,float y){
        if(words.has()){words.clear();return;}
        if(!ink.selection.isEmpty()){ink.clearSelection();return;}
        int p=hit(x,y);if(p<0){ui.bareTap(this);return;}PointF at=coord(p,x,y);InkMark mark=ink.pick(p,at);
        if(mark!=null&&ui.openObject(this,p,mark))return;
        if(ink.tool.equals("text")||ink.tool.equals("comment")){ui.textAt(this,p,at,ink.tool,null);return;}
        if(ink.tool.equals("select")){words.start(p,at,false);return;}
        long time=interaction;
        inspect(p,false,map->{
            if(time!=interaction)return;
            var pg=doc.pages.get(p);
            for(var link:map.links)if(link.box.contains(at.x/pg.width,at.y/pg.height)){
                int dest=doc.pageOfSource(link.page);if(link.page>=0&&dest>=0)jump(dest,true);else if(!link.url.isEmpty())ui.openUrl(link.url);return;
            }
            ui.bareTap(this);
        });
    }
    void inspect(int p,boolean ocr,Consumer<PdfWords.MapPage> then){
        if(closed||p<0||p>=size())return;var source=doc.index;
        look.execute(()->{
            var result=source.map(p+1,ocr);post(()->{if(!closed&&doc.index==source)then.accept(result);});
        });
    }
    private void cancelNavigation(MotionEvent e){
        MotionEvent cancel=MotionEvent.obtainNoHistory(e);
        try{cancel.setAction(MotionEvent.ACTION_CANCEL);gestures.onTouchEvent(cancel);}
        finally{cancel.recycle();}
        words.endDrag();touch.reset();fling.forceFinished(true);
    }
    private void endNavigation(){
        getParent().requestDisallowInterceptTouchEvent(false);
        ignorePalm=multi=scaling=false;touch.reset();settle();
        if(words.has())ui.repositionBubble(this);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!initialized||closed||size()!=starts.length)return false;
        int a=e.getActionMasked();
        if(a==MotionEvent.ACTION_DOWN){
            // An interrupted vendor stylus stream can omit the final up. A new
            // ACTION_DOWN always starts a fresh gesture, including the first pan.
            if(ink.active)ink.interrupt();
            if(words.dragging())words.endDrag();
            interaction++;multi=false;sliding=false;scaling=false;fling.forceFinished(true);
            ui.active(this);getParent().requestDisallowInterceptTouchEvent(true);
            removeCallbacks(autosave);removeCallbacks(warm);ignorePalm=ink.palm(e);touch.first(e);
        }
        if(a==MotionEvent.ACTION_POINTER_DOWN&&!ink.stylusActive()&&ink.startsPen(e)){
            // A stylus may arrive while the wrist or a fingertip is already touching the glass.
            cancelNavigation(e);ink.interrupt();multi=sliding=scaling=ignorePalm=false;
            interaction++;getParent().requestDisallowInterceptTouchEvent(true);
            ink.touch(e);ignorePalm=!ink.active;return true;
        }
        if(ink.stylusActive()){
            if(a==MotionEvent.ACTION_POINTER_DOWN)return true;
            if(a==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())!=ink.pointer)return true;
            ink.touch(e);if(a==MotionEvent.ACTION_POINTER_UP)ignorePalm=true;return true;
        }
        if(ignorePalm){
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)endNavigation();
            return true;
        }
        if(multi||e.getPointerCount()>1){
            if(!multi){cancelNavigation(e);ink.interrupt();ui.hideBubble(this);multi=true;interaction++;}
            touch.multi(e);
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)endNavigation();
            return true;
        }
        if(words.touch(e))return true;
        if(ink.touch(e))return true;
        // Never turn a stylus press outside the paper (or on a locked layer) into a page drag.
        if(a==MotionEvent.ACTION_DOWN&&ink.startsPen(e)){ignorePalm=true;return true;}
        if(a==MotionEvent.ACTION_UP&&touch.turn(e))cancelNavigation(e);
        else gestures.onTouchEvent(e);
        if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)endNavigation();
        return true;
    }
    @Override public boolean onGenericMotionEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_SCROLL){
            float v=e.getAxisValue(MotionEvent.AXIS_VSCROLL);if((e.getMetaState()&KeyEvent.META_CTRL_ON)!=0&&!doc.locked)zoomAt(zoom*(1+v*.09f),e.getX(),e.getY());
            else move(-e.getAxisValue(MotionEvent.AXIS_HSCROLL)*dp(52),-v*dp(52));settle();return true;
        }return super.onGenericMotionEvent(e);
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public void close(){
        if(closed)return;save();closed=true;removeCallbacks(warm);removeCallbacks(autosave);look.shutdownNow();ink.close();tiles.close();doc.close();
    }
}
