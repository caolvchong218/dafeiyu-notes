package io.github.dafeiyu.noteask;

import android.graphics.*;
import java.util.*;
import org.json.*;

/** Immutable after a transaction. Coordinates are in the page's original, unrotated paper space. */
final class InkMark {
    String id=Book.uuid(),layer="default",kind="pen",text="",link="",asset="";
    String quotation="",surrounding="";
    float[] anchors=new float[0];
    int color=0xff1b2533;
    float width=4;
    // Existing documents keep their original pressure curve even after changing preferences.
    int response=PenPressure.LEGACY;
    int light,firm;
    boolean highRange;
    boolean revealed;
    long time=System.currentTimeMillis();
    float[] pts=new float[0];
    private Path line;
    Path nib;
    private RectF box;
    InkMark(){}
    static InkMark parse(String raw)throws JSONException{
        JSONObject j=new JSONObject(raw);InkMark mark=new InkMark();
        mark.id=j.optString("id",mark.id);mark.kind=j.optString("kind","pen");mark.layer=j.optString("layer","default");
        mark.color=j.optInt("color",mark.color);mark.width=(float)j.optDouble("width",4);
        mark.response=Math.max(PenPressure.LEGACY,Math.min(100,j.optInt("nib",PenPressure.LEGACY)));
        int light=j.optInt("light",0),firm=j.optInt("firm",0);
        if(mark.response>0&&PenPressure.range(light,firm)){mark.light=light;mark.firm=firm;mark.highRange=j.optBoolean("highRange",false);}
        mark.text=j.optString("text");mark.link=j.optString("link");mark.asset=j.optString("asset");
        mark.time=j.optLong("t",System.currentTimeMillis());mark.revealed=j.optBoolean("revealed");
        mark.quotation=j.optString("quotation");mark.surrounding=j.optString("surrounding");
        var anchors=j.optJSONArray("anchors");
        if(anchors!=null&&anchors.length()%4==0&&anchors.length()<=16000){
            mark.anchors=new float[anchors.length()];
            for(int i=0;i<mark.anchors.length;i++){
                float value=(float)anchors.getDouble(i);if(!Float.isFinite(value)||Math.abs(value)>100000000)throw new JSONException("Invalid anchor");
                mark.anchors[i]=value;
            }
        }
        JSONArray values=j.getJSONArray("pts");int n=values.length();
        if(n<3||n>1500000||n%3!=0)throw new JSONException("Invalid points");
        mark.pts=new float[n];for(int i=0;i<n;i++){float f=(float)values.getDouble(i);if(!Float.isFinite(f)||Math.abs(f)>100000000)throw new JSONException("Invalid coordinate");mark.pts[i]=f;}
        if(!Float.isFinite(mark.width)||mark.width<=0||mark.width>10000)mark.width=4;
        return mark;
    }
    String encode(){
        try{
            JSONObject j=new JSONObject().put("id",id).put("kind",kind).put("layer",layer).put("t",time)
                .put("width",(double)width).put("color",color);
            if(response>=0&&"pen".equals(kind)){
                j.put("nib",response);if(response>0&&highRange)j.put("highRange",true);
                if(response>0&&PenPressure.range(light,firm))j.put("light",light).put("firm",firm);
            }
            if(!text.isEmpty())j.put("text",text);if(!link.isEmpty())j.put("link",link);if(!asset.isEmpty())j.put("asset",asset);
            if(revealed)j.put("revealed",true);
            if(!quotation.isEmpty())j.put("quotation",quotation);
            if(!surrounding.isEmpty())j.put("surrounding",surrounding);
            if(anchors.length>0){JSONArray links=new JSONArray();for(float v:anchors)links.put((double)v);j.put("anchors",links);}
            String s=j.toString();StringBuilder buf=new StringBuilder(s.length()+pts.length*8);
            buf.append(s,0,s.length()-1).append(",\"pts\":[");
            for(int i=0;i<pts.length;i++){if(i>0)buf.append(',');buf.append(pts[i]);}
            return buf.append("]}").toString();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    InkMark copy(boolean fresh){
        InkMark m=new InkMark();if(!fresh){m.id=id;m.time=time;}
        m.kind=kind;m.layer=layer;m.text=text;m.asset=asset;m.link=link;m.revealed=revealed;
        m.quotation=quotation;m.surrounding=surrounding;m.anchors=anchors.clone();
        m.color=color;m.width=width;m.response=response;m.light=light;m.firm=firm;m.highRange=highRange;m.pts=pts.clone();return m;
    }
    InkMark transform(float fromX,float fromY,float scale,float dx,float dy,boolean fresh){
        InkMark m=copy(fresh);m.width*=Math.abs(scale);
        for(int i=0;i<m.pts.length;i+=3){
            m.pts[i]=(m.pts[i]-fromX)*scale+fromX+dx;m.pts[i+1]=(m.pts[i+1]-fromY)*scale+fromY+dy;
        }
        return m;
    }
    boolean marker(){return "marker".equals(kind)||"highlight".equals(kind);}
    boolean rectangle(){return switch(kind){case "rect","ellipse","tape","highlight","image","text","comment","annotation","link","audio","sticker","quote","triangle"->true;default->false;};}
    String evidence(){
        if(!"annotation".equals(kind))return text;
        return "〔批注所指原文〕"+quotation+"\n〔原文前后〕"+surrounding+"\n〔读者批注，可能是疑问或假设，非教材结论〕"+text;
    }
    RectF paintBounds(){
        RectF area=bounds();for(int i=0;i+3<anchors.length;i+=4)area.union(anchors[i],anchors[i+1],anchors[i+2],anchors[i+3]);return area;
    }
    RectF raw(){
        if(box==null){
            if(pts.length<3)return new RectF();
            float a=pts[0],b=pts[1],c=a,d=b;
            for(int i=3;i+2<pts.length;i+=3){a=Math.min(a,pts[i]);b=Math.min(b,pts[i+1]);c=Math.max(c,pts[i]);d=Math.max(d,pts[i+1]);}
            if(pts.length==3&&rectangle()){
                c=a+Math.max(120,Math.min(650,(text.length()+2)*width));d=b+width*1.6f;
            }
            box=new RectF(a,b,c,d);
        }
        return new RectF(box);
    }
    RectF bounds(){RectF r=raw();float pad=Math.max(1,width*(response>0&&"pen".equals(kind)?(firm>0?1.28f:1.04f):.75f));r.inset(-pad,-pad);return r;}
    float radiusAt(int i){
        return "pen".equals(kind)&&response>=0?PenPressure.radius(width,pts[i+2],response,light,firm,highRange):width*.6f;
    }
    static float distance(float x,float y,float ax,float ay,float bx,float by){
        float dx=bx-ax,dy=by-ay,dd=dx*dx+dy*dy;
        float t=dd==0?0:Math.min(1,Math.max(0,((x-ax)*dx+(y-ay)*dy)/dd));
        float u=x-ax-t*dx,v=y-ay-t*dy;return (float)Math.sqrt(u*u+v*v);
    }
    boolean hit(float x,float y,float radius){
        RectF r=bounds();r.inset(-radius,-radius);if(!r.contains(x,y))return false;
        if(rectangle())return true;
        if(pts.length==3)return Math.hypot(pts[0]-x,pts[1]-y)<=radius+radiusAt(0);
        for(int i=3;i<pts.length;i+=3)if(distance(x,y,pts[i-3],pts[i-2],pts[i],pts[i+1])<=radius+Math.max(radiusAt(i-3),radiusAt(i)))return true;
        return false;
    }
    /** Split only the stroke intervals inside the eraser disc. Shapes remain indivisible. */
    List<InkMark> erasePart(float x,float y,float radius){
        ArrayList<InkMark> pieces=new ArrayList<>();
        if(!hit(x,y,radius)){pieces.add(this);return pieces;}
        if(rectangle()||pts.length<6||kind.equals("line")||kind.equals("arrow"))return pieces;
        Points part=new Points();
        for(int i=0;i<pts.length;i+=3){
            int n=1;float len=0;
            if(i>0){len=(float)Math.hypot(pts[i]-pts[i-3],pts[i+1]-pts[i-2]);n=Math.max(1,Math.min(140,(int)Math.ceil(len/Math.max(1,radius*.5f))));}
            for(int k=1;k<=n;k++){
                float offset=i==0?0:1-k/(float)n;
                float px=i==0?pts[0]:pts[i]+(pts[i-3]-pts[i])*offset;
                float py=i==0?pts[1]:pts[i+1]+(pts[i-2]-pts[i+1])*offset;
                float force=i==0?pts[2]:pts[i+2]+(pts[i-1]-pts[i+2])*offset;
                float reach="pen".equals(kind)&&response>=0?PenPressure.radius(width,force,response,light,firm,highRange):width*.45f;
                if(Math.hypot(px-x,py-y)<radius+reach){
                    if(part.count>=6){InkMark piece=copy(true);piece.pts=part.finish();pieces.add(piece);}part=new Points();
                }else part.add(px,py,force);
            }
        }
        if(part.count>=6){InkMark piece=copy(true);piece.pts=part.finish();pieces.add(piece);}
        return pieces;
    }
    Path path(){
        if(line!=null)return line;line=new Path();if(pts.length<3)return line;
        line.moveTo(pts[0],pts[1]);
        if(pts.length==3){line.rLineTo(.02f,.02f);return line;}
        if(kind.equals("polyline")||kind.equals("line")||kind.equals("underline")||kind.equals("strike")){
            for(int i=3;i<pts.length;i+=3)line.lineTo(pts[i],pts[i+1]);
        }else{
            for(int i=3;i<pts.length;i+=3)line.quadTo(pts[i-3],pts[i-2],(pts[i-3]+pts[i])*.5f,(pts[i-2]+pts[i+1])*.5f);
            line.lineTo(pts[pts.length-3],pts[pts.length-2]);
        }
        return line;
    }
    static final class Points {
        float[] a=new float[192];int count;
        void add(float x,float y,float p){
            if(count>=1499997)return;
            if(count+3>a.length)a=Arrays.copyOf(a,a.length*2);
            a[count++]=x;a[count++]=y;a[count++]=p;
        }
        float[] finish(){return Arrays.copyOf(a,count);}
        int length(){return count/3;}
        float x(){return a[count-3];}float y(){return a[count-2];}
    }
}
