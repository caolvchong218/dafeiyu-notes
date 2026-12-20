package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** Two sample strokes in memory only. Each real mark keeps the calibration used to draw it. */
final class PenCalibration extends View {
    private final ReaderControls panel;
    private final InkInput pen;
    private final TextView status,apply;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] values=new float[4096];
    private final ArrayList<float[]> strokes=new ArrayList<>(2);
    private InkMark.Points points;
    private int pointer=-1,count,light=-1,firm=-1;
    private final Runnable changed;
    private final String first="先用笔轻写一条线";
    static ReaderControls show(PaperViewport paper,Runnable changed){
        var sheet=new ReaderControls(paper,"试笔与校准",402);
        new PenCalibration(sheet,changed);sheet.show(402);return sheet;
    }
    PenCalibration(ReaderControls sheet,Runnable callback){
        super(sheet.ui);panel=sheet;pen=sheet.v.ink;changed=callback;
        var ui=sheet.ui;
        var reset=ui.pad(ui.text("恢复默认",13,ui.blue,true),8,8);
        ui.tap(reset,()->{ui.options.edit().remove("nibLight").remove("nibFirm").apply();changed.run();panel.dialog.dismiss();});panel.header.addView(reset);
        status=ui.label(first);panel.body.addView(ui.pad(status,2,7));
        setContentDescription("试笔区域");setBackground(ui.bg(ui.soft,14));setWillNotDraw(false);
        panel.body.addView(this,-1,ui.dp(202));ui.gap(panel.body,12);
        var actions=sheet.row();
        ui.flex(actions,ui.button("重新试写",false,this::clear));ui.gap(actions,9);
        apply=ui.button("应用压感",true,()->{
            if(PenPressure.range(light,firm))save(light,firm);
        });
        ui.flex(actions,apply);clear();
    }
    private void clear(){
        light=firm=-1;pointer=-1;points=null;count=0;strokes.clear();
        status.setText(first);apply.setEnabled(false);apply.setAlpha(.45f);invalidate();
    }
    private void save(int lo,int hi){
        panel.ui.options.edit().putInt("nibLight",lo).putInt("nibFirm",hi).apply();
        changed.run();panel.dialog.dismiss();
    }
    private void point(float x,float y,float value){
        if(count>=values.length||!Float.isFinite(value)||value<=0)return;
        float p=PenPressure.unit(value);
        values[count++]=p;points.add(x,y,p);
    }
    private void finish(){
        int sample=PenPressure.quantile(values,count);
        if(sample<0){status.setText("再画一条稍长的线");return;}
        if(strokes.isEmpty()){
            light=Math.round(sample*.75f);strokes.add(points.finish());
            status.setText("轻写 "+Math.round(sample/10f)+"%   ·   再重写一条线");
        }else if(sample<=valuesLight()+18||!PenPressure.range(light,sample)){
            status.setText("两笔压力接近，再重写一条线");
        }else{
            firm=sample;strokes.add(points.finish());
            status.setText("轻写 "+Math.round(valuesLight()/10f)+"%    重写 "+Math.round(firm/10f)+"%");
            apply.setEnabled(true);apply.setAlpha(1f);
        }
    }
    private int valuesLight(){return Math.round(light/.75f);}
    @Override public boolean onTouchEvent(MotionEvent e){
        int a=e.getActionMasked(),i=e.getActionIndex();
        if(a==MotionEvent.ACTION_CANCEL){pointer=-1;points=null;invalidate();return true;}
        if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_POINTER_DOWN){
            if(pointer>=0)return true;
            if(!InkInput.isPen(e,i))return true;
            if(strokes.size()>=2)clear();
            getParent().requestDisallowInterceptTouchEvent(true);
            pointer=e.getPointerId(i);count=0;points=new InkMark.Points();
        }
        if(pointer<0)return true;
        int k=e.findPointerIndex(pointer);
        if(k<0)return true;
        if(a==MotionEvent.ACTION_POINTER_UP&&i!=k)return true;
        for(int n=0;n<e.getHistorySize();n++)
            point(e.getHistoricalX(k,n),e.getHistoricalY(k,n),e.getHistoricalPressure(k,n));
        point(e.getX(k),e.getY(k),e.getPressure(k));
        if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_POINTER_UP){
            if(android.os.Build.VERSION.SDK_INT<33||(e.getFlags()&MotionEvent.FLAG_CANCELED)==0)finish();
            pointer=-1;points=null;getParent().requestDisallowInterceptTouchEvent(false);
        }else if(count>0)status.setText("当前笔压   "+Math.round(values[count-1]*100)+"%");
        invalidate();return true;
    }
    private void render(Canvas c,float[] a){
        if(a.length<3)return;
        boolean ready=PenPressure.range(light,firm);
        float width=Math.max(panel.d(2),Math.min(panel.d(8),pen.width*getResources().getDisplayMetrics().density*.8f));
        c.drawPath(PaperPaint.Brush.nibPath(a,width,pen.sensitivity,ready?light:pen.light,ready?firm:pen.firm,!ready&&pen.highRange),paint);
    }
    @Override protected void onDraw(Canvas c){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(1,panel.d(.65f)));
        paint.setColor(panel.ui.stroke);
        for(int n=1;n<5;n++)c.drawLine(panel.d(12),getHeight()*n/5f,getWidth()-panel.d(12),getHeight()*n/5f,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(panel.ui.tools.previewColor(pen.color));
        for(float[] saved:strokes)render(c,saved);
        if(points!=null)render(c,points.finish());
    }
}
