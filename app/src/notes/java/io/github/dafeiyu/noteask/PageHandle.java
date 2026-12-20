package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import java.util.concurrent.*;

/** Transparent elsewhere. One touch target at the current page and a live, transient seek preview. */
final class PageHandle extends View {
    final PaperViewport paper;
    final DeskActivity ui;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final RectF tab=new RectF();
    int candidate=-1,previewNo=-1;
    float down,delta,seek;
    boolean active,drag;
    Bitmap preview;
    Future<?> pending;
    PageHandle(PaperViewport p){
        super(p.ui);paper=p;ui=p.ui;setContentDescription("拖动翻页，轻点输入页码");setFocusable(true);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));paint.setTextAlign(Paint.Align.CENTER);
    }
    float d(float x){return ui.dp(x);}
    float range(){return Math.max(1,getHeight()-d(86));}
    float center(int n){if(paper.size()==1)return getHeight()*.57f;return d(43)+range()*n/Math.max(1,paper.size()-1);}
    void refresh(){setContentDescription("第 "+(paper.page()+1)+" 页，共 "+paper.size()+" 页。拖动翻页，轻点跳页");invalidate();}
    @Override protected void onDraw(Canvas c){
        if(!ui.options.getBoolean("pageBubble",true)||paper.closed)return;
        int index=active?candidate:paper.page();int w=getWidth();float y=drag?seek:center(index);
        String label=String.valueOf(index+1);
        paint.setTextSize(d(11.5f));float width=Math.max(d(31),paint.measureText(label)+d(15));
        tab.set(w-width,y-d(20),w+d(10),y+d(20));
        if(drag){
            paint.setColor(0x698595ae);paint.setStrokeWidth(d(2));c.drawLine(w-d(5),d(36),w-d(5),getHeight()-d(36),paint);
        }
        paint.setShadowLayer(d(4),0,d(1),0x2831486a);paint.setColor(drag?0xff3366eb:ui.dark?0xf736414f:0xf7ffffff);
        c.drawRoundRect(tab,d(11),d(11),paint);paint.clearShadowLayer();
        paint.setColor(drag?0xffffffff:ui.dark?0xffeef2ff:0xff55637a);
        c.drawText(label,tab.left+width*.5f,y-(paint.ascent()+paint.descent())*.5f,paint);
        float x=tab.left+width*.5f;paint.setStrokeWidth(d(.88f));paint.setStrokeCap(Paint.Cap.ROUND);
        for(int side:new int[]{-1,1})c.drawLine(x-d(4),y+side*d(12),x+d(4),y+side*d(12),paint);
        if(!drag)return;
        float pw=Math.min(d(132),w*.54f),ph=Math.min(Math.max(1,getHeight()-d(16)),d(173));
        float top=Math.max(d(6),Math.min(getHeight()-d(6)-ph,y-ph*.5f)),left=tab.left-pw-d(12);
        RectF frame=new RectF(left,top,left+pw,top+ph);
        paint.setShadowLayer(d(10),0,d(4),0x3533436a);paint.setColor(ui.white);
        c.drawRoundRect(frame,d(13),d(13),paint);paint.clearShadowLayer();
        if(preview!=null&&!preview.isRecycled()){
            var box=new RectF(left+d(8),top+d(8),left+pw-d(8),top+ph-d(32));float fit=Math.min(box.width()/preview.getWidth(),box.height()/preview.getHeight());
            float a=preview.getWidth()*fit/2,b=preview.getHeight()*fit/2;
            paint.setAlpha(previewNo==candidate?255:115);
            c.drawBitmap(preview,null,new RectF(box.centerX()-a,box.centerY()-b,box.centerX()+a,box.centerY()+b),paint);
            paint.setAlpha(255);
        }
        paint.setColor(ui.ink);paint.setTextSize(d(12));c.drawText((index+1)+" / "+paper.size(),frame.centerX(),frame.bottom-d(12),paint);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!ui.options.getBoolean("pageBubble",true)||paper.closed)return false;
        float y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {
                if(paper.ink.stylusWrites&&InkInput.isPen(e.getToolType(0)))return false;
                if(e.getX()<tab.left-d(10)||Math.abs(y-tab.centerY())>d(25))return false;
                ui.active(paper);paper.fling.forceFinished(true);getParent().requestDisallowInterceptTouchEvent(true);
                active=true;drag=false;down=y;candidate=paper.page();delta=y-center(candidate);seek=center(candidate);
                previewNo=-1;preview=null;return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                if(!active)return false;
                if(Math.abs(y-down)>d(4))drag=true;
                if(drag){
                    seek=PaperViewport.clamp(y-delta,d(43),d(43)+range());
                    int wanted=Math.round((seek-d(43))/range()*Math.max(0,paper.size()-1));
                    candidate=wanted;
                    if(previewNo!=candidate&&pending==null&&!scheduled){scheduled=true;postOnAnimation(load);}
                    invalidate();
                }return true;
            }
            case MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                if(!active)return false;boolean go=drag;active=drag=false;removeCallbacks(load);
                scheduled=false;generation++;if(pending!=null){pending.cancel(false);pending=null;}
                if(e.getActionMasked()==MotionEvent.ACTION_UP){if(go)paper.jump(candidate,true);else performClick();}
                invalidate();getParent().requestDisallowInterceptTouchEvent(false);return true;
            }
        }
        return active;
    }
    final Runnable load=this::load;
    int generation;boolean scheduled;
    void load(){
        scheduled=false;
        if(!drag||paper.closed||candidate<0||candidate>=paper.size()||pending!=null)return;
        int stamp=++generation;int page=candidate;var pageCopy=paper.doc.pages.get(page);
        var model=paper.doc;
        pending=Shelf.PREVIEWS.submit(()->{
            try{
                Bitmap bmp=PageOutput.render(model.book,pageCopy,InkStore.read(model.book,pageCopy.id),model.layers,350,true,true);
                post(()->{
                    if(stamp!=generation||paper.closed||!drag){bmp.recycle();return;}
                    pending=null;preview=bmp;previewNo=page;invalidate();
                    if(candidate!=page){scheduled=true;postOnAnimation(load);}
                });
            }catch(Exception|OutOfMemoryError ignored){post(()->{if(stamp==generation)pending=null;});}
        });
    }
    @Override public boolean performClick(){super.performClick();ui.askPage(paper);return true;}
    @Override protected void onDetachedFromWindow(){generation++;active=drag=scheduled=false;removeCallbacks(load);if(pending!=null)pending.cancel(false);pending=null;preview=null;super.onDetachedFromWindow();}
}
