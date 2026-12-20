package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.text.*;
import android.util.LruCache;
import java.io.File;
import java.util.*;

/** Paper and annotation renderer shared by the live desk, thumbnails and exported copies. */
final class PaperPaint {
    private static final LruCache<String,Bitmap> assets=new LruCache<>(28*1024*1024){
        @Override protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    static Bitmap media(Book book,String id){
        if(id==null||id.isEmpty())return null;
        String key=book.id+"/"+id;Bitmap b=assets.get(key);if(b!=null)return b;
        try{
            File file=book.asset(id);BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),opts);if(opts.outWidth<=0||opts.outHeight<=0)return null;
            opts.inSampleSize=InboxFiles.imageSample(opts.outWidth,opts.outHeight);opts.inJustDecodeBounds=false;
            b=BitmapFactory.decodeFile(file.getPath(),opts);if(b!=null)assets.put(key,b);return b;
        }catch(RuntimeException e){return null;}
    }
    static void pattern(Canvas c,float width,float height,String name,int bg,float step){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(bg);c.drawRect(0,0,width,height,p);
        if("blank".equals(name))return;
        p.setColor((Color.red(bg)+Color.green(bg)+Color.blue(bg))<310?0x4cb5bed0:0x3a708cb0);p.setStrokeWidth(Math.max(.65f,step*.019f));
        step=Math.max(step,Math.max(width,height)/220f);
        Rect clip=c.getClipBounds();float x0=Math.max(step,(int)(clip.left/step)*step),x1=Math.min(width,clip.right+step);
        float y0=Math.max(step,(int)(clip.top/step)*step),y1=Math.min(height,clip.bottom+step);
        if("dots".equals(name)){
            p.setColor(0x748098b6);for(float y=y0;y<y1;y+=step)for(float x=x0;x<x1;x+=step)c.drawCircle(x,y,Math.max(.85f,step*.046f),p);
        }else{
            for(float y=y0;y<y1;y+=step)c.drawLine(0,y,width,y,p);
            if("grid".equals(name))for(float x=x0;x<x1;x+=step)c.drawLine(x,0,x,height,p);
            if("cornell".equals(name)){
                p.setColor(0x7ac76c69);p.setStrokeWidth(step*.044f);
                c.drawLine(width*.25f,0,width*.25f,height*.83f,p);c.drawLine(0,height*.83f,width,height*.83f,p);
            }
        }
    }
    static void backdrop(Canvas c,Book b,Book.Page page){
        pattern(c,page.width,page.height,page.data.optString("template","blank"),page.data.optInt("color",-1),
            (float)page.data.optDouble("spacing",Math.max(18,page.width/29f)));
        if(page.data.has("image")){
            Bitmap photo=media(b,page.data.optString("image"));
            if(photo!=null)c.drawBitmap(photo,null,new RectF(0,0,page.width,page.height),new Paint(Paint.FILTER_BITMAP_FLAG));
        }
    }
    static boolean visible(JSONArrayView layers,String key){
        return layers==null||layers.visible(key);
    }
    interface JSONArrayView {boolean visible(String key);}
    static final class Brush {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG|Paint.FILTER_BITMAP_FLAG);
        final float[] hsv=new float[3];
        Brush(){p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
        static float radius(float width,float pressure){return PenPressure.radius(width,pressure,PenPressure.LEGACY);}
        // A single fill avoids dark joints on translucent ink. Join the two sides of a
        // pressure-sensitive ribbon and round its ends, even when the pen only made a dot.
        static Path nibPath(float[] a,float width,int response){
            return nibPath(a,width,response,0,0);
        }
        static Path nibPath(float[] a,float width,int response,int light,int firm){
            return nibPath(a,width,response,light,firm,false);
        }
        static Path nibPath(float[] a,float width,int response,int light,int firm,boolean highRange){
            if(response<0)return brushShape(a,width);
            int n=a.length/3;Path path=new Path();
            if(n==0)return path;
            float pressure=a[2],r=PenPressure.radius(width,pressure,response,light,firm,highRange);
            if(n==1){path.addCircle(a[0],a[1],r,Path.Direction.CW);return path;}
            float bx=a[0],by=a[1];float[] edge=new float[n*4];
            float tx=1,ty=0,firstX=1,firstY=0,firstR=r;
            for(int i=0;i<n;i++){
                int j=i*3,k=Math.max(0,j-3),z=Math.min(a.length-3,j+3);
                float dx=a[z]-a[k],dy=a[z+1]-a[k+1],len=(float)Math.hypot(dx,dy);
                if(len>.0001f){tx=dx/len;ty=dy/len;}
                if(i==0){firstX=tx;firstY=ty;}
                float dist=(float)Math.hypot(a[j]-bx,a[j+1]-by);
                pressure=PenPressure.filter(pressure,a[j+2],dist,width);
                r=PenPressure.radius(width,pressure,response,light,firm,highRange);bx=a[j];by=a[j+1];
                int o=i*4;edge[o]=bx-ty*r;edge[o+1]=by+tx*r;edge[o+2]=bx+ty*r;edge[o+3]=by-tx*r;
            }
            path.moveTo(edge[0],edge[1]);
            for(int i=4;i<edge.length-4;i+=4)path.quadTo(edge[i],edge[i+1],(edge[i]+edge[i+4])*.5f,(edge[i+1]+edge[i+5])*.5f);
            int end=edge.length-4;path.lineTo(edge[end],edge[end+1]);
            float tip=r*1.333333f;
            path.cubicTo(edge[end]+tx*tip,edge[end+1]+ty*tip,edge[end+2]+tx*tip,edge[end+3]+ty*tip,edge[end+2],edge[end+3]);
            for(int i=end-4;i>0;i-=4)path.quadTo(edge[i+2],edge[i+3],(edge[i+2]+edge[i-2])*.5f,(edge[i+3]+edge[i-1])*.5f);
            path.lineTo(edge[2],edge[3]);tip=firstR*1.333333f;
            path.cubicTo(edge[2]-firstX*tip,edge[3]-firstY*tip,edge[0]-firstX*tip,edge[1]-firstY*tip,edge[0],edge[1]);
            path.close();return path;
        }
        static Path brushShape(float[] a,float width){
            Path shape=new Path();int n=a.length/3;if(n==0)return shape;
            if(n==1){shape.addCircle(a[0],a[1],radius(width,a[2]),Path.Direction.CW);return shape;}
            float[] sides=new float[n*4];
            float nx=0,ny=1;float smoothed=a[2];
            for(int i=0;i<n;i++){
                int j=i*3,k=Math.max(0,j-3),z=Math.min(a.length-3,j+3);
                float dx=a[z]-a[k],dy=a[z+1]-a[k+1],len=(float)Math.hypot(dx,dy);
                if(len>.01f){nx=-dy/len;ny=dx/len;}
                smoothed=smoothed*.55f+a[j+2]*.45f;
                float r=radius(width,smoothed);int o=i*4;
                sides[o]=a[j]+nx*r;sides[o+1]=a[j+1]+ny*r;sides[o+2]=a[j]-nx*r;sides[o+3]=a[j+1]-ny*r;
            }
            shape.moveTo(sides[0],sides[1]);
            for(int i=4;i<sides.length;i+=4)shape.quadTo(sides[i-4],sides[i-3],(sides[i]+sides[i-4])/2,(sides[i+1]+sides[i-3])/2);
            int e=sides.length-4;shape.lineTo(sides[e],sides[e+1]);
            float cap=radius(width,smoothed)*1.37f;
            shape.quadTo(a[a.length-3]+ny*cap,a[a.length-2]-nx*cap,sides[e+2],sides[e+3]);
            for(int i=e-4;i>=0;i-=4)shape.quadTo(sides[i+6],sides[i+7],(sides[i+2]+sides[i+6])/2,(sides[i+3]+sides[i+7])/2);
            shape.lineTo(sides[2],sides[3]);shape.close();return shape;
        }
        void stroke(Canvas c,Book b,InkMark m){stroke(c,b,m,m.color);}
        void stroke(Canvas c,Book b,InkMark m,int color){
            if(m.pts.length<3)return;
            p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(m.width);p.setPathEffect(null);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            int alpha=Color.alpha(color);float[] a=m.pts;int last=a.length-3;
            switch(m.kind){
                case "pen" -> {
                    p.setStyle(Paint.Style.FILL);if(m.nib==null)m.nib=nibPath(a,m.width,m.response,m.light,m.firm,m.highRange);c.drawPath(m.nib,p);
                }
                case "pencil" -> {
                    p.setAlpha((int)(alpha*.60f));p.setStrokeWidth(m.width*.9f);c.drawPath(m.path(),p);
                    p.setAlpha((int)(alpha*.35f));p.setStrokeWidth(m.width*.46f);c.drawPath(m.path(),p);
                    int seed=m.id.hashCode();p.setStrokeWidth(m.width*.18f);
                    for(int i=0;i<a.length;i+=3){seed=seed*1664525+1013904223;float x=(seed&255)/255f-.5f,y=((seed>>8)&255)/255f-.5f;c.drawPoint(a[i]+x*m.width,a[i+1]+y*m.width,p);}
                }
                case "rainbow" -> {
                    hsv[1]=.72f;hsv[2]=.92f;
                    if(a.length==3)c.drawPoint(a[0],a[1],p);
                    for(int i=3;i<a.length;i+=3){hsv[0]=(i*1.7f)%360;p.setColor(Color.HSVToColor(alpha,hsv));c.drawLine(a[i-3],a[i-2],a[i],a[i+1],p);}
                }
                case "marker" -> {p.setStrokeCap(Paint.Cap.SQUARE);p.setAlpha(Math.min(108,alpha));c.drawPath(m.path(),p);}
                case "highlight" -> {p.setStyle(Paint.Style.FILL);p.setAlpha(Math.min(105,alpha));c.drawRoundRect(m.raw(),2,2,p);}
                case "rect" -> c.drawRect(m.raw(),p);
                case "ellipse" -> c.drawOval(m.raw(),p);
                case "triangle" -> {
                    RectF r=m.raw();Path t=new Path();t.moveTo(r.centerX(),r.top);t.lineTo(r.right,r.bottom);t.lineTo(r.left,r.bottom);t.close();c.drawPath(t,p);
                }
                case "arrow" -> {
                    float dx=a[last]-a[0],dy=a[last+1]-a[1],theta=(float)Math.atan2(dy,dx);
                    c.drawLine(a[0],a[1],a[last],a[last+1],p);
                    float size=Math.max(m.width*4,12);
                    for(float t:new float[]{theta-.51f,theta+.51f})c.drawLine(a[last],a[last+1],a[last]-size*(float)Math.cos(t),a[last+1]-size*(float)Math.sin(t),p);
                }
                case "dashed" -> {float k=Math.max(5,m.width*3);p.setPathEffect(new DashPathEffect(new float[]{k*1.7f,k},0));c.drawPath(m.path(),p);}
                case "tape" -> {
                    p.setStyle(Paint.Style.FILL);RectF r=m.raw();if(!m.revealed)p.setAlpha(255);else p.setAlpha(35);
                    c.drawRoundRect(r,4,4,p);
                    if(!m.revealed){p.setColor(0x43ffffff);p.setStrokeWidth(Math.max(1,m.width*.4f));
                        c.save();c.clipRect(r);for(float x=r.left-r.height();x<r.right;x+=18)c.drawLine(x,r.bottom,x+r.height(),r.top,p);c.restore();}
                }
                case "annotation" -> {
                    p.setColor(color);p.setStyle(Paint.Style.STROKE);
                    for(int i=0;i+3<m.anchors.length;i+=4){
                        float y=m.anchors[i+3]+1;
                        p.setStrokeWidth(Math.max(1f,(m.anchors[i+3]-m.anchors[i+1])*.07f));p.setAlpha(180);
                        c.drawLine(m.anchors[i],y,m.anchors[i+2],y,p);
                    }
                    RectF r=m.raw();float s=Math.max(1,r.width());p.setAlpha(255);p.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(r,s*.3f,s*.3f,p);
                    Path tail=new Path();tail.moveTo(r.left+s*.18f,r.bottom-s*.17f);tail.lineTo(r.left+s*.12f,r.bottom+s*.16f);tail.lineTo(r.left+s*.48f,r.bottom-s*.04f);tail.close();c.drawPath(tail,p);
                    p.setColor(Color.WHITE);p.setStrokeWidth(s*.075f);p.setStrokeCap(Paint.Cap.ROUND);
                    c.drawLine(r.left+s*.25f,r.top+r.height()*.38f,r.right-s*.25f,r.top+r.height()*.38f,p);
                    c.drawLine(r.left+s*.25f,r.top+r.height()*.64f,r.right-s*.39f,r.top+r.height()*.64f,p);
                }
                case "image" -> {Bitmap image=media(b,m.asset);if(image!=null){p.setAlpha(255);c.drawBitmap(image,null,m.raw(),p);}}
                case "text","sticker","link","quote","comment","audio" -> {
                    RectF r=m.raw();float margin=0;
                    p.setStyle(Paint.Style.FILL);
                    if("comment".equals(m.kind)||"quote".equals(m.kind)||"audio".equals(m.kind)){
                        p.setColor("comment".equals(m.kind)?0xfffff0b5:0xffe5efff);c.drawRoundRect(r,9,9,p);margin=m.width*.4f;
                    }
                    TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);text.setColor(color);
                    text.setTextSize(Math.max(1,m.width));text.setUnderlineText(!m.link.isEmpty());
                    StaticLayout layout=StaticLayout.Builder.obtain(m.text,0,m.text.length(),text,Math.max(1,Math.round(r.width()-margin*2)))
                        .setIncludePad(false).setLineSpacing(2,1.1f).build();
                    c.save();c.translate(r.left+margin,r.top+margin);layout.draw(c);c.restore();
                }
                default -> c.drawPath(m.path(),p);
            }
        }
    }
}
