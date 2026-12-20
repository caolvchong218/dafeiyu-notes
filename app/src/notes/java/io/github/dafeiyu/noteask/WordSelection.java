package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import java.util.*;

final class WordSelection {
    final PaperViewport view;final DeskActivity ui;
    final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    int p=-1,a=-1,z=-1;
    int drag;boolean down,initial;
    PointF last;
    PdfWords.MapPage map;
    final ArrayList<RectF> boxes=new ArrayList<>();
    final ArrayList<Clip> temporary=new ArrayList<>();
    static final class Clip {
        final String quote,id;final ArrayList<RectF> boxes=new ArrayList<>();
        Clip(String key,String text,List<RectF> b){id=key;quote=text;for(RectF r:b)boxes.add(new RectF(r));}
    }
    WordSelection(PaperViewport view){this.view=view;ui=view.ui;restoreClips();}
    private android.content.SharedPreferences marks(){
        return ui.getSharedPreferences(DocumentThreads.key("笔记-"+view.doc.book.id),0);
    }
    private void restoreClips(){
        var p=marks();
        if(!p.contains("clipRects"))return;
        try{
            var parts=new org.json.JSONArray(p.getString("excerpts","[]"));
            var rows=new org.json.JSONArray(p.getString("clipRects","[]"));
            for(int i=0;i<rows.length();i++){
                var row=rows.getJSONObject(i);String id=row.getString("id"),key=row.getString("ref");
                if(view.doc.number(id)<0)continue;
                String quote=null;for(int j=0;j<parts.length();j++)if(key.equals(DocumentThreads.key(parts.getString(j)))){quote=parts.getString(j);break;}
                if(quote==null)continue;
                var data=row.getJSONArray("boxes");var rects=new ArrayList<RectF>();
                for(int j=0;j+3<data.length();j+=4)rects.add(new RectF((float)data.getDouble(j),(float)data.getDouble(j+1),(float)data.getDouble(j+2),(float)data.getDouble(j+3)));
                if(!rects.isEmpty())temporary.add(new Clip(id,quote,rects));
            }
        }catch(Exception ignored){}
    }
    void keepClips(){
        if(temporary.isEmpty()){marks().edit().remove("clipRects").apply();return;}
        try{
            var data=new org.json.JSONArray();
            for(var c:temporary){
                var values=new org.json.JSONArray();
                for(var r:c.boxes)values.put(r.left).put(r.top).put(r.right).put(r.bottom);
                data.put(new org.json.JSONObject().put("id",c.id).put("ref",DocumentThreads.key(c.quote)).put("boxes",values));
            }
            marks().edit().putString("clipRects",data.toString()).apply();
        }catch(Exception ignored){}
    }
    void syncClips(Session s){
        if(temporary.removeIf(c->!s.excerpts.contains(c.quote))){keepClips();view.invalidate();}
    }
    boolean has(){return p>=0&&p<view.size()&&map!=null&&!boxes.isEmpty();}
    boolean dragging(){return drag!=0;}
    void clear(){p=a=z=-1;drag=0;initial=false;map=null;boxes.clear();view.invalidate();ui.hideBubble(view);}
    void start(int page,PointF at,boolean hold){
        clear();view.ink.clearSelection();long ticket=view.interaction;
        Runnable pending=()->{if(ticket==view.interaction&&p<0)ui.showLookup(view);};
        view.postDelayed(pending,230);
        view.inspect(page,true,result->{
            view.removeCallbacks(pending);ui.endLookup(view);
            if(ticket!=view.interaction||page>=view.size())return;
            var pg=view.doc.pages.get(page);float d=view.dp(25)/view.scales[page];int pos=result.nearest(at.x/pg.width,at.y/pg.height,d/pg.width,d/pg.height);
            if(pos<0){
                if(result.glyphs.isEmpty())ui.noText(view,page,at);else ui.emptyLocation(view,page,at);return;
            }
            int[] range=result.word(pos);set(page,result,range[0],range[1]);
            if(hold&&down){drag=2;initial=true;last=at;}else ui.selectionBubble(view);
        });
    }
    void set(int page,PdfWords.MapPage source,int first,int end){
        p=page;map=source;a=first;z=end;update();
    }
    void update(){
        boxes.clear();var page=view.doc.pages.get(p);
        for(RectF box:map.highlights(a,z))boxes.add(new RectF(box.left*page.width,box.top*page.height,box.right*page.width,box.bottom*page.height));
        view.invalidate();
    }
    String plain(){return has()?map.excerpt(a,z):"";}
    String quote(){
        StringBuilder result=new StringBuilder("[第"+(p+1)+"页] "+plain());
        if(!has())return result.toString();
        for(var m:view.doc.ink.require(view.doc.pages.get(p).id)){
            if(!m.kind.equals("annotation")||!view.doc.visible(m.layer))continue;
            boolean hit=false;
            for(int i=0;i+3<m.anchors.length&&!hit;i+=4)for(var r:boxes)if(r.intersects(m.anchors[i],m.anchors[i+1],m.anchors[i+2],m.anchors[i+3])){hit=true;break;}
            if(hit)result.append("\n").append(ReadingPlan.cut(m.evidence(),3300));
            if(result.length()>12000)break;
        }
        return result.toString();
    }
    RectF area(){
        RectF out=new RectF();for(var r:boxes)out.union(r);return out;
    }
    RectF crop(){
        if(!has())return null;var page=view.doc.pages.get(p);RectF area=area();
        float dx=Math.max(area.width()*.22f,page.width*.24f),dy=Math.max(area.height()*.3f,page.height*.15f);
        area.inset(-dx,-dy);return new RectF(Math.max(0,area.left/page.width),Math.max(0,area.top/page.height),Math.min(1,area.right/page.width),Math.min(1,area.bottom/page.height));
    }
    void temporary(){
        if(!has())return;String t=quote();for(var c:temporary)if(c.quote.equals(t))return;
        temporary.add(new Clip(view.doc.pages.get(p).id,t,boxes));keepClips();view.invalidate();
    }
    void mark(String kind,int color){
        if(!has()||!view.ink.writable())return;
        var strokes=new ArrayList<InkMark>();String layer=view.doc.layer;
        for(var r:boxes){
            if(r.width()<=0||r.height()<=0)continue;
            var m=new InkMark();m.layer=layer;m.kind=kind;m.color=color;m.width=Math.max(1.2f,r.height()*.084f);
            if(kind.equals("highlight"))m.pts=new float[]{r.left,r.top,1,r.right,r.bottom,1};
            else{float y=kind.equals("strike")?r.centerY():r.bottom;m.pts=new float[]{r.left,y,1,r.right,y,1};}
            if(strokes.isEmpty())m.text=plain();strokes.add(m);
        }
        view.doc.ink.replace(view.doc.pages.get(p).id,List.of(),strokes);clear();
    }
    PointF handle(boolean first){
        var r=boxes.get(first?0:boxes.size()-1);return view.screen(p,first?r.left:r.right,first?r.top:r.bottom);
    }
    boolean touch(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){down=true;initial=false;}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)down=false;
        if(!has())return false;
        float x=e.getX(),y=e.getY();
        if(action==MotionEvent.ACTION_DOWN){
            var h1=handle(true);var h2=handle(false);
            boolean left=Math.hypot(x-h1.x,y-h1.y)<=Math.hypot(x-h2.x,y-h2.y);
            for(int side:left?new int[]{1,2}:new int[]{2,1}){
                PointF loc=handle(side==1);
                if(Math.hypot(loc.x-x,loc.y-y)<=view.dp(23)){drag=side;last=null;ui.hideBubble(view);return true;}
            }
            if(view.ink.tool.equals("pan")||view.ink.tool.equals("select"))return false;
            clear();return false;
        }
        if(drag==0)return false;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){endDrag();return !initial;}
        if(action==MotionEvent.ACTION_MOVE){
            var at=view.coord(p,x,y);if(last!=null&&Math.hypot(at.x-last.x,at.y-last.y)*view.scales[p]<view.dp(4))return true;
            var pg=view.doc.pages.get(p);int point=map.nearest(at.x/pg.width,at.y/pg.height,.16f,.07f);
            if(point>=0){
                if(initial&&point<a)drag=1;
                if(drag==1)a=point;else z=point;
                if(a>z){int t=a;a=z;z=t;drag=drag==1?2:1;}
                last=at;update();ui.hideBubble(view);
                if(!view.isHorizontal()&&!view.infinite()&&y<view.dp(30))view.move(0,-view.dp(9));
                if(!view.isHorizontal()&&!view.infinite()&&y>view.getHeight()-view.dp(30))view.move(0,view.dp(9));
            }
        }
        return true;
    }
    void endDrag(){if(drag!=0){drag=0;if(has())ui.selectionBubble(view);}}
    void paint(Canvas c,int page){
        brush.setStyle(Paint.Style.FILL);brush.setColor(0x4e4788f6);String key=view.doc.pages.get(page).id;
        if(has()&&page==p)for(RectF r:boxes)c.drawRect(r,brush);
        brush.setColor(0x3d5573e8);for(var clip:temporary)if(clip.id.equals(key))for(var r:clip.boxes)c.drawRoundRect(r,3,3,brush);
    }
    void handles(Canvas canvas){
        if(!has())return;brush.setColor(0xff3067df);brush.setStyle(Paint.Style.FILL);
        for(int i=0;i<2;i++){
            RectF r=boxes.get(i==0?0:boxes.size()-1);
            PointF h=handle(i==0);PointF b=view.screen(p,i==0?r.left:r.right,i==0?r.bottom:r.top);
            float len=Math.max(1,(float)Math.hypot(h.x-b.x,h.y-b.y)),off=view.dp(4);
            brush.setStrokeWidth(view.dp(1.6f));canvas.drawLine(h.x,h.y,b.x,b.y,brush);
            canvas.drawCircle(h.x+(h.x-b.x)*off/len,h.y+(h.y-b.y)*off/len,view.dp(5.2f),brush);
        }
    }
}
