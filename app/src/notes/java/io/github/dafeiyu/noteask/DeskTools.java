package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.util.*;
import java.util.function.*;
import org.json.*;

final class DeskTools extends DeskPages {
    static final int[] PALETTE={0xff172237,0xff3868d8,0xffcc3e49,0xff16806d,0xff8259bf,0xffed9740,0xff718497,
        0xff593523,0xff59aaea,0xfff17994,0xff45c69a,0xffbc8cf7,0xffffdb46,0xfff8f9fc};
    static final String[] pens={"pen","ball","pencil","rainbow","marker","laser"};
    static final String[] shapes={"line","dashed","arrow","rect","ellipse","triangle"};
    DeskTools(DeskActivity host){super(host);}
    int previewColor(int color){
        if(ui.dark)return InkTone.night(color);
        return Color.luminance(color)>.88f?ui.muted:color;
    }
    static String title(String kind){return switch(kind){
        case "pen"->"钢笔";case "ball"->"圆珠笔";case "pencil"->"铅笔";case "rainbow"->"彩虹笔";case "marker"->"荧光笔";case "laser"->"激光笔";
        case "pan"->"阅读";case "select"->"选取文字";case "text"->"文字";case "comment"->"便签";case "tape"->"胶带";case "eraser"->"橡皮";
        case "lasso"->"套索";case "line"->"直线";case "dashed"->"虚线";case "arrow"->"箭头";case "rect"->"矩形";case "ellipse"->"椭圆";case "triangle"->"三角形";default->"笔盒";};}
    static String glyph(String k){return switch(k){
        case "pen"->"pen-tool";case "ball"->"pen";case "marker"->"highlighter";case "laser"->"wand-sparkles";case "pan"->"hand";case "select"->"text-select";
        case "text"->"type";case "comment"->"sticky-note";case "tape"->"rectangle-horizontal";case "lasso"->"lasso-select";case "line"->"minus";case "dashed"->"ellipsis";
        case "arrow"->"arrow-up-right";case "rect"->"square";case "ellipse"->"circle";default->k;};}
    void choose(PaperViewport v,String tool){v.ink.tool(tool);build();}
    Symbol add(LinearLayout line,String key,String label,boolean selected,Runnable action){
        Symbol s=ui.icon(key,label,selected?ui.blue:ui.ink,20,action);if(selected)s.fill(ui.pale);
        line.addView(s,d(39),d(38));return s;
    }
    Symbol switcher(LinearLayout line,PaperViewport v,String key,Runnable options){
        boolean on=key.equals(v.ink.tool);
        var s=add(line,glyph(key),title(key),on,()->{if(on&&options!=null)options.run();else choose(v,key);});
        if(options!=null)s.setOnLongClickListener(x->{options.run();return true;});return s;
    }
    void separator(LinearLayout line){
        ui.gap(line,7);View mark=new View(ui);mark.setBackgroundColor(ui.stroke);line.addView(mark,Math.max(1,d(.8f)),d(22));ui.gap(line,7);
    }
    void build(){
        var v=ui.active;if(v==null)return;var bar=ui.penBar;bar.removeAllViews();
        var ink=v.ink;int offset=ui.toolsScroll==null?0:ui.toolsScroll.getScrollX();
        ui.undoButton=add(bar,"undo-2","撤销",false,()->ui.historyStep(false));
        ui.undoLabel=null;
        if(ui.sw()>=570){
            var label=ui.text("撤销",13,ui.blue,true);ui.undoLabel=label;
            label.setGravity(Gravity.CENTER);label.setPadding(0,0,d(5),0);
            ui.tap(label,()->ui.historyStep(false));bar.addView(label,-2,d(38));
        }
        ui.redoButton=add(bar,"redo-2","重做",false,()->ui.historyStep(true));
        ui.undoButton.setOnLongClickListener(view->{ui.confirm("撤回这页最后一次保存的操作？","可以恢复上次打开时的最后一笔。","撤回",()->v.doc.ink.revertRecent(v.current().id,ok->{if(!ok)ui.info("本页没有更早记录");}));return true;});
        separator(bar);var scroll=new HorizontalScrollView(ui);ui.toolsScroll=scroll;scroll.setHorizontalScrollBarEnabled(false);scroll.setFillViewport(true);
        var line=ui.row();line.setGravity(Gravity.CENTER);scroll.addView(line,new FrameLayout.LayoutParams(-2,-1));ui.flex(bar,scroll);
        if(!ink.penOnly||!ink.stylusWrites)switcher(line,v,"pan",()->layout(v));
        switcher(line,v,"select",null);separator(line);
        String current=Arrays.asList(pens).contains(ink.tool)&&!ink.tool.equals("marker")?ink.tool:ui.options.getString("lastPen","pen");
        var pen=switcher(line,v,current,()->pens(v));pen.tint(previewColor(ink.color));
        widthChip(line,v);
        switcher(line,v,"marker",()->penSettings(v)).tint(ink.markerColor==0xffffda3a?0xffd79c17:ink.markerColor);
        switcher(line,v,"eraser",()->eraser(v));switcher(line,v,"lasso",()->{if(hasClipboard())paste(v,v.page(),v.center());});
        add(line,"shapes","图形",Arrays.asList(shapes).contains(ink.tool),()->pickShape(v));
        switcher(line,v,"tape",()->penSettings(v));
        separator(line);
        int chosen=ink.tool.equals("marker")||ink.tool.equals("tape")?ink.markerColor:ink.color;
        int[] colors={0xff172237,0xff3868d8,0xffcc3e49,0xff16806d};
        if(ink.tool.equals("marker")||ink.tool.equals("tape"))colors=new int[]{0xffffda3a,0xff70d9b5,0xff88c6ff,0xfffd91ab};
        for(int color:colors){
            var dot=new Dot(color,chosen==color);dot.setContentDescription("颜色 "+String.format(Locale.ROOT,"#%06X",color&0xffffff));ui.tap(dot,()->pickColor(v,color));line.addView(dot,d(31),d(38));
        }
        add(line,"palette","颜色",false,()->colors(chosen,c->pickColor(v,c)));
        separator(line);
        add(line,"ruler","标尺",ink.ruler,()->ruler(v));switcher(line,v,"text",null);
        add(line,"circle-plus","插入",false,()->insert(v));add(line,"layers","图层",false,()->layers(v));
        add(line,"star","收藏工具",false,()->favorites(v));
        separator(bar);
        boolean finger=!ink.penOnly;
        var input=add(bar,finger?"pointer":ink.stylusWrites?"pen-line":"pen-off","书写方式",finger,()->ReaderControls.input(v));
        String label=(ink.stylusWrites?"电容笔书写":"电容笔滑页")+" · "+(finger?"手指书写":"手指滑页");
        input.setStateDescription(label);input.setTooltipText(label);
        add(bar,"sliders-horizontal","书写设置",false,()->settings(v));
        if(ui.sw()>=540)add(bar,"file-plus","插入页面",false,()->newPage(v));
        if(offset>0)scroll.post(()->scroll.scrollTo(offset,0));ui.state();
    }
    void settings(PaperViewport v){
        var ink=v.ink;ui.menu("书写设置")
            .option(ink.penOnly?"pen-line":"pointer","书写方式与压感",ink.holdEnabled?"长按临时擦除已开启":"笔尖、手指和长按橡皮",()->ReaderControls.input(v))
            .option("scaling","布局与缩放",()->layout(v)).divider()
            .option("pen-tool","笔型",()->pens(v)).option("sliders-horizontal","笔画粗细与透明度",()->penSettings(v)).option("eraser","橡皮",()->eraser(v))
            .option("ruler","标尺",()->ruler(v)).option("star","收藏工具",()->favorites(v)).show();
    }
    void pens(PaperViewport v){
        var menu=ui.menu("笔型");for(String k:pens)menu.option(glyph(k),title(k)+(k.equals(v.ink.tool)?"   ✓":""),()->{
            if(!k.equals("marker"))ui.options.edit().putString("lastPen",k).apply();choose(v,k);});
        menu.divider().option("pen-line","书写方式与压感",()->ReaderControls.input(v)).option("sliders-horizontal","笔画粗细与透明度",()->penSettings(v)).option("star","收藏当前笔",()->addFavorite(v)).show();
    }
    void pickShape(PaperViewport v){var menu=ui.menu("图形");for(String k:shapes)menu.option(glyph(k),title(k),()->choose(v,k));menu.show();}
    void pickColor(PaperViewport v,int color){
        var ink=v.ink;if(ink.tool.equals("marker")||ink.tool.equals("tape"))ink.markerColor=color;
        else{ink.color=color;if(ink.tool.matches("pan|select|eraser|lasso"))ink.tool(ui.options.getString("lastPen","pen"));}
        ink.settings();build();
    }
    final class Dot extends View {
        final int color;boolean selected;float thickness;
        final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        Dot(int color,boolean selected){super(ui);this.color=color;this.selected=selected;}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f;brush.setColor(color);brush.setStyle(Paint.Style.FILL);
            if(thickness>0){brush.setColor(previewColor(color));c.drawCircle(x,y,d(Math.max(1.7f,Math.min(10,thickness*.75f))),brush);return;}
            c.drawCircle(x,y,d(8.4f),brush);brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(d(.85f));
            brush.setColor(ui.dark?Color.luminance(color)<.08f?0xffa3b3c8:0x48ffffff:0x35142740);c.drawCircle(x,y,d(8.4f),brush);
            if(selected){brush.setStrokeWidth(d(1.6f));brush.setColor(ui.blue);c.drawCircle(x,y,d(11.5f),brush);}
        }
    }
    void colors(int color,IntConsumer pick){
        var box=ui.pad(ui.col(),17,15);box.addView(ui.heading("颜色"));ui.gap(box,11);var dialog=new AlertDialog.Builder(ui).setView(box).create();
        for(int k=0;k<2;k++){var row=ui.row();box.addView(row);for(int i=0;i<7;i++){
            int c=PALETTE[k*7+i];Dot dot=new Dot(c,c==color);ui.tap(dot,()->{dialog.dismiss();pick.accept(c);});row.addView(dot,new LinearLayout.LayoutParams(0,d(44),1));
        }}
        ui.gap(box,10);box.addView(ui.button("自定义颜色",false,()->{
            dialog.dismiss();ui.ask("颜色值","#RRGGBB",String.format(Locale.ROOT,"#%06X",color&0xffffff),s->{
                try{pick.accept(Color.parseColor(s.startsWith("#")?s:"#"+s));}catch(Exception e){throw new IllegalArgumentException("请输入有效颜色值");}
            });
        }));ui.showDialog(dialog,338);
    }
    void slider(LinearLayout root,String name,int max,int value,IntConsumer update){
        var row=ui.row();row.addView(ui.label(name));ui.spring(row);var amount=ui.sub(String.valueOf(value));row.addView(amount);root.addView(row);
        SeekBar bar=new SeekBar(ui);bar.setMax(max);bar.setProgress(value);bar.setContentDescription(name);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){amount.setText(String.valueOf(n));update.accept(n);}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });root.addView(bar,-1,d(46));ui.gap(root,5);
    }
    static String widthValue(float width){return String.format(Locale.ROOT,"%.1f",width);}
    void widthChip(LinearLayout line,PaperViewport v){
        var ink=v.ink;var chip=ui.row();chip.setGravity(Gravity.CENTER);
        boolean highlighter=ink.tool.equals("marker")||ink.tool.equals("tape");
        var dot=new Dot(highlighter?ink.markerColor:ink.color,false);
        dot.thickness=ink.width;
        chip.addView(dot,d(23),d(32));
        var label=ui.text("粗细 "+widthValue(ink.width),12,ui.ink,true);
        label.setSingleLine(true);label.setPadding(0,0,d(8),0);chip.addView(label);
        chip.setContentDescription("笔画粗细");chip.setStateDescription(widthValue(ink.width));
        chip.setTooltipText("笔画粗细与透明度");
        ui.tap(chip,()->penSettings(v));chip.setBackground(ui.bg(ui.soft,11));
        line.addView(chip,-2,d(34));ui.gap(line,3);
    }
    void widthControl(LinearLayout box,PaperViewport v,View sample){
        var ink=v.ink;
        var bar=new SeekBar(ui);bar.setMin(5);bar.setMax(250);bar.setProgress(Math.round(ink.width*10));
        bar.setContentDescription("笔画粗细滑杆");
        var title=ui.row();title.setGravity(Gravity.CENTER_VERTICAL);box.addView(title);
        ui.flex(title,ui.label("笔画粗细"));
        var value=ui.text("",15,ui.blue,true);value.setGravity(Gravity.CENTER);
        title.addView(value,d(53),d(38));
        title.addView(ui.icon("minus","调细 0.1",ui.ink,18,()->bar.setProgress(bar.getProgress()-1)),d(40),d(40));
        title.addView(ui.icon("plus","调粗 0.1",ui.ink,18,()->bar.setProgress(bar.getProgress()+1)),d(40),d(40));
        box.addView(bar,-1,d(45));
        var row=ui.row();box.addView(row);int[] widths={10,20,40,60,90,140};
        for(int step:widths){
            var choice=ui.text(Integer.toString(step/10),14,ui.ink,true);choice.setGravity(Gravity.CENTER);
            choice.setContentDescription("笔宽 "+step/10);ui.tap(choice,()->bar.setProgress(step));
            var lp=new LinearLayout.LayoutParams(0,d(38),1);if(row.getChildCount()>0)lp.setMarginStart(d(6));
            row.addView(choice,lp);
        }
        Runnable preview=()->{
            int n=bar.getProgress();String amount=widthValue(n*.1f);
            value.setText(amount);bar.setStateDescription(amount);
            for(int k=0;k<widths.length;k++){
                TextView chip=(TextView)row.getChildAt(k);boolean selected=n==widths[k];
                chip.setSelected(selected);chip.setTextColor(selected?ui.blue:ui.ink);
                chip.setBackground(ui.bg(selected?ui.pale:ui.soft,10));
            }
            sample.invalidate();
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){ink.width=n/10f;preview.run();}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        preview.run();ui.gap(box,16);
    }
    AlertDialog penSettings(PaperViewport v){
        var i=v.ink;var box=ui.pad(ui.col(),22,16);box.addView(ui.heading("笔画设置"));ui.gap(box,6);
        View sample=i.tool.equals("pen")?ReaderControls.sample(v):new View(ui){@Override protected void onDraw(Canvas c){
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(previewColor(i.tool.equals("marker")?i.markerColor:i.color));
            paint.setAlpha(Math.round(i.opacity*255));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(1,i.width*(i.tool.equals("marker")?5:1.25f)));
            float w=getWidth(),h=getHeight();Path p=new Path();p.moveTo(w*.08f,h*.62f);p.cubicTo(w*.42f,-h*.5f,w*.52f,h*1.5f,w*.92f,h*.34f);c.drawPath(p,paint);
        }};sample.setBackground(ui.bg(ui.soft,10));box.addView(sample,-1,d(59));ui.gap(box,14);
        widthControl(box,v,sample);
        slider(box,"不透明度 %",100,Math.round(i.opacity*100),n->{i.opacity=Math.max(.04f,n/100f);sample.invalidate();});
        var dialog=new AlertDialog.Builder(ui).setView(ui.scroll(box)).setPositiveButton("完成",null).setNeutralButton("收藏",(s,w)->addFavorite(v)).create();
        if(i.tool.equals("pen"))box.addView(ui.button("钢笔压感",false,()->{dialog.dismiss();ReaderControls.input(v);}));
        dialog.setOnDismissListener(x->{
            i.settings();
            for(var sibling:ui.holders.keySet())if(sibling!=v&&!sibling.ink.active){
                sibling.ink.width=i.width;sibling.ink.opacity=i.opacity;
            }
            build();
        });
        ui.showDialog(dialog,384);return dialog;
    }
    void eraser(PaperViewport v){
        var ink=v.ink;var root=ui.pad(ui.col(),20,15);root.addView(ui.heading("橡皮"));ui.gap(root,12);
        var dialog=new AlertDialog.Builder(ui).setView(root).create();
        for(boolean piece:new boolean[]{false,true})root.addView(ui.item("eraser",piece?"局部擦除":"整笔擦除",ink.partial==piece,()->{
            ink.partial=piece;dialog.dismiss();choose(v,"eraser");}));
        CheckBox only=new CheckBox(ui);only.setText("只擦荧光笔与高亮");only.setTextColor(ui.ink);only.setChecked(ink.onlyMarker);only.setOnCheckedChangeListener((b,yes)->ink.onlyMarker=yes);root.addView(only);ui.gap(root,14);
        slider(root,"半径",46,Math.round(ink.eraseRadius),n->ink.eraseRadius=Math.max(3,n));
        root.addView(ui.button("长按临时擦除",false,()->{dialog.dismiss();ReaderControls.input(v);}));
        dialog.setOnDismissListener(x->ink.settings());ui.showDialog(dialog,337);
    }
    void ruler(PaperViewport v){
        var ink=v.ink;var m=ui.menu("标尺方向");
        for(int degree:new int[]{0,30,45,60,90,120,135,150}){
            m.option("ruler",degree+"°",()->{ink.angle=(float)Math.toRadians(degree);ink.ruler=true;if(ink.tool.matches("pan|select"))choose(v,"pen");v.invalidate();build();});
        }
        if(ink.ruler)m.divider().option("x","收起标尺",()->{ink.ruler=false;v.invalidate();build();});m.show();
    }
    JSONArray saved(){try{return new JSONArray(ui.options.getString("favoritePens","[]"));}catch(Exception e){return new JSONArray();}}
    void addFavorite(PaperViewport v){
        var i=v.ink;var a=saved();ui.guarded(()->{
            if(a.length()>=16)a.remove(0);String key=Arrays.asList(pens).contains(i.tool)?i.tool:"pen";
            a.put(new JSONObject().put("kind",key).put("width",i.width).put("color",i.color).put("marker",i.markerColor).put("opacity",i.opacity));
            ui.options.edit().putString("favoritePens",a.toString()).apply();ui.info("已收藏这支笔");
        });
    }
    void favorites(PaperViewport v){
        JSONArray a=saved();var menu=ui.menu("收藏工具");
        for(int n=0;n<a.length();n++){
            var obj=a.optJSONObject(n);if(obj==null)continue;String kind=obj.optString("kind","pen");
            int color=obj.optInt(kind.equals("marker")?"marker":"color");
            menu.option(glyph(kind),title(kind)+"  ·  "+obj.optInt("width")+"  ·  "+String.format(Locale.ROOT,"#%06X",color&0xffffff),()->{
                var i=v.ink;i.color=obj.optInt("color");i.width=(float)obj.optDouble("width",4);i.markerColor=obj.optInt("marker");i.opacity=(float)obj.optDouble("opacity",1);
                i.settings();choose(v,kind);
            });
        }
        menu.option("plus","收藏当前笔",()->addFavorite(v));
        if(a.length()>0)menu.option("trash-2","移除一个收藏",()->{var remove=ui.menu("移除收藏");for(int n=0;n<a.length();n++){
            int pos=n;var item=a.optJSONObject(n);remove.option("minus",title(item.optString("kind"))+"  ·  "+item.optInt("width"),()->{
                a.remove(pos);ui.options.edit().putString("favoritePens",a.toString()).apply();
            });
        }remove.show();});menu.show();
    }
}
