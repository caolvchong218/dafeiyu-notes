package io.github.dafeiyu.noteask;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.io.*;
import java.util.*;
import org.json.*;

/** Placed objects and comments anchored to a page and an exact text range. */
class DeskObjects {
    final DeskActivity ui;
    int d(float v){return ui.dp(v);}
    DeskObjects(DeskActivity host){ui=host;}
    static final int PHOTO=725,MIC=727;
    private MediaRecorder rec;
    private MediaPlayer player;
    private long since;
    private File recorded;
    private PaperViewport owner;
    private String pageId;
    private PointF where;
    private AlertDialog recording;
    final ArrayList<InkMark> copied=new ArrayList<>();
    Book origin;
    RectF copyBox=new RectF();
    boolean hasClipboard(){return !copied.isEmpty()||ui.getSystemService(ClipboardManager.class).hasPrimaryClip();}
    void annotation(PaperViewport p,InkMark old,int page){
        if(old==null&&!p.words.has()||page<0||page>=p.size())return;
        if(old==null&&!p.ink.writable()||old!=null&&!p.doc.editable(old.layer))return;
        var pg=p.doc.pages.get(page);var mark=old==null?new InkMark():old.copy(false);
        if(old==null){
            mark.kind="annotation";mark.layer=p.doc.layer;mark.quotation=p.words.plain();mark.color=0xff376de8;
            int start=Math.max(0,Math.min(p.words.a,p.words.z)-290),end=Math.min(p.words.map.glyphs.size()-1,Math.max(p.words.a,p.words.z)+290);
            mark.surrounding=p.words.map.excerpt(start,end);var boxes=p.words.boxes;mark.anchors=new float[Math.min(boxes.size(),4000)*4];
            for(int i=0;i<mark.anchors.length;i+=4){
                var box=boxes.get(i/4);mark.anchors[i]=box.left;mark.anchors[i+1]=box.top;mark.anchors[i+2]=box.right;mark.anchors[i+3]=box.bottom;
            }
            RectF last=boxes.get(boxes.size()-1);
            float side=Math.min(pg.width*.071f,Math.max(pg.width*.030f,d(18)/p.scales[page]));
            mark.width=Math.max(1.1f,side*.05f);float x=Math.min(pg.width-side*1.12f,last.right+side*.26f),y=Math.max(0,last.centerY()-side*.46f);
            if(x<last.right&&last.left>side*1.28f)x=last.left-side*1.17f;
            for(var other:p.doc.ink.require(pg.id))if(other.kind.equals("annotation")&&other.bounds().contains(x+side*.4f,y+side*.4f))y+=side;
            y=Math.min(y,pg.height-side*1.05f);mark.pts=new float[]{x,y,1,x+side,y+side*.87f,1};
        }
        var root=ui.pad(ui.col(),20,15);var bar=ui.row();ui.flex(bar,ui.heading(old==null?"添加批注":"编辑批注"));
        AlertDialog dialog=new AlertDialog.Builder(ui).setView(root).create();
        ui.tool(bar,"x","取消",dialog::dismiss);root.addView(bar);
        var excerpt=ui.pad(ui.text(mark.quotation,13,ui.muted,false),11,8);excerpt.setBackground(ui.bg(ui.soft,11));excerpt.setMaxLines(4);excerpt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        excerpt.setTextIsSelectable(true);root.addView(excerpt,-1,-2);ui.gap(root,11);
        EditText field=multiline("写批注",mark.text);field.setContentDescription("批注文字");root.addView(field,-1,-2);ui.gap(root,13);
        var actions=ui.row();ui.spring(actions);root.addView(actions);
        java.util.function.Consumer<Boolean> save=ask->{
            String text=field.getText().toString().trim();if(text.isEmpty()){field.setError("请输入批注");return;}
            if(text.length()>20000){field.setError("这条批注过长，请分段");return;}
            mark.text=text;mark.time=System.currentTimeMillis();
            p.doc.ink.replace(pg.id,old==null?List.of():List.of(old),List.of(mark));
            dialog.dismiss();p.words.clear();p.ink.clearSelection();p.save();
            if(ask)askAnnotation(p,page,mark);
        };
        actions.addView(ui.button("保存并问 AI",false,()->save.accept(true)));ui.gap(actions,9);actions.addView(ui.button("保存",true,()->save.accept(false)));
        ui.showDialog(dialog,465);ui.showKeyboard(field);
    }
    EditText multiline(String hint,String text){
        EditText input=ui.editor(hint,text);input.setSingleLine(false);input.setMinLines(3);input.setMaxLines(7);input.setGravity(Gravity.TOP|Gravity.START);
        input.setImeOptions(EditorInfo.IME_ACTION_NONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setSelection(input.length());return input;
    }
    void showAnnotation(PaperViewport p,int page,InkMark mark){
        var box=ui.pad(ui.col(),21,17);var header=ui.row();ui.flex(header,ui.heading("批注   ·   第 "+(page+1)+" 页"));
        AlertDialog dialog=new AlertDialog.Builder(ui).setView(box).create();
        if(p.doc.editable(mark.layer)){
            ui.tool(header,"pencil","编辑批注",()->{dialog.dismiss();annotation(p,mark,page);});
            ui.tool(header,"trash-2","删除批注",()->{dialog.dismiss();ui.confirm("移除这条批注？","可以通过撤销恢复。","移除",()->{
                p.doc.ink.replace(p.doc.pages.get(page).id,List.of(mark),List.of());p.ink.clearSelection();
            });});
        }
        ui.tool(header,"x","关闭",dialog::dismiss);box.addView(header);ui.gap(box,6);
        TextView quote=ui.pad(ui.sub(mark.quotation),11,10);quote.setMaxLines(5);quote.setTextIsSelectable(true);quote.setBackground(ui.bg(ui.soft,10));box.addView(quote,-1,-2);ui.gap(box,12);
        var text=ui.label(mark.text);text.setTextIsSelectable(true);text.setMaxLines(9);text.setMovementMethod(new android.text.method.ScrollingMovementMethod());box.addView(text,-1,-2);
        ui.gap(box,17);var actions=ui.row();actions.addView(ui.button("复制",false,()->{ui.copyText(mark.text);dialog.dismiss();}));ui.spring(actions);
        actions.addView(ui.button("问 AI",true,()->{dialog.dismiss();askAnnotation(p,page,mark);}));box.addView(actions);
        ui.showDialog(dialog,462);
    }
    void askAnnotation(PaperViewport p,int page,InkMark mark){
        ui.active(p);if(p.page()!=page)p.jump(page,true);ui.showAi(false);var ai=ui.ai;
        if(ai.session.busy||ai.session.importing){ui.info("批注已保存，可稍后继续提问");return;}
        String value="[第"+(page+1)+"页] "+mark.evidence();ai.session.addExcerpt(value);
        RectF r=mark.paintBounds();var pg=p.doc.pages.get(page);
        r.inset(-pg.width*.16f,-pg.height*.13f);ai.crop=new RectF(Math.max(0,r.left/pg.width),Math.max(0,r.top/pg.height),Math.min(1,r.right/pg.width),Math.min(1,r.bottom/pg.height));
        ai.cropPage=page;ai.render();ui.showKeyboard(ai.input);
    }
    void textAt(PaperViewport v,int p,PointF point,String kind,InkMark old){
        if(!v.ink.writable())return;
        var body=ui.pad(ui.col(),20,18);body.addView(ui.heading(kind.equals("comment")?"便签":"文字"));ui.gap(body,12);
        EditText field=multiline("内容",old==null?"":old.text);body.addView(field,-1,-2);
        var dialog=new AlertDialog.Builder(ui).setView(body).setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
            String s=field.getText().toString().trim();if(!s.isEmpty())insertText(v,p,point,kind,s,old);
        }).create();ui.showDialog(dialog,440);ui.showKeyboard(field);
    }
    void insertText(PaperViewport v,int index,PointF at,String kind,String text,InkMark old){
        if(!v.ink.writable()||index<0||index>=v.size())return;
        Book.Page p=v.doc.pages.get(index);var m=old==null?new InkMark():old.copy(false);
        m.kind=kind;m.text=text;if(old==null){
            m.layer=v.doc.layer;m.width=kind.equals("sticker")?p.width*.079f:Math.max(13,Math.min(64,p.width*.024f*v.ink.width/4f));
            m.color=kind.equals("quote")||kind.equals("audio")?0xff28589f:kind.equals("link")?0xff2767dc:v.ink.color;
        }
        float w=kind.equals("sticker")?m.width*1.5f:Math.min(p.width*.83f,Math.max(m.width*5,Math.min(m.width*28,m.width*(text.length()+1))));
        float margin=kind.matches("comment|quote|audio")?m.width*.8f:0;
        android.text.TextPaint paint=new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(m.width);
        var layout=android.text.StaticLayout.Builder.obtain(text,0,text.length(),paint,Math.max(1,(int)(w-margin))).setIncludePad(false).setLineSpacing(2,1.1f).build();
        float h=layout.getHeight()+margin+4;
        float x=v.infinite()?at.x:PaperViewport.clamp(at.x,0,p.width-w),y=v.infinite()?at.y:PaperViewport.clamp(at.y,0,p.height-h);
        m.pts=new float[]{x,y,1,x+w,y+h,1};v.doc.ink.replace(p.id,old==null?List.of():List.of(old),List.of(m));v.ink.clearSelection();
        if(!kind.equals("audio"))v.ink.select(index,List.of(m));
    }
    boolean openObject(PaperViewport p,int page,InkMark m){
        switch(m.kind){
            case "annotation" -> {showAnnotation(p,page,m);return true;}
            case "audio" -> {play(p.doc.book,m);return true;}
            case "tape" -> {
                var n=m.copy(false);n.revealed=!m.revealed;if(p.doc.editable(m.layer))p.doc.ink.replace(p.doc.pages.get(page).id,List.of(m),List.of(n));return true;
            }
            case "link" -> {
                String[] ref=m.link.split("#",2);if(ref.length==2&&Book.validId(ref[0])&&Book.validId(ref[1]))ui.linked(ref[0],ref[1]);else ui.openUrl(m.link);return true;
            }
            case "text","quote","comment","sticker","image" -> {p.ink.select(page,List.of(m));return true;}
            default -> {return false;}
        }
    }
    void copy(PaperViewport v){
        var ink=v.ink;copied.clear();origin=v.doc.book;copyBox=new RectF(ink.selected);
        for(var m:ink.selection)copied.add(m.copy(true));ink.clearSelection();ui.info("已复制 "+copied.size()+" 个对象");
    }
    void paste(PaperViewport v,int page,PointF target){
        if(!v.ink.writable())return;
        if(copied.isEmpty()){
            ClipData data=ui.getSystemService(ClipboardManager.class).getPrimaryClip();if(data==null||data.getItemCount()==0){ui.info("没有可粘贴的内容");return;}
            CharSequence s=data.getItemAt(0).getText();if(s!=null&&!s.toString().isEmpty())insertText(v,page,target,"text",s.toString(),null);return;
        }
        Book.Page dest=v.doc.pages.get(page);float left=target.x,top=target.y;
        float scale=v.infinite()?1:Math.min(1,Math.min(dest.width*.92f/Math.max(1,copyBox.width()),dest.height*.92f/Math.max(1,copyBox.height())));
        if(!v.infinite()){left=PaperViewport.clamp(left,0,dest.width-copyBox.width()*scale);top=PaperViewport.clamp(top,0,dest.height-copyBox.height()*scale);}
        ArrayList<InkMark> entries=new ArrayList<>();
        try{for(InkMark m:copied){
            InkMark c=m.transform(copyBox.left,copyBox.top,scale,left-copyBox.left,top-copyBox.top,true);c.layer=v.doc.layer;
            if(!c.asset.isEmpty()&&!origin.id.equals(v.doc.book.id))PortableBook.copy(origin.asset(c.asset),v.doc.book.asset(c.asset));
            if(c.kind.equals("annotation"))c.anchors=new float[0];
            entries.add(c);
        }}catch(IOException ex){ui.info("无法复制媒体");return;}
        v.doc.ink.replace(dest.id,List.of(),entries);v.ink.select(page,entries);
    }
    void selected(PaperViewport p){
        var ink=p.ink;if(ink.selection.isEmpty())return;
        var menu=ui.menu("选中 "+ink.selection.size()+" 个对象");
        if(ink.selection.size()==1){
            InkMark m=ink.selection.get(0);int page=ink.selectionPage;
            if(m.kind.equals("annotation"))menu.option("message-square-text","查看批注",()->showAnnotation(p,page,m));
            if(m.kind.matches("text|quote|comment|link|sticker")){
                menu.option("pencil","编辑文字",()->textAt(p,page,new PointF(m.pts[0],m.pts[1]),m.kind,m));
                menu.option("clipboard-copy","复制文字",()->ui.copyText(m.text));
            }
            if(m.kind.equals("audio"))menu.option("play","播放",()->play(p.doc.book,m));
        }
        menu.option("scissors","剪切",()->{
            var items=new ArrayList<>(ink.selection);int page=ink.selectionPage;copy(p);
            p.doc.ink.replace(p.doc.pages.get(page).id,items,List.of());
        }).option("layers","移到图层",()->{
            var choices=ui.menu("图层");var layers=p.doc.layers;for(int i=0;i<layers.length();i++){
                var l=layers.optJSONObject(i);String id=l.optString("id");choices.option("layers",l.optString("name"),()->ink.toLayer(id));}choices.show();
        }).option("arrow-up","移到最上方",()->ink.replaceSelection(new ArrayList<>(ink.selection),true))
        .option("image","截取并提问",()->crop(p)).show();
    }
    void recognize(PaperViewport v){capture(v,true,false);}
    void ocr(PaperViewport v,int page){
        ui.info("正在识别第 "+(page+1)+" 页");var model=v.doc;var pg=model.pages.get(page);
        ui.work(()->{InkStore.barrier();Bitmap bmp=PageOutput.render(model.book,pg,InkStore.read(model.book,pg.id),model.layers,1920,true,false);
            try{return PdfWords.recognize(bmp);}finally{bmp.recycle();}},m->{if(!v.closed)recognized(v,page,m.text);});
    }
    void recognized(PaperViewport v,int page,String s){
        if(s.trim().isEmpty()){ui.info("没有识别到文字，可将截图发给伴读");return;}
        var field=multiline("",s);field.setMaxLines(11);var root=ui.pad(ui.col(),18,16);root.addView(ui.heading("识别结果"));ui.gap(root,11);root.addView(field,-1,-2);
        var dialog=new AlertDialog.Builder(ui).setView(root).setNegativeButton("复制",(d,w)->ui.copyText(field.getText().toString()))
            .setNeutralButton("插入",(d,w)->insertText(v,page,v.center(),"text",field.getText().toString(),null))
            .setPositiveButton("问 AI",(d,w)->{ui.showAi(false);ui.ai.session.addExcerpt("[第"+(page+1)+"页，识别文字] "+field.getText());ui.showKeyboard(ui.ai.input);}).create();
        ui.showDialog(dialog,540);
    }
    void crop(PaperViewport p){capture(p,false,false);}
    void capture(PaperViewport v,boolean ocr,boolean asObject){
        RectF area;int page;
        if(v.words.has()){area=v.words.area();page=v.words.p;}
        else if(!v.ink.selection.isEmpty()){area=new RectF(v.ink.selected);page=v.ink.selectionPage;}
        else{page=v.page();var r=new RectF(0,0,v.getWidth(),v.getHeight());Matrix inv=new Matrix();v.matrix(page).invert(inv);inv.mapRect(r);area=r;}
        var model=v.doc;Book.Page pg=model.pages.get(page);area.inset(-pg.width*.014f,-pg.width*.014f);
        if(!area.intersect(0,0,pg.width,pg.height)){ui.info("请在纸面范围内截取");return;}
        var target=DeskAi.session(v);
        if(!ocr&&!asObject&&(target.busy||target.attachments.size()>=4)){ui.info("请等当前回答结束或移除一个附件");return;}
        ui.work(()->{
            InkStore.barrier();Bitmap full=PageOutput.render(model.book,pg,InkStore.read(model.book,pg.id),model.layers,2420,true,false);
            float k=full.getWidth()/pg.width;int x=Math.max(0,(int)(area.left*k)),y=Math.max(0,(int)(area.top*k));
            Bitmap bmp=Bitmap.createBitmap(full,x,y,Math.max(1,Math.min(full.getWidth()-x,(int)Math.ceil(area.width()*k))),Math.max(1,Math.min(full.getHeight()-y,(int)Math.ceil(area.height()*k))));
            if(full!=bmp)full.recycle();
            try{
                if(ocr)return PdfWords.recognize(bmp).text;
                File dir=asObject?new File(model.book.dir,"media"):new File(ui.getFilesDir(),"attachments");dir.mkdirs();File f=new File(dir,Book.uuid()+".png");
                try(OutputStream out=new FileOutputStream(f)){bmp.compress(Bitmap.CompressFormat.PNG,100,out);}return f.getAbsolutePath();
            }finally{bmp.recycle();}
        },value->{
            if(v.closed)return;if(ocr){recognized(v,page,value);return;}
            File file=new File(value);v.ink.clearSelection();v.words.clear();
            if(asObject){placeImage(v,page,v.center(),file);return;}
            var a=new Attachment();a.path=value;a.mime="image/png";a.name="第"+(page+1)+"页选区.png";a.size=file.length();a.image=true;
            target.attachments.add(a);target.save();ui.active(v);ui.showAi(false);ui.ai.render();ui.showKeyboard(ui.ai.input);
        });
    }
    void insert(PaperViewport v){
        var menu=ui.menu("插入");
        menu.option("type","文字",()->textAt(v,v.page(),v.center(),"text",null))
            .option("sticky-note","便签",()->textAt(v,v.page(),v.center(),"comment",null))
            .option("image","相册图片",()->photo(v))
            .option("scan","截取可见页面",()->capture(v,false,true))
            .option("sticker","贴纸",()->stickers(v))
            .option("link","页面双向链接",()->linkPage(v))
            .option("mic",rec==null?"录音":"完成录音",()->record(v));
        if(hasClipboard())menu.option("clipboard-paste","粘贴",()->paste(v,v.page(),v.center()));
        menu.show();
    }
    void photo(PaperViewport v){
        owner=v;where=v.center();pageId=v.current().id;
        try{ui.startActivityForResult(new Intent(Intent.ACTION_PICK).setDataAndType(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PHOTO);}
        catch(Exception e){ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),PHOTO);}
    }
    void result(int req,Intent data){
        if(req!=PHOTO||owner==null||owner.closed||data==null||data.getData()==null)return;var v=owner;PointF pos=where;int p=v.doc.number(pageId);if(p<0)return;
        Uri source=data.getData();
        ui.work(()->{
            File f=v.doc.book.asset(Book.uuid()+".jpg");f.getParentFile().mkdirs();
            try(var in=ui.getContentResolver().openInputStream(source);var out=new FileOutputStream(f)){
                if(in==null)throw new IOException("无法读取选定的图片");PortableBook.transfer(in,out,70L<<20);
            }return f;
        },file->placeImage(v,p,pos,file));
    }
    void placeImage(PaperViewport v,int page,PointF pos,File f){
        if(v.closed||!v.ink.writable())return;
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),o);
        if(o.outWidth<1){ui.info("此图片暂时无法显示");return;}
        var pg=v.doc.pages.get(page);var m=new InkMark();m.kind="image";m.layer=v.doc.layer;m.asset=f.getName();
        float scale=Math.min(pg.width*.46f/o.outWidth,pg.height*.58f/o.outHeight);
        float w=o.outWidth*scale,h=o.outHeight*scale,x=pos.x-w/2,y=pos.y-h/2;
        if(!v.infinite()){x=PaperViewport.clamp(x,0,pg.width-w);y=PaperViewport.clamp(y,0,pg.height-h);}
        m.pts=new float[]{x,y,1,x+w,y+h,1};v.doc.ink.add(pg.id,m);v.ink.select(page,List.of(m));
    }
    void stickers(PaperViewport v){
        var root=ui.pad(ui.col(),20,16);root.addView(ui.heading("贴纸"));ui.gap(root,10);var dialog=new AlertDialog.Builder(ui).setView(root).create();
        for(String line:new String[]{"🐳 🐟 🐋 🐬 🪼","💡 📌 🔥 ⭐ ✅","❤️ 💙 🎯 ✍️ 📚","❓ ❗ 🌱 🎓 🏆"}){
            var row=ui.row();root.addView(row);for(String glyph:line.split(" ")){
                var t=ui.pad(ui.text(glyph,28,ui.ink,false),4,8);t.setGravity(Gravity.CENTER);
                ui.tap(t,()->{dialog.dismiss();insertText(v,v.page(),v.center(),"sticker",glyph,null);});ui.flex(row,t);
            }
        }ui.showDialog(dialog,374);
    }
    void linkPage(PaperViewport source){
        var first=source.current();var from=source.center();
        ui.navigator.chooseBook("链接到笔记",true,target->ui.ask("目标页码","页码",String.valueOf(target.current()+1),true,s->{
            int n;try{n=Integer.parseInt(s)-1;}catch(Exception e){throw new IllegalArgumentException("请输入页码");}
            if(n<0||n>=target.count())throw new IllegalArgumentException("页码超出目标文档范围");
            if(!source.ink.writable())return;
            ui.guarded(()->{
                PaperViewport other=null;for(var v:ui.holders.keySet())if(v.doc.book.id.equals(target.id))other=v;
                Book.Page second=other==null?new Book.Page(target.pages().getJSONArray("pages").getJSONObject(n)):other.doc.pages.get(n);
                if(target.id.equals(source.doc.book.id)&&first.id.equals(second.id)){ui.info("请选择另一页");return;}
                var a=linkMark(first,from,target.title(),n,target.id,second.id);a.layer=source.doc.layer;
                var back=linkMark(second,new PointF(second.width*.07f,second.height*.04f),source.doc.book.title(),source.page(),source.doc.book.id,first.id);
                if(other!=null){back.layer=other.doc.layer;other.doc.ink.add(second.id,back);}
                else try(var store=new InkStore(target,ui::info)){InkStore.addDirect(store.db,second.id,back);target.touch();}
                source.doc.ink.add(first.id,a);ui.info("已创建双向链接");
            });
        }));
    }
    InkMark linkMark(Book.Page p,PointF xy,String title,int n,String book,String page){
        var m=new InkMark();m.kind="link";m.link=book+"#"+page;m.text="↗ "+ReadingPlan.cut(title,17)+" · "+(n+1);m.color=0xff3064e8;m.width=Math.max(12,p.width*.021f);
        float w=p.width*.55f,x=Math.min(xy.x,p.width-w),y=Math.min(xy.y,p.height-m.width*3);
        m.pts=new float[]{x,y,1,x+w,y+m.width*2.6f,1};return m;
    }
    void record(PaperViewport v){
        if(rec!=null){stop();return;}if(!v.ink.writable())return;
        if(ui.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            ui.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;
        }
        try{
            owner=v;pageId=v.current().id;where=v.center();recorded=v.doc.book.asset(Book.uuid()+".m4a");recorded.getParentFile().mkdirs();
            rec=new MediaRecorder();rec.setAudioSource(MediaRecorder.AudioSource.MIC);rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);rec.setAudioSamplingRate(44100);rec.setAudioEncodingBitRate(96000);rec.setOutputFile(recorded);rec.prepare();rec.start();
            since=SystemClock.elapsedRealtime();var bar=ui.pad(ui.row(),18,12);bar.addView(ui.icon("mic","录音",ui.danger,22,null),d(35),d(35));
            var time=new Chronometer(ui);time.setTextColor(ui.ink);time.setBase(since);time.start();ui.flex(bar,time);bar.addView(ui.button("结束并保存",true,this::stop));
            recording=new AlertDialog.Builder(ui).setView(bar).create();recording.setOnCancelListener(di->stop());ui.showDialog(recording,352);
        }catch(Exception e){if(rec!=null)rec.release();rec=null;ui.info("无法开始录音");}
    }
    void permissions(int req,int[] result){
        if(req==MIC&&result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED&&ui.active!=null)record(ui.active);
    }
    void stop(){
        var r=rec;if(r==null)return;rec=null;if(recording!=null)recording.dismiss();recording=null;
        try{r.stop();}catch(Exception e){ui.info("录音时间太短");return;}finally{r.release();}
        var v=owner;if(v==null||v.closed)return;int page=v.doc.number(pageId);if(page<0)return;
        long sec=(SystemClock.elapsedRealtime()-since)/1000;
        var m=new InkMark();m.kind="audio";m.asset=recorded.getName();m.width=v.doc.pages.get(page).width*.025f;
        m.text=String.format(Locale.ROOT,"▶  %02d:%02d",sec/60,sec%60);m.layer=v.doc.layer;m.color=0xff235baa;
        m.pts=new float[]{where.x,where.y,1,where.x+m.width*7,where.y+m.width*1.9f,1};v.doc.ink.add(pageId,m);ui.info("录音已保存在本页");
    }
    void play(Book b,InkMark m){
        if(player!=null){player.release();player=null;ui.info("已停止播放");return;}
        try{
            player=new MediaPlayer();player.setDataSource(b.asset(m.asset).getPath());player.setOnCompletionListener(p->{p.release();player=null;});
            player.setOnPreparedListener(MediaPlayer::start);player.prepareAsync();
        }catch(Exception e){if(player!=null)player.release();player=null;ui.info("录音暂时无法播放");}
    }
    void pause(){stop();if(player!=null){player.release();player=null;}}
    void close(){pause();}
}
