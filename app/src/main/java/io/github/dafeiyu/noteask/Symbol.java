package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import androidx.core.graphics.PathParser;
import java.util.*;
import org.json.JSONObject;

/** Scalable stroke icons. Static paths and attribution are in assets/lucide-*. */
class Symbol extends View {
    private static JSONObject source;
    private static final Map<String,Path> paths=new HashMap<>();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Path path;
    private int tint;
    private float size;
    private int fill;
    private boolean solid;

    static synchronized Path lookup(Context c,String name){
        Path p=paths.get(name);if(p!=null)return p;
        try{
            if(source==null)try(var in=c.getAssets().open("lucide-paths.json")){
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1)bytes.write(buf,0,n);
                source=new JSONObject(bytes.toString("UTF-8"));
            }
            p=PathParser.createPathFromPathData(source.optString(name,"M5 12 H19 M12 5 V19"));
        }catch(Exception ignored){p=new Path();p.addCircle(12,12,8,Path.Direction.CW);}
        paths.put(name,p);return p;
    }
    Symbol(Context c,String name,String description,int color,int dp,OnClickListener tap){
        super(c);path=lookup(c,name);tint=color;size=Ui.dp(c,dp);
        paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        setContentDescription(description);
        if(tap!=null){
            setOnClickListener(tap);setFocusable(true);
            setTooltipText(description);setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x25476aff),null,Ui.bg(Color.WHITE,13,c)));
        }else setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    Symbol name(String value){path=lookup(getContext(),value);invalidate();return this;}
    Symbol tint(int value){tint=value;invalidate();return this;}
    Symbol fill(int value){fill=value;invalidate();return this;}
    Symbol solid(boolean value){solid=value;invalidate();return this;}
    @Override public void setEnabled(boolean enabled){super.setEnabled(enabled);setAlpha(enabled?1f:.34f);}
    @Override protected void onDraw(Canvas canvas){
        int w=getWidth(),h=getHeight();
        if(fill!=0){
            float radius=Math.min(Math.min(w,h)/2f,Ui.dp(getContext(),12));paint.setStyle(Paint.Style.FILL);paint.setColor(fill);
            canvas.drawRoundRect(0,0,w,h,radius,radius,paint);
        }
        float edge=Math.min(size,Math.min(w,h)*.84f);if(edge<=0)return;
        canvas.save();canvas.translate((w-edge)/2,(h-edge)/2);canvas.scale(edge/24f,edge/24f);
        paint.setStyle(solid?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);paint.setStrokeWidth(solid?1.4f:1.85f);
        paint.setColor(tint);canvas.drawPath(path,paint);canvas.restore();
    }
}
