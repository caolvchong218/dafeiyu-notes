package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import android.util.LruCache;
import android.view.View;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

/** One PdfRenderer per view. Keep coarse previews during a pinch, then replace only visible screen tiles. */
final class PageTiles implements AutoCloseable {
    private final View target;
    private final DeskBook doc;
    private final HandlerThread thread=new HandlerThread("paper-raster",android.os.Process.THREAD_PRIORITY_DISPLAY+2);
    private final Handler jobs;
    private final Paint draw=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
    private final Paint paper=new Paint(draw);
    private final Map<Integer,PageTone.Style> styles=new ConcurrentHashMap<>();
    private final Set<Integer> resolving=ConcurrentHashMap.newKeySet();
    private boolean dark;
    private final LruCache<String,Bitmap> bitmaps=new LruCache<>((int)Math.min(60L<<20,Runtime.getRuntime().maxMemory()/7)){
        @Override protected int sizeOf(String key,Bitmap b){return b.getAllocationByteCount();}
    };
    final Set<String> pending=ConcurrentHashMap.newKeySet(),failed=ConcurrentHashMap.newKeySet();
    volatile Set<String> desired=Set.of();
    private HashSet<String> now;
    private PdfRenderer renderer;
    private volatile boolean closed;
    boolean error;
    static final int TILE=676;
    PageTiles(View target,DeskBook doc){this.target=target;this.doc=doc;thread.start();jobs=new Handler(thread.getLooper());}
    void start(){now=new HashSet<>();}
    void end(){desired=now;}
    void theme(boolean dark){
        this.dark=dark;
        paper.setColorFilter(dark?new ColorMatrixColorFilter(new float[]{-.84f,0,0,0,241,0,-.84f,0,0,243,0,0,-.82f,0,248,0,0,0,1,0}):null);
    }
    boolean darkBackground(Book.Page p){
        if(!dark)return false;
        if(p.source<0)return !p.data.has("image");
        var style=styles.get(p.source);return style!=null&&style.invert;
    }
    private PageTone.Style appearance(int n){
        if(!dark)return PageTone.PHOTO;
        PageTone.Style style=styles.get(n);
        if(style==null&&resolving.add(n)){
            var index=doc.index;
            jobs.post(()->{
                if(closed)return;
                PageTone.Style result;
                try{result=index.pdf.inspect(n,PageTone::inspect);}
                catch(Exception|LinkageError|OutOfMemoryError|StackOverflowError ignored){result=PageTone.PHOTO;}
                if(index==doc.index)styles.put(n,result);
                resolving.remove(n);if(!closed)target.postInvalidateOnAnimation();
            });
        }
        return style;
    }
    private void drawPart(Canvas c,Bitmap bmp,RectF dest,Book.Page page,PageTone.Style tone){
        if(tone==null)return;
        c.drawBitmap(bmp,null,dest,tone.invert?paper:draw);
        for(RectF area:tone.photos){
            float x=area.left*page.width,y=area.top*page.height,r=area.right*page.width,b=area.bottom*page.height;
            if(!dest.intersects(x,y,r,b))continue;
            c.save();c.clipRect(x,y,r,b);c.drawBitmap(bmp,null,dest,draw);c.restore();
        }
    }
    private Bitmap lookup(String key,int source,int w,int h,int x,int y,int tw,int th,boolean base){
        now.add(key);
        Bitmap result=bitmaps.get(key);
        if(result!=null||failed.contains(key)||closed||!pending.add(key))return result;
        final HashSet<String> frame=now;
        jobs.post(()->{
            try{
                if(closed||frame!=now&&!desired.contains(key)||bitmaps.get(key)!=null)return;
                if(renderer==null)renderer=new PdfRenderer(ParcelFileDescriptor.open(doc.book.pdf(),ParcelFileDescriptor.MODE_READ_ONLY));
                try(PdfRenderer.Page page=renderer.openPage(source)){
                    Bitmap b=Bitmap.createBitmap(Math.max(1,tw),Math.max(1,th),Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.WHITE);Matrix transform=new Matrix();
                    transform.setScale((float)w/page.getWidth(),(float)h/page.getHeight());transform.postTranslate(-x,-y);
                    page.render(b,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    if(!closed)bitmaps.put(key,b);else b.recycle();
                }
            }catch(OutOfMemoryError ex){bitmaps.evictAll();failed.add(key);}
            catch(Exception ex){failed.add(key);if(base&&!error){error=true;target.post(()->doc.warn.accept("有一页暂时无法显示，请检查源文件"));}}
            finally{pending.remove(key);if(!closed&&desired.contains(key))target.postInvalidateOnAnimation();}
        });
        return null;
    }
    void paint(Canvas canvas,Book.Page page,RectF clip,float scale,boolean moving){
        int n=page.source;String id=Integer.toString(n);float longest=Math.max(page.width,page.height);
        PageTone.Style style=appearance(n);
        float previewScale=820f/longest;int w=Math.max(1,Math.round(page.width*previewScale)),h=Math.max(1,Math.round(page.height*previewScale));
        Bitmap base=lookup(id,n,w,h,0,0,w,h,true);
        if(base!=null)drawPart(canvas,base,new RectF(0,0,page.width,page.height),page,style);
        float need=longest*scale;
        if(need<880||moving&&need<1250)return;
        int step=Math.max(0,Math.min(10,(int)Math.ceil(Math.log(need/1140)/Math.log(1.37))));
        float zoom=(float)(1140*Math.pow(1.37,step)/longest);
        int width=Math.max(1,Math.round(page.width*zoom)),height=Math.max(1,Math.round(page.height*zoom));
        int left=Math.max(0,(int)(clip.left*zoom)/TILE),right=Math.min((width-1)/TILE,(int)(clip.right*zoom)/TILE);
        int top=Math.max(0,(int)(clip.top*zoom)/TILE),bottom=Math.min((height-1)/TILE,(int)(clip.bottom*zoom)/TILE);
        float dx=page.width/width,dy=page.height/height;
        for(int row=top;row<=bottom;row++)for(int col=left;col<=right;col++){
            int x=col*TILE,y=row*TILE,tw=Math.min(width-x,TILE+1),th=Math.min(height-y,TILE+1);
            String key=id+"/"+step+"/"+col+"/"+row;
            Bitmap b=moving?bitmaps.get(key):lookup(key,n,width,height,x,y,tw,th,false);
            if(b!=null)drawPart(canvas,b,new RectF(x*dx,y*dy,(x+tw)*dx,(y+th)*dy),page,style);
        }
    }
    @Override public void close(){
        closed=true;jobs.removeCallbacksAndMessages(null);
        jobs.post(()->{if(renderer!=null)renderer.close();renderer=null;bitmaps.evictAll();thread.quitSafely();});
    }
}
