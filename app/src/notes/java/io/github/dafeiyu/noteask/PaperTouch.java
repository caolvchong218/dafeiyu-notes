package io.github.dafeiyu.noteask;

import android.view.MotionEvent;
import static android.view.MotionEvent.*;

/** Follow stable pointer IDs, including pinches with no span change and one-finger continuation. */
final class PaperTouch {
    final PaperViewport paper;
    private int a=-1,b=-1;
    private float x,y,span,downX,downY,downMain;
    private boolean downForPage;
    PaperTouch(PaperViewport v){paper=v;}
    void reset(){a=b=-1;span=0;downForPage=false;}
    void first(MotionEvent e){
        reset();downX=e.getX();downY=e.getY();downMain=paper.main;
        downForPage=paper.single()&&e.getToolType(0)==TOOL_TYPE_FINGER;
    }
    void rebase(MotionEvent e,int lifted){
        a=b=-1;downForPage=false;
        for(int n=0;n<e.getPointerCount();n++){
            if(n==lifted||InkInput.systemPalm(e,n)||InkInput.isPen(e,n))continue;
            if(a<0)a=e.getPointerId(n);else{b=e.getPointerId(n);break;}
        }
        spans(e,false);
    }
    private void spans(MotionEvent e,boolean move){
        if(a<0)return;
        int i=e.findPointerIndex(a),j=b<0?-1:e.findPointerIndex(b);
        if(i<0||b>=0&&j<0){rebase(e,-1);return;}
        float nx=e.getX(i),ny=e.getY(i),d=0;
        if(j>=0){
            d=(float)Math.hypot(nx-e.getX(j),ny-e.getY(j));
            nx=(nx+e.getX(j))*.5f;ny=(ny+e.getY(j))*.5f;
        }
        if(move){
            float ratio=paper.doc.locked||span<paper.dp(9)||d<paper.dp(9)?1:d/span;
            if(!Float.isFinite(ratio)||ratio<=0)ratio=1;
            paper.zoomBetween(paper.zoom*ratio,x,y,nx,ny);
        }
        x=nx;y=ny;span=d;
    }
    void multi(MotionEvent e){
        int action=e.getActionMasked();
        if(action==ACTION_POINTER_DOWN||a<0)rebase(e,-1);
        if(action==ACTION_MOVE)spans(e,true);
        if(action==ACTION_POINTER_UP)rebase(e,e.getActionIndex());
        paper.scaling=b>=0;
        if(action==ACTION_CANCEL||action==ACTION_UP){reset();paper.scaling=false;}
    }
    boolean turn(MotionEvent e){
        if(!downForPage||!paper.single()||paper.ink.active||!paper.sliding||paper.words.dragging())return false;
        float dx=downX-e.getX(),dy=downY-e.getY();
        float travel=paper.doc.horizontal?dx:dy,side=paper.doc.horizontal?dy:dx;
        if(Math.abs(travel)<Math.max(paper.dp(41),Math.min(paper.dp(92),paper.primary()*.115f))
                ||Math.abs(travel)<Math.abs(side)*1.35f)return false;
        boolean forward=travel>0;
        if(forward?downMain<paper.maxMain()-paper.dp(2):downMain>paper.dp(2))return false;
        int target=paper.page()+(forward?1:-1);
        if(target<0||target>=paper.size())return false;
        paper.jump(target,false);
        if(!forward&&!paper.doc.horizontal){
            paper.main=paper.maxMain();paper.bounds();paper.notifyPage(true);paper.invalidate();
        }
        return true;
    }
}
