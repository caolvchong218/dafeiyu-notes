package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import java.util.*;

/** One transaction per gesture. Multi-pointer navigation cancels an unfinished finger stroke. */
final class InkInput {
    final PaperViewport v;
    final DeskBook doc;
    final DeskActivity ui;
    String tool="pen",drawing;
    boolean active,stylus,partial,onlyMarker,straight,moving,scaling,penOnly,ruler;
    boolean stylusWrites,pressureEnabled,highRange,holdEnabled,holding,temporary;
    int sensitivity,holdDelay,light,firm;
    long heldSince;
    final Runnable hold=this::beginTemporaryEraser;
    final Runnable hint=this::holdFrame;
    float width=4,eraseRadius=13,angle,opacity=1;
    int color=0xff172237,highlight=0xffffdb46,markerColor=0xffffda3a;
    int page=-1,pointer=-1,selectionPage=-1,laserPage=-1;
    long penTime;
    InkMark.Points points;
    InkMark preview,laser;
    PointF start,prev,at;
    float deltaX,deltaY,factor=1;
    final ArrayList<InkMark> selection=new ArrayList<>();
    final HashSet<String> selectedIds=new HashSet<>();
    final LinkedHashMap<String,InkMark> erased=new LinkedHashMap<>();
    final LinkedHashMap<String,InkMark> eraserPieces=new LinkedHashMap<>();
    final RectF selected=new RectF();
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Runnable vanish=()->{laser=null;vRefresh();};
    final Runnable snap=this::snap;
    void vRefresh(){v.invalidate();}
    InkInput(PaperViewport view){
        v=view;ui=v.ui;doc=v.doc;
        var prefs=ui.options;loadInput();partial=prefs.getBoolean("partial",false);
        tool=stylusWrites||!penOnly?lastPen():"pan";
        color=prefs.getInt("inkColor",color);markerColor=prefs.getInt("markerColor",markerColor);width=prefs.getFloat("inkWidth",width);
        eraseRadius=prefs.getFloat("eraserSize",eraseRadius);opacity=prefs.getFloat("inkOpacity",1);
    }
    String lastPen(){
        String k=ui.options.getString("lastPen","pen");
        return "ball".equals(k)||"rainbow".equals(k)||"pencil".equals(k)?k:"pen";
    }
    void loadInput(){
        var prefs=ui.options;
        // Older penOnly=false was also saved when a user only changed a colour.
        // Use an explicit opt-in for drawing with fingers, independently of the active tool.
        penOnly=!prefs.getBoolean("fingerWrites",false);
        stylusWrites=prefs.getBoolean("stylusWrites",true);
        pressureEnabled=prefs.getBoolean("penPressure",true);
        sensitivity=PenPressure.sensitivity(prefs.getInt("pressureGain",PenPressure.DEFAULT));
        light=prefs.getInt("nibLight",PenPressure.LIGHT);firm=prefs.getInt("nibFirm",PenPressure.FIRM);
        if(!PenPressure.range(light,firm)){light=PenPressure.LIGHT;firm=PenPressure.FIRM;}
        highRange="DMG-W00".equalsIgnoreCase(android.os.Build.MODEL)&&!prefs.contains("nibLight")&&!prefs.contains("nibFirm");
        holdEnabled=prefs.getBoolean("holdErase",true);
        holdDelay=PenPressure.delay(prefs.getInt("holdMillis",PenPressure.HOLD_MS));
        if(!holdEnabled||!stylusWrites)cancelHold();
    }
    void armHold(long downTime){
        cancelHold();
        if(!active||!stylus||!stylusWrites||!holdEnabled||ruler||moving||!PenPressure.canHold(drawing))return;
        holding=true;heldSince=downTime;
        long elapsed=Math.max(0,SystemClock.uptimeMillis()-heldSince);
        v.postDelayed(hold,Math.max(0,holdDelay-elapsed));v.postDelayed(hint,Math.max(0,PenPressure.holdStart(holdDelay)-elapsed));
    }
    void holdFrame(){
        if(holding&&active&&!v.closed){
            if(SystemClock.uptimeMillis()-heldSince>=holdDelay){beginTemporaryEraser();return;}
            v.invalidate();v.postOnAnimation(hint);
        }
    }
    void cancelHold(){
        holding=false;v.removeCallbacks(hold);v.removeCallbacks(hint);
    }
    void beginTemporaryEraser(){
        if(!holding||!active||!stylus||!stylusWrites||!holdEnabled||v.closed||!v.isAttachedToWindow()
                ||ui.active!=v||page<0||page>=v.size()||!PenPressure.canHold(drawing))return;
        cancelHold();v.removeCallbacks(snap);straight=false;temporary=true;
        drawing="eraser";preview=null;points=null;prev=at;
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        erase(at);v.invalidate();ui.temporaryEraser(v);
    }
    boolean stylusActive(){return active&&stylus;}
    static boolean isPen(int kind){
        return kind==MotionEvent.TOOL_TYPE_STYLUS||kind==MotionEvent.TOOL_TYPE_ERASER;
    }
    static boolean isPen(MotionEvent e,int index){
        int tool=e.getToolType(index);
        if(isPen(tool))return true;
        // Some dedicated digitizers label the contact as a finger or unknown, but
        // send it through the stylus input source. Never steal fingers in mixed events.
        if(e.getPointerCount()!=1||!e.isFromSource(InputDevice.SOURCE_STYLUS))return false;
        if(tool==MotionEvent.TOOL_TYPE_UNKNOWN)return true;
        var device=e.getDevice();
        return tool==MotionEvent.TOOL_TYPE_FINGER&&device!=null&&
            ("huawei,ts_pen".equalsIgnoreCase(device.getName())||!device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN));
    }
    // Android does not expose TOOL_TYPE_PALM in SDK 35. Check only this
    // additional native identifier, never the reported finger contact area.
    @android.annotation.SuppressLint("WrongConstant")
    static boolean systemPalm(MotionEvent e,int index){
        final int nativePalm=5;
        return e.getToolType(index)==nativePalm;
    }
    boolean startsPen(MotionEvent event){
        int kind=event.getToolType(event.getActionIndex());
        if(!isPen(event,event.getActionIndex())||!stylusWrites)return false;
        if(kind==MotionEvent.TOOL_TYPE_ERASER||event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY)&&ui.options.getBoolean("barrel",true))return true;
        return switch(tool){case "select","text","comment"->false;default->true;};
    }
    boolean palm(MotionEvent event){
        // Size is device-specific. A normal contact may report 1 for the entire
        // gesture. A pen in progress already owns its pointer and ignores the wrist.
        return systemPalm(event,0);
    }
    void tool(String kind){interrupt();tool=kind;v.words.clear();clearSelection();v.invalidate();ui.modelChanged(v);}
    void settings(){
        ui.options.edit().putFloat("inkWidth",width).putFloat("inkOpacity",opacity).putInt("inkColor",color)
            .putInt("markerColor",markerColor).putBoolean("partial",partial).putFloat("eraserSize",eraseRadius).apply();
        ui.modelChanged(v);v.invalidate();
    }
    boolean writable(){
        if(doc.editable(doc.layer))return true;
        ui.info("当前图层已隐藏或锁定");return false;
    }
    void clearSelection(){selection.clear();selectedIds.clear();selected.setEmpty();selectionPage=-1;ui.hideBubble(v);v.invalidate();}
    void select(int p,List<InkMark> marks){
        clearSelection();v.words.clear();
        for(var m:marks)if(doc.visible(m.layer)&&doc.editable(m.layer)){
            selection.add(m);selectedIds.add(m.id);selected.union(m.bounds());
        }
        if(selection.isEmpty())return;selectionPage=p;v.invalidate();ui.inkBubble(v);
    }
    InkMark pick(int p,PointF pos){
        var marks=doc.ink.require(doc.pages.get(p).id);
        for(int i=marks.size()-1;i>=0;i--){var m=marks.get(i);if(doc.visible(m.layer)&&m.hit(pos.x,pos.y,v.dp(4)/v.scales[p]))return m;}
        return null;
    }
    void replaceSelection(List<InkMark> out,boolean select){
        if(selectionPage<0||selection.isEmpty())return;int p=selectionPage;
        doc.ink.replace(doc.pages.get(p).id,new ArrayList<>(selection),out);clearSelection();if(select)select(p,out);
    }
    void recolor(int c){
        ArrayList<InkMark> result=new ArrayList<>();
        for(InkMark m:selection){var copy=m.copy(false);copy.color=c;result.add(copy);}replaceSelection(result,true);
    }
    void toLayer(String id){
        if(!doc.editable(id)){ui.info("目标图层不可编辑");return;}
        var out=new ArrayList<InkMark>();for(var m:selection){var copy=m.copy(false);copy.layer=id;out.add(copy);}replaceSelection(out,true);
    }
    boolean touch(MotionEvent event){
        int action=event.getActionMasked();long now=SystemClock.uptimeMillis();int actionIndex=event.getActionIndex();
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN&&startsPen(event)){
            int kind=event.getToolType(actionIndex);
            stylus=isPen(event,actionIndex);
            if(stylus&&!stylusWrites)return false;
            if(stylus)penTime=now;
            String use=stylus&&"pan".equals(tool)?lastPen():tool;
            if(kind==MotionEvent.TOOL_TYPE_ERASER||stylus&&event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY)&&ui.options.getBoolean("barrel",true))use="eraser";
            float x=event.getX(actionIndex),y=event.getY(actionIndex);int p=v.hit(x,y);if(p<0)return false;
            if(!selection.isEmpty()&&selectionPage==p){
                RectF box=new RectF(selected);v.matrix(p).mapRect(box);boolean corner=Math.hypot(x-box.right,y-box.bottom)<v.dp(22);
                if(corner||box.contains(x,y)){moving=true;scaling=corner;use="transform";ui.hideBubble(v);}
                else if(!tool.equals("pan"))clearSelection();
            }
            if(!moving){
                if(use.equals("pan")||use.equals("select")||use.equals("text")||use.equals("comment")||penOnly&&!stylus)return false;
                if(!use.equals("laser")&&!use.equals("lasso")&&!use.equals("eraser")&&!writable())return true;
            }
            page=p;drawing=use;active=true;straight=false;pointer=event.getPointerId(actionIndex);
            start=at=v.coord(p,x,y);prev=at;factor=1;deltaX=deltaY=0;
            points=new InkMark.Points();erased.clear();eraserPieces.clear();
            process(at,pressure(event.getPressure(actionIndex)),true);update();armHold(event.getEventTime());return true;
        }
        if(!active)return false;
        if(action==MotionEvent.ACTION_POINTER_UP&&event.getPointerId(actionIndex)!=pointer)return true;
        if(action==MotionEvent.ACTION_CANCEL||android.os.Build.VERSION.SDK_INT>=33&&
                (action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP)&&
                (event.getFlags()&MotionEvent.FLAG_CANCELED)!=0){
            interrupt();v.getParent().requestDisallowInterceptTouchEvent(false);v.settle();return true;
        }
        int k=event.findPointerIndex(pointer);if(k<0){interrupt();return true;}
        if(stylus)penTime=now;
        if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
            for(int i=0;i<event.getHistorySize();i++)process(v.coord(page,event.getHistoricalX(k,i),event.getHistoricalY(k,i)),pressure(event.getHistoricalPressure(k,i)),false);
            if(holding&&event.getEventTime()-heldSince>=holdDelay)beginTemporaryEraser();
            process(v.coord(page,event.getX(k),event.getY(k)),pressure(event.getPressure(k)),false);update();
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){finish();v.getParent().requestDisallowInterceptTouchEvent(false);}
        }
        return true;
    }
    float pressure(float raw){return stylus?PenPressure.unit(raw):.5f;}
    void process(PointF pos,float pressure,boolean first){
        if(page<0||page>=v.size())return;
        if(holding&&Math.hypot(pos.x-start.x,pos.y-start.y)*v.scales[page]>v.dp(12))cancelHold();
        if(moving){
            if(scaling){float denom=Math.max(.5f,(float)Math.hypot(start.x-selected.left,start.y-selected.top));
                factor=PaperViewport.clamp((float)Math.hypot(pos.x-selected.left,pos.y-selected.top)/denom,.09f,15f);}
            else{deltaX=pos.x-start.x;deltaY=pos.y-start.y;}
            return;
        }
        if(ruler&&!"eraser".equals(drawing)&&!"lasso".equals(drawing)){
            float co=(float)Math.cos(angle),si=(float)Math.sin(angle);float d=(pos.x-start.x)*co+(pos.y-start.y)*si;
            pos=new PointF(start.x+d*co,start.y+d*si);
        }
        if(!first&&Math.hypot(pos.x-at.x,pos.y-at.y)*v.scales[page]<.5f){
            if("pen".equals(drawing)&&points!=null&&points.count>0&&stylus){
                // Coalesce pressure-only movements. Lifting the pen reports zero on some tablets.
                int last=points.count-1;
                if(pressure>0)points.a[last]=points.count==3?Math.max(pressure,points.a[last]):pressure;
            }
            return;
        }
        prev=at;at=pos;
        if("eraser".equals(drawing)){erase(pos);return;}
        points.add(pos.x,pos.y,pressure);
        if(!straight&&canStraighten(drawing)&&ui.options.getBoolean("straighten",true)){
            v.removeCallbacks(snap);v.postDelayed(snap,480);
        }
    }
    void snap(){
        if(!active||points==null||points.length()<4||Math.hypot(at.x-start.x,at.y-start.y)*v.scales[page]<v.dp(32))return;
        float span=(float)Math.hypot(at.x-start.x,at.y-start.y);
        for(int i=0;i<points.count;i+=3)if(InkMark.distance(points.a[i],points.a[i+1],start.x,start.y,at.x,at.y)>Math.max(span*.12f,v.dp(7)/v.scales[page]))return;
        cancelHold();straight=true;v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);update();
    }
    void erase(PointF pos){
        float r=v.dp(eraseRadius)/v.scales[page];float distance=(float)Math.hypot(prev.x-pos.x,prev.y-pos.y);
        int steps=Math.min(45,Math.max(1,(int)Math.ceil(distance/r*1.25f)));
        List<InkMark> source=doc.ink.require(doc.pages.get(page).id);
        for(int j=1;j<=steps;j++){
            float x=prev.x+(pos.x-prev.x)*j/steps,y=prev.y+(pos.y-prev.y)*j/steps;
            var extra=new ArrayList<>(eraserPieces.values());
            for(int i=0;i<source.size()+extra.size();i++){
                InkMark m=i<source.size()?source.get(i):extra.get(i-source.size());
                if(erased.containsKey(m.id)||onlyMarker&&!m.marker()||!doc.editable(m.layer)||!m.hit(x,y,r))continue;
                if(eraserPieces.remove(m.id)==null)erased.put(m.id,m);
                if(partial)for(var piece:m.erasePart(x,y,r))eraserPieces.put(piece.id,piece);
            }
        }
    }
    void update(){
        if(!moving&&!"eraser".equals(drawing)){
            InkMark m=new InkMark();m.kind=drawing;m.color=(color&0xffffff)|(Math.round(opacity*255)<<24);m.width=width;m.layer=doc.layer;
            if("pen".equals(drawing)){
                m.response=stylus&&pressureEnabled?sensitivity:PenPressure.UNIFORM;
                if(m.response>0){m.light=light;m.firm=firm;m.highRange=highRange;}
            }
            if(m.kind.equals("marker")){m.color=markerColor;m.width=Math.max(12,width*6f);}
            if(m.kind.equals("laser")){m.color=0xffef4649;m.width=Math.max(4,width*1.5f);}
            if(m.kind.equals("tape")){m.color=markerColor;}
            if(straight||(ruler&&!"lasso".equals(drawing))||shape(drawing)){
                float x=at.x,y=at.y;
                if(straight&&!ruler){
                    if(Math.abs(y-start.y)<Math.abs(x-start.x)*.11f)y=start.y;
                    if(Math.abs(x-start.x)<Math.abs(y-start.y)*.11f)x=start.x;
                }
                if(m.kind.equals("tape")&&Math.abs(y-start.y)<14)y=start.y+24;
                float force=.5f;
                if("pen".equals(drawing)&&points!=null&&points.count>=3){
                    float sum=0;for(int j=2;j<points.count;j+=3)sum+=points.a[j];force=sum/points.length();
                }
                m.pts=new float[]{start.x,start.y,force,x,y,force};
            }else m.pts=points.finish();preview=m;
        }
        v.invalidate();
    }
    private static boolean shape(String mode){
        return switch(mode){case "rect","ellipse","triangle","line","arrow","dashed","tape"->true;default->false;};
    }
    private static boolean canStraighten(String mode){
        return switch(mode){case "pen","pencil","ball","marker"->true;default->false;};
    }
    void finish(){
        if(!active||page>=v.size()){interrupt();return;}
        v.removeCallbacks(snap);String id=doc.pages.get(page).id;
        if(moving){
            ArrayList<InkMark> result=new ArrayList<>();
            if(Math.abs(deltaX)+Math.abs(deltaY)>.25f||Math.abs(factor-1)>.005f){
                for(var m:selection)result.add(m.transform(selected.left,selected.top,factor,deltaX,deltaY,false));
                moving=scaling=false;replaceSelection(result,true);
            }else{moving=scaling=false;ui.inkBubble(v);}
        }else if(drawing.equals("eraser")){
            if(!erased.isEmpty())doc.ink.replace(id,new ArrayList<>(erased.values()),new ArrayList<>(eraserPieces.values()));
        }else if(drawing.equals("laser")){
            v.removeCallbacks(vanish);laser=preview;laserPage=page;v.postDelayed(vanish,1250);
        }else if(drawing.equals("lasso")){
            lasso();
        }else if(preview!=null&&preview.pts.length>0){
            if(preview.rectangle()&&Math.max(preview.raw().width(),preview.raw().height())*v.scales[page]<v.dp(2)){interrupt();return;}
            doc.ink.add(id,preview);
        }
        interrupt();v.settle();
    }
    void interrupt(){
        cancelHold();temporary=false;
        active=moving=scaling=false;pointer=-1;points=null;preview=null;erased.clear();eraserPieces.clear();v.removeCallbacks(snap);v.invalidate();
    }
    void lasso(){
        var chosen=new ArrayList<InkMark>();Path path=new Path(preview.path());path.close();
        var r=preview.bounds();Region region=new Region();region.setPath(path,new Region((int)Math.floor(r.left)-2,(int)Math.floor(r.top)-2,(int)Math.ceil(r.right)+2,(int)Math.ceil(r.bottom)+2));
        for(var m:doc.ink.require(doc.pages.get(page).id)){
            if(!doc.editable(m.layer)||!RectF.intersects(r,m.bounds()))continue;
            RectF box=m.raw();boolean inside=region.contains((int)box.centerX(),(int)box.centerY());
            for(int i=0;!inside&&i<m.pts.length;i+=3)inside=region.contains((int)m.pts[i],(int)m.pts[i+1]);
            if(inside)chosen.add(m);
        }
        if(chosen.isEmpty()){var hit=pick(page,at);if(hit!=null)chosen.add(hit);}
        select(page,chosen);
    }
    void drawMark(Canvas c,InkMark m,int i){
        if(active&&page==i&&erased.containsKey(m.id))return;
        boolean shift=moving&&selectionPage==i&&selectedIds.contains(m.id);
        if(shift){c.save();c.translate(deltaX,deltaY);c.scale(factor,factor,selected.left,selected.top);}
        int color=m.color;
        if(v.night&&v.tiles.darkBackground(v.doc.pages.get(i))){
            color=switch(m.kind){
                case "image","marker","highlight","comment","quote","audio","annotation","tape","sticker"->m.color;
                default->InkTone.night(m.color);
            };
        }
        v.brush.stroke(c,doc.book,m,color);
        if(shift)c.restore();
    }
    void paint(Canvas c,int i){
        if(i==laserPage&&laser!=null)v.brush.stroke(c,doc.book,laser);
        if(!active||i!=page||moving)return;
        if(drawing.equals("eraser")){
            for(var m:eraserPieces.values())drawMark(c,m,i);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0x65ffffff);c.drawCircle(at.x,at.y,v.dp(eraseRadius)/v.scales[i],paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2/v.scales[i]);paint.setColor(ui.blue);c.drawCircle(at.x,at.y,v.dp(eraseRadius)/v.scales[i],paint);return;
        }
        if(holding){
            float fraction=PenPressure.holdProgress(SystemClock.uptimeMillis()-heldSince,holdDelay);
            if(fraction>0){
                float r=v.dp(19)/v.scales[i];
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(v.dp(3)/v.scales[i]);
                paint.setColor(0x503962df);c.drawCircle(at.x,at.y,r,paint);
                paint.setColor(ui.blue);c.drawArc(at.x-r,at.y-r,at.x+r,at.y+r,-90,360*fraction,false,paint);
            }
        }
        if(preview==null)return;
        if(drawing.equals("lasso")){
            paint.setColor(0x28366ce6);paint.setStyle(Paint.Style.FILL);c.drawPath(preview.path(),paint);
            paint.setStyle(Paint.Style.STROKE);paint.setColor(ui.blue);paint.setStrokeWidth(v.dp(1)/v.scales[i]);
            paint.setPathEffect(new DashPathEffect(new float[]{v.dp(5)/v.scales[i],v.dp(3)/v.scales[i]},0));c.drawPath(preview.path(),paint);paint.setPathEffect(null);
        }else drawMark(c,preview,i);
    }
    RectF selectedScreen(){
        RectF r=new RectF(selected);
        if(moving){r.right=r.left+r.width()*factor;r.bottom=r.top+r.height()*factor;r.offset(deltaX,deltaY);}
        if(selectionPage>=0&&selectionPage<v.size())v.matrix(selectionPage).mapRect(r);return r;
    }
    void overlay(Canvas c){
        if(ruler){
            c.save();float x=v.getWidth()*.5f,y=v.getHeight()*.53f;
            if(active&&start!=null&&page>=0&&page<v.size()){PointF a=v.screen(page,start.x,start.y);x=a.x;y=a.y;}
            c.translate(x,y);c.rotate((float)Math.toDegrees(angle));paint.setStyle(Paint.Style.FILL);paint.setColor(0x397d9acb);
            float length=v.dp(205);c.drawRoundRect(-length,0,length,v.dp(34),8,8,paint);
            paint.setColor(0x9a485e85);paint.setStrokeWidth(v.dp(.7f));
            for(int k=-40;k<=40;k++)c.drawLine(k*v.dp(5),0,k*v.dp(5),v.dp(k%5==0?15:7),paint);c.restore();
        }
        if(selection.isEmpty()||selectionPage<0||selectionPage>=v.size())return;
        RectF r=selectedScreen();r.inset(-v.dp(3),-v.dp(3));paint.setStyle(Paint.Style.STROKE);paint.setColor(ui.blue);paint.setStrokeWidth(v.dp(1.2f));
        c.drawRoundRect(r,v.dp(4),v.dp(4),paint);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);c.drawCircle(r.right,r.bottom,v.dp(7),paint);paint.setColor(ui.blue);c.drawCircle(r.right,r.bottom,v.dp(5.3f),paint);
    }
    void close(){interrupt();v.removeCallbacks(vanish);}
}
