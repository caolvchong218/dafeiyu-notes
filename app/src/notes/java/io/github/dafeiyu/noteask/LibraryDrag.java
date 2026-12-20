package io.github.dafeiyu.noteask;

import android.content.ClipData;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** App-local drag state. Only a blank private MIME item is placed on the Android drag surface. */
final class LibraryDrag implements View.OnDragListener {
    interface Move {void place(Book book,String folder);}
    final LibraryActivity ui;
    final FrameLayout screen;
    final RecyclerView grid;
    final View rail;
    final Move move;
    final WeakHashMap<View,String> targets=new WeakHashMap<>();
    final int[] origin=new int[2];
    final Rect rect=new Rect();
    final int slop;
    final Runnable scrollFrame=this::scroll;
    private Object token;
    private Book held;
    private View from,over;
    private Drawable oldBackground;
    private boolean scrolling;
    private int x,y;
    private ScrollView tray,railList;
    private long ended;
    private String endedId="";
    LibraryDrag(LibraryActivity ui,FrameLayout screen,RecyclerView grid,View rail,Move move){
        this.ui=ui;this.screen=screen;this.grid=grid;this.rail=rail;this.move=move;
        slop=ViewConfiguration.get(ui).getScaledTouchSlop();screen.setOnDragListener(this);
    }
    void railList(ScrollView list){railList=list;}
    void target(View v,String path){
        if(v==over)highlight(null);
        if(path==null)targets.remove(v);else targets.put(v,path);
    }
    boolean suppress(Book b){
        return held!=null||b.id.equals(endedId)&&SystemClock.uptimeMillis()-ended<240;
    }
    void bind(View v,Book b){
        if(v==from&&(b==null||!b.id.equals(held.id)))from=null;
        v.setAlpha(v==from?.44f:1f);
        if(v.getTag() instanceof Hold h)h.stop();
        v.setTag(null);v.setOnTouchListener(null);v.setOnLongClickListener(null);v.setLongClickable(false);
        if(b==null)return;
        Hold h=new Hold(v,b);v.setTag(h);v.setOnTouchListener(h);
        v.setOnLongClickListener(item->{h.stop();if(held==null)start(item,b);return true;});
    }
    final class Hold implements View.OnTouchListener,Runnable{
        final Book book;final View view;
        float startX,startY;
        boolean waiting;
        Hold(View view,Book book){this.view=view;this.book=book;}
        void stop(){waiting=false;view.removeCallbacks(this);}
        @Override public void run(){
            if(!waiting||view.getTag()!=this)return;
            stop();
            if(view.isShown()&&view.isAttachedToWindow())start(view,book);
        }
        @Override public boolean onTouch(View v,MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN -> {
                    stop();startX=e.getX();startY=e.getY();waiting=true;view.postDelayed(this,270);
                }
                case MotionEvent.ACTION_MOVE -> {
                    if(waiting){
                        float dx=Math.abs(e.getX()-startX),dy=Math.abs(e.getY()-startY);
                        if(dy>slop&&dy>=dx)stop();
                        else if(dx>slop*1.5f&&dx>dy*1.45f)run();
                    }
                }
                case MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> stop();
            }
            return false;
        }
    }
    void start(View item,Book b){
        if(held!=null||!item.isAttachedToWindow()||b.trashed())return;
        token=new Object();held=b;from=item;item.cancelLongPress();item.setPressed(false);
        var data=new ClipData("笔记",new String[]{"application/vnd.dafeiyu.library-item"},new ClipData.Item(""));
        boolean ok=false;
        try{ok=item.startDragAndDrop(data,new Shadow(item,b.title(),ui),token,0);}
        catch(IllegalStateException ignored){}
        if(!ok){finish();return;}
        if(from!=null)from.setAlpha(.44f);
        item.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if(!rail.isShown())openTray();
    }
    private void openTray(){
        if(tray!=null||held==null)return;
        var p=ui.pad(ui.col(),9,10);p.setBackground(ui.bg(ui.white,16));
        var first=ui.pad(ui.text("所有文档",14,ui.ink,true),14,12);target(first,"");p.addView(first,-1,ui.dp(50));
        var rows=new ArrayList<>(ui.foldersForDrop());rows.sort(String.CASE_INSENSITIVE_ORDER);
        for(String path:rows){
            TextView line=ui.pad(ui.text(path,14,ui.ink,false),14,9);
            line.setEllipsize(TextUtils.TruncateAt.START);line.setSingleLine();target(line,path);p.addView(line,-1,ui.dp(48));
        }
        tray=ui.scroll(p);tray.setBackground(ui.bg(ui.white,16));tray.setElevation(ui.dp(8));
        int w=Math.min(ui.dp(207),(int)(screen.getWidth()*.42f));
        var lp=new FrameLayout.LayoutParams(w,-1,Gravity.START);
        lp.topMargin=ui.dp(10);lp.bottomMargin=ui.dp(10);lp.leftMargin=ui.dp(8);
        screen.addView(tray,lp);
    }
    private void highlight(View next){
        if(over==next)return;
        if(over!=null){over.setBackground(oldBackground);over.setScaleX(1);over.setScaleY(1);}
        over=next;oldBackground=null;
        if(next!=null){
            oldBackground=next.getBackground();
            var bg=ui.bg(ui.pale,13);bg.setStroke(Math.max(2,ui.dp(1.7f)),ui.blue);
            next.setBackground(bg);next.setScaleX(1.025f);next.setScaleY(1.025f);
            next.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }
    boolean hit(View v){return v!=null&&v.isShown()&&v.getGlobalVisibleRect(rect)&&rect.contains(x,y);}
    private void hover(){
        View next=null;
        boolean inside=hit(tray);
        for(var entry:targets.entrySet()){
            View target=entry.getKey();
            if(target==null||entry.getValue().equals(held.folder())||!hit(target))continue;
            if(inside!=insideTray(target))continue;
            next=target;break;
        }
        highlight(next);
    }
    private boolean insideTray(View view){
        if(tray==null)return false;
        for(var parent=view.getParent();parent!=null;parent=parent.getParent())if(parent==tray)return true;
        return false;
    }
    private void scroll(){
        scrolling=false;if(held==null)return;
        View list=hit(tray)?tray:hit(railList)?railList:hit(grid)?grid:null;
        if(list==null)return;
        int edge=Math.min(ui.dp(62),rect.height()/4);
        int d=y<rect.top+edge?y-rect.top-edge:y>rect.bottom-edge?y-rect.bottom+edge:0;
        if(d==0||!list.canScrollVertically(Integer.signum(d)))return;
        list.scrollBy(0,Integer.signum(d)*Math.max(ui.dp(2),Math.min(ui.dp(12),Math.abs(d)/5)));
        hover();scrolling=true;screen.postOnAnimation(scrollFrame);
    }
    private void exit(){
        screen.removeCallbacks(scrollFrame);scrolling=false;highlight(null);
    }
    void finish(){
        exit();if(held!=null){endedId=held.id;ended=SystemClock.uptimeMillis();}
        if(from!=null)from.setAlpha(1);
        if(tray!=null){screen.removeView(tray);tray=null;}
        token=null;held=null;from=null;
    }
    @Override public boolean onDrag(View v,DragEvent e){
        if(token==null||e.getLocalState()!=token)return false;
        switch(e.getAction()){
            case DragEvent.ACTION_DRAG_STARTED,DragEvent.ACTION_DRAG_ENTERED -> {return true;}
            case DragEvent.ACTION_DRAG_EXITED -> exit();
            case DragEvent.ACTION_DRAG_LOCATION,DragEvent.ACTION_DROP -> {
                screen.getLocationInWindow(origin);
                x=Math.round(e.getX())+origin[0];y=Math.round(e.getY())+origin[1];hover();
                if(e.getAction()==DragEvent.ACTION_DROP){
                    Book b=held;String path=over==null?null:targets.get(over);finish();
                    if(path==null)return false;
                    move.place(b,path);return true;
                }
                if(!scrolling){scrolling=true;screen.postOnAnimation(scrollFrame);}
            }
            case DragEvent.ACTION_DRAG_ENDED -> finish();
        }
        return true;
    }
    static final class Shadow extends View.DragShadowBuilder {
        final int w,h;final String title;final LibraryActivity ui;
        Shadow(View v,String title,LibraryActivity ui){
            super(v);this.ui=ui;this.title=title;w=ui.dp(157);h=ui.dp(66);
        }
        @Override public void onProvideShadowMetrics(Point size,Point hot){
            size.set(w,h);hot.set(w/2,h-1);
        }
        @Override public void onDrawShadow(Canvas canvas){
            var paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(ui.white);canvas.drawRoundRect(2,2,w-2,h-ui.dp(12),ui.dp(14),ui.dp(14),paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(ui.dp(1.6f));paint.setColor(ui.blue);
            canvas.drawRoundRect(2,2,w-2,h-ui.dp(12),ui.dp(14),ui.dp(14),paint);
            paint.setStyle(Paint.Style.FILL);canvas.drawRoundRect(ui.dp(12),ui.dp(14),ui.dp(30),ui.dp(40),ui.dp(3),ui.dp(3),paint);
            paint.setColor(ui.ink);paint.setTextSize(ui.dp(14));paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            String name=TextUtils.ellipsize(title,paint,w-ui.dp(48),TextUtils.TruncateAt.END).toString();
            canvas.drawText(name,ui.dp(38),ui.dp(32),paint);
        }
    }
}
