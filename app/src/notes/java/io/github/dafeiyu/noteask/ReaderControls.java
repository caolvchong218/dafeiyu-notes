package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;
import java.util.*;
import java.util.function.*;

/** Short settings sheets with a pinned header, scrollable body and a reachable way back. */
final class ReaderControls {
    final DeskActivity ui;
    final PaperViewport v;
    final LinearLayout body,header,root;
    final ScrollView scroll;
    final AlertDialog dialog;
    View calibration;
    int d(float x){return ui.dp(x);}
    ReaderControls(PaperViewport paper,String title,int width){
        ui=paper.ui;v=paper;
        root=ui.pad(ui.col(),17,10,17,14);header=ui.row();
        root.addView(header,-1,d(44));
        ui.flex(header,ui.heading(title));body=ui.col();scroll=ui.scroll(body);
        scroll.setVerticalScrollBarEnabled(true);scroll.setScrollbarFadingEnabled(false);
        scroll.setScrollBarSize(d(2));scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body.setPadding(d(2),d(1),d(4),d(5));root.addView(scroll,-1,-2);
        dialog=new AlertDialog.Builder(ui).setView(root).create();
        dialog.setOnDismissListener(x->{if(!paper.closed){paper.scaling=false;paper.settle();paper.save();ui.viewportChanged(paper);}});
        dialog.setOnShowListener(x->{
            int available=Math.min(ui.screen.getHeight(),ui.getResources().getDisplayMetrics().heightPixels);
            int cap=Math.max(d(126),available-d(131));
            scroll.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
                int wanted=body.getHeight()>cap?cap:ViewGroup.LayoutParams.WRAP_CONTENT;
                if(scroll.getLayoutParams().height!=wanted){
                    var lp=scroll.getLayoutParams();lp.height=wanted;scroll.setLayoutParams(lp);
                }
            });
        });
    }
    void show(int width){
        ui.tool(header,"x","关闭面板",dialog::dismiss).tint(ui.muted);
        ui.showDialog(dialog,width);
        var win=dialog.getWindow();
        if(win!=null)win.setDimAmount(.13f);
    }
    void label(String text){
        body.addView(ui.pad(ui.text(text,12,ui.muted,true),2,10,2,7));
    }
    void line(){ui.gap(body,8);ui.line(body);ui.gap(body,5);}
    LinearLayout row(){var r=ui.row();body.addView(r,-1,-2);return r;}
    void chip(LinearLayout row,String symbol,String name,boolean selected,boolean tall,Runnable action){
        if(row.getChildCount()>0)ui.gap(row,6);
        var cell=ui.col();cell.setGravity(Gravity.CENTER);
        int tint=selected?ui.blue:ui.ink;
        cell.setBackground(selected?ui.bg(ui.pale,12):ui.bg(ui.soft,12));
        if(symbol!=null){
            cell.addView(ui.icon(symbol,"",tint,21,null),d(28),d(25));ui.gap(cell,3);
        }
        var text=ui.shortText(ui.text(name,13,tint,selected));text.setGravity(Gravity.CENTER);
        cell.addView(text);cell.setSelected(selected);cell.setContentDescription(name);
        ui.tap(cell,action);row.addView(cell,new LinearLayout.LayoutParams(0,d(tall?68:38),1));
    }
    void toggle(String glyph,String title,boolean checked,Consumer<Boolean> action){
        var r=row();r.addView(ui.icon(glyph,"",ui.muted,18,null),d(26),d(40));ui.gap(r,7);
        ui.flex(r,ui.label(title));var s=new SwitchMaterial(ui);s.setContentDescription(title);s.setChecked(checked);
        r.addView(s,-2,d(44));ui.tap(r,s::toggle);s.setOnCheckedChangeListener((x,on)->action.accept(on));
    }
    static void layout(PaperViewport paper){
        var panel=new ReaderControls(paper,"布局与缩放",410);
        var reset=panel.ui.pad(panel.ui.text("恢复默认",13,panel.ui.blue,true),8,9);
        panel.ui.tap(reset,()->{paper.home();panel.dialog.dismiss();});
        panel.header.addView(reset);panel.drawLayout();panel.show(410);
    }
    boolean frozen(){
        if(v.doc.locked)ui.info("请先解锁缩放");
        return v.doc.locked;
    }
    void drawLayout(){
        body.removeAllViews();
        label("页面布局");
        var modes=row();
        chip(modes,"align-center","固定居中",v.fixed(),true,()->setMode("fixed"));
        chip(modes,"move","自由拖动",v.free(),true,()->setMode("free"));
        chip(modes,"expand","无界画布",v.infinite(),true,()->setMode("infinite"));
        if(v.infinite()){
            label("当前画布");var jump=row();
            chip(jump,null,"回到原页",false,false,()->{if(frozen())return;v.fitPage();dialog.dismiss();});
            chip(jump,null,"全部笔迹",false,false,()->{if(frozen())return;v.allInk();dialog.dismiss();});
            chip(jump,null,"切换页面",false,false,()->{dialog.dismiss();ui.navigator.open(v,"页面");});
        }else{
            label("翻页方式");var pages=row();
            chip(pages,null,"上下连续",!v.single()&&!v.doc.horizontal,false,()->direction(false,false));
            chip(pages,null,"左右连续",!v.single()&&v.doc.horizontal,false,()->direction(true,false));
            chip(pages,null,"单页翻阅",v.single(),false,()->direction(true,true));
            if(v.single()){
                ui.gap(body,5);var turns=row();
                chip(turns,null,"左右翻页",v.doc.horizontal,false,()->direction(true,true));
                chip(turns,null,"上下翻页",!v.doc.horizontal,false,()->direction(false,true));
            }
        }
        line();
        var top=row();
        ui.flex(top,ui.text("缩放",14,ui.ink,true));
        var value=ui.pad(ui.text(Math.round(v.zoom*100)+"%",15,ui.blue,true),6,5);
        value.setContentDescription("输入缩放比例");ui.tap(value,()->{
            if(v.doc.locked){ui.info("请先解锁缩放");return;}
            dialog.dismiss();
            ui.ask("缩放比例","百分比",Integer.toString(Math.round(v.zoom*100)),true,s->{
                try{
                    int pct=Integer.parseInt(s),min=Math.round(v.minZoom()*100),max=Math.round(v.maxZoom()*100);
                    if(pct<min||pct>max)throw new IllegalArgumentException("范围为 "+min+"% 至 "+max+"%");
                    v.userZoom(pct/100f);v.settle();v.save();
                }catch(NumberFormatException e){throw new IllegalArgumentException("请输入整数百分比");}
            });
        });top.addView(value);ui.gap(top,7);
        var lock=ui.icon(v.doc.locked?"lock-keyhole":"lock-open",v.doc.locked?"解锁缩放":"锁定缩放",v.doc.locked?ui.blue:ui.muted,18,
                ()->{v.setZoomLocked(!v.doc.locked);drawLayout();});
        top.addView(lock,d(40),d(36));
        var controls=row();var bar=new SeekBar(ui);
        double range=Math.log(v.maxZoom()/v.minZoom());
        bar.setMax(1200);bar.setProgress((int)Math.round(1200*Math.log(v.zoom/v.minZoom())/range));
        bar.setContentDescription("拖动缩放");bar.setEnabled(!v.doc.locked);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar b,int n,boolean fromUser){
                if(!fromUser||v.doc.locked)return;
                float z=(float)(v.minZoom()*Math.exp(range*n/1200.0));if(Math.abs(z-1)<.015f)z=1;
                v.userZoom(z);value.setText(Math.round(v.zoom*100)+"%");
            }
            @Override public void onStartTrackingTouch(SeekBar b){v.scaling=true;}
            @Override public void onStopTrackingTouch(SeekBar b){v.scaling=false;v.settle();v.save();}
        });
        var minus=ui.icon("minus","缩小",ui.muted,17,()->{v.userZoom(v.zoom/1.2f);drawLayout();});
        var plus=ui.icon("plus","放大",ui.muted,17,()->{v.userZoom(v.zoom*1.2f);drawLayout();});
        minus.setEnabled(!v.doc.locked);plus.setEnabled(!v.doc.locked);
        controls.addView(minus,d(36),d(41));controls.addView(bar,new LinearLayout.LayoutParams(0,d(41),1));controls.addView(plus,d(36),d(41));
        var sizes=row();
        chip(sizes,null,v.isHorizontal()?"适合高度":"适合宽度",false,false,()->{if(frozen())return;v.fit();dialog.dismiss();});
        chip(sizes,null,"显示整页",false,false,()->{if(frozen())return;v.fitPage();dialog.dismiss();});
        chip(sizes,null,"100%",false,false,()->{if(v.doc.locked){ui.info("请先解锁缩放");return;}v.userZoom(1);dialog.dismiss();});
        if(!v.infinite()){
            label("纸张留白");var margins=row();
            for(int pct:new int[]{0,8,16,25,40,60}){
                chip(margins,null,pct==0?"无":pct+"%",Math.round(v.doc.margin*100)==pct,false,()->{
                    if(frozen())return;
                    v.doc.margin=pct/100f;v.recalc(v.page(),false);v.save();drawLayout();
                });
            }
        }
        line();
        var quick=row();
        chip(quick,null,ui.minimal?"退出专注":"专注模式",ui.minimal,false,()->{dialog.dismiss();ui.minimal(!ui.minimal);});
        chip(quick,null,ui.dark?"日间模式":"夜间模式",false,false,()->{dialog.dismiss();ui.toggleNight();});
        chip(quick,null,"页面管理",false,false,()->{dialog.dismiss();ui.navigator.open(v,"页面");});
    }
    void direction(boolean horizontal,boolean single){v.direction(horizontal,single);drawLayout();}
    void setMode(String key){if(!v.doc.layout.equals(key))v.mode(key);drawLayout();}
    static void input(PaperViewport paper){
        var panel=new ReaderControls(paper,"书写方式",384);
        panel.drawInput();panel.show(384);
    }
    void inputChanged(){
        for(var p:ui.holders.keySet()){
            p.ink.loadInput();
            if(p.ink.stylusWrites&&p.ink.tool.equals("pan"))p.ink.tool(p.ink.lastPen());
        }
        ui.tools.build();
    }
    void pref(String key,boolean value){ui.options.edit().putBoolean(key,value).apply();inputChanged();}
    void drawInput(){
        if(calibration!=null){header.removeView(calibration);calibration=null;}
        body.removeAllViews();
        var i=v.ink;
        toggle("pen-line","电容笔书写",i.stylusWrites,b->{pref("stylusWrites",b);drawInput();});
        toggle("pointer","手指书写",!i.penOnly,b->{pref("fingerWrites",b);drawInput();});
        String state=(i.stylusWrites?"笔写":"笔滑页")+"  ·  "+(i.penOnly?"手指滑页":"手指写，双指滑页");
        body.addView(ui.pad(ui.sub(state),4,1,4,6));line();
        toggle("pen-tool","钢笔压感",i.pressureEnabled,b->{pref("penPressure",b);drawInput();});
        if(i.pressureEnabled){
            View preview=sample(v);body.addView(preview,-1,d(48));ui.gap(body,6);
            var test=ui.pad(ui.text("试笔与校准",13,ui.blue,true),8,8);
            ui.tap(test,()->PenCalibration.show(v,()->{inputChanged();preview.invalidate();}));
            header.addView(test,1);calibration=test;
            ui.tools.slider(body,"压感灵敏度",100,i.sensitivity,n->{
                int gain=PenPressure.sensitivity(n);
                ui.options.edit().putInt("pressureGain",gain).apply();for(var sheet:ui.holders.keySet())sheet.ink.sensitivity=gain;
                preview.invalidate();
            });
        }
        line();
        toggle("eraser","笔尖长按临时擦除",i.holdEnabled,b->{pref("holdErase",b);drawInput();});
        if(i.holdEnabled){
            var times=row();
            for(int ms:new int[]{800,1200,1500,2000}){
                String name=ms==2000?"2 秒":String.format(Locale.CHINA,"%.1f 秒",ms/1000f);
                chip(times,null,name,ms==i.holdDelay,false,()->{ui.options.edit().putInt("holdMillis",ms).apply();inputChanged();drawInput();});
            }
            ui.gap(body,5);
        }
        toggle("undo-2","双击笔身撤销",ui.options.getBoolean("penDoubleUndo",true),b->pref("penDoubleUndo",b));
        toggle("eraser","侧键临时擦除",ui.options.getBoolean("barrel",true),b->pref("barrel",b));
        toggle("ruler","停笔拉直线条",ui.options.getBoolean("straighten",true),b->pref("straighten",b));
    }
    static View sample(PaperViewport paper){
        var ui=paper.ui;var i=paper.ink;
        var result=new View(ui){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                int steps=82;float[] pts=new float[3*steps];
                for(int n=0;n<steps;n++){
                    float t=n/(steps-1f);
                    pts[n*3]=getWidth()*(.09f+.82f*t);pts[n*3+1]=(float)(getHeight()*(.5f+.215f*Math.sin(2.5f*Math.PI*t+.48f)));
                    pts[n*3+2]=(float)(.025f+.93f*Math.pow(Math.sin(Math.PI*t),2));
                }
                p.setColor(ui.tools.previewColor(i.color));p.setAlpha(Math.round(255*i.opacity));
                float w=Math.max(.7f,Math.min(getHeight()*.25f,(float)Math.sqrt(i.width)*ui.getResources().getDisplayMetrics().density*1.28f));
                c.drawPath(PaperPaint.Brush.nibPath(pts,w,i.pressureEnabled?i.sensitivity:PenPressure.UNIFORM,i.light,i.firm,i.highRange),p);
            }
        };
        result.setContentDescription("钢笔压感预览");result.setBackground(ui.bg(ui.soft,12));return result;
    }
}
