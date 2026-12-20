package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import org.json.*;

class DeskPages extends DeskObjects {
    DeskPages(DeskActivity host){super(host);}
    void layout(PaperViewport v){ReaderControls.layout(v);}
    void pageMenu(PaperViewport v){
        var doc=v.doc;int index=v.page();
        var m=ui.menu("第 "+(index+1)+" 页").option("file-plus","在这页后插入",()->newPage(v))
            .option("copy","复制本页",()->{doc.copy(index);v.recalc(index+1,true);})
            .option("rotate-cw","顺时针旋转",()->{v.current().rotate();doc.save(true);v.recalc(index,true);})
            .option("move-vertical","调整顺序",()->ui.ask("移到第几页","页码",String.valueOf(index+1),true,s->{
                try{int p=Integer.parseInt(s)-1;if(p<0||p>=v.size())throw new IllegalArgumentException();doc.move(index,p);v.recalc(p,true);}
                catch(Exception e){ui.info("请输入文档内的页码");}
            })).option("swatch-book","纸张与留白",()->paperSettings(v))
            .option("scissors","拆分为新笔记",()->ui.ask("选取页面","1-3, 6, 9-12",String.valueOf(index+1),s->ui.guarded(()->{
                var pages=PageOutput.range(s,v.size());ui.ask("新笔记名称","名称",doc.book.title()+" 选页",title->{
                    v.save();ui.info("正在复制选页");ui.work(()->PortableBook.combine(ui,List.of(doc.book),title,doc.book.folder(),pages),b->ui.readOther(b,false));});
            })))
            .option("book-copy","移到其他笔记",()->transfer(v))
            .option("bookmark","书签",()->ui.toggleBookmark(v));
        if(doc.removed.length()>0)m.option("archive-restore","恢复已移除的页面",()->restore(v));
        if(v.size()>1)m.option("trash-2","移除本页",()->ui.confirm("移除第 "+(index+1)+" 页？","可在页面管理中恢复。","移除",()->{
            doc.remove(index);v.recalc(Math.min(index,v.size()-1),true);
        }));
        m.show();
    }
    void restore(PaperViewport v){
        var m=ui.menu("移除的页面");for(int i=v.doc.removed.length()-1;i>=0;i--){
            int k=i;var row=v.doc.removed.optJSONObject(i);if(row==null||!row.has("page"))continue;
            m.option("archive-restore","恢复原第 "+(row.optInt("at")+1)+" 页",()->ui.guarded(()->{int p=v.doc.restore(k);v.recalc(p,true);}));
        }m.show();
    }
    void transfer(PaperViewport v){
        int index=v.page();var src=v.doc;ui.navigator.chooseBook("移动到末尾",false,b->{
            boolean open=ui.holders.keySet().stream().anyMatch(p->p.doc.book.id.equals(b.id));
            if(open){ui.info("请先关闭目标笔记的对照窗口");return;}
            ui.confirm("将本页移到「"+b.title()+"」？","目标笔记保留原件备份。原页可从页面管理恢复。","移动",()->{
                v.save();String originalPage=src.pages.get(index).id;
                ui.work(()->{
                    InkStore.barrier();Book target=Book.open(ui,b.id);
                    var data=target.pages();var pages=data.getJSONArray("pages");
                    var origin=src.pages.get(index);var appended=Book.copy(origin.data);String id=Book.uuid();appended.put("id",id);
                    if(origin.source>=0){
                        File staged=new File(target.dir,"insert-"+Book.uuid()+".pdf");
                        try(var dest=target.pdf().isFile()?PdfWords.open(target.pdf()):new com.tom_roush.pdfbox.pdmodel.PDDocument();
                            var original=PdfWords.open(src.book.pdf())){
                            var page=original.getPage(origin.source);var added=dest.importPage(page);added.setResources(page.getResources());
                            added.setCropBox(page.getCropBox());added.setRotation(page.getRotation());appended.put("source",dest.getNumberOfPages()-1);
                            dest.save(staged);
                        }
                        if(target.pdf().isFile()){
                            if(target.original().equals(target.pdf())){
                                File copy=new File(target.dir,"original.pdf");PortableBook.copy(target.pdf(),copy);target.set("original",copy.getName());
                            }
                            File saved=new File(target.dir,"revisions/"+Book.uuid()+".pdf");saved.getParentFile().mkdirs();
                            PortableBook.copy(target.pdf(),saved);
                        }
                        if(!staged.renameTo(target.pdf()))throw new IOException("追加页面失败");
                    }
                    if(appended.has("image")){String name=appended.getString("image");PortableBook.copy(src.book.asset(name),target.asset(name));}
                    try(var store=new InkStore(target,msg->{})){
                        for(var m:InkStore.read(src.book,originalPage)){
                            var copy=m.copy(true);copy.layer="default";
                            if(!copy.asset.isEmpty())PortableBook.copy(src.book.asset(copy.asset),target.asset(copy.asset));
                            InkStore.addDirect(store.db,id,copy);
                        }
                    }
                    pages.put(appended);target.savePages(data);Shelf.remember(target);return target;
                },target->{
                    if(!v.closed){
                        int p=v.doc.number(originalPage);
                        if(p>=0&&v.size()>1){v.doc.remove(p);v.recalc(Math.min(p,v.size()-1),true);ui.info("已移动到目标笔记");}
                        else ui.info("已复制到目标笔记，当前笔记保留最后一页");
                    }
                });
            });
        });
    }
    void newPage(PaperViewport v){
        var m=ui.menu("插入页面");
        for(String s:new String[]{"blank","lined","grid","dots","cornell"}){
            m.option(templateIcon(s),templateName(s),()->{
                Book.Page page=v.current();var paper=Book.paper(s,page.w(),page.h());int n=v.page()+1;
                v.doc.add(n,new Book.Page(paper));v.recalc(n,true);
            });
        }
        m.option("rectangle-horizontal","横向空白页",()->{int n=v.page()+1;v.doc.add(n,new Book.Page(Book.paper("blank",1754,1240)));v.recalc(n,true);});m.show();
    }
    static String templateName(String s){return switch(s){case "lined"->"横线纸";case "grid"->"方格纸";case "dots"->"点阵纸";case "cornell"->"康奈尔笔记";default->"空白纸";};}
    static String templateIcon(String s){return switch(s){case "lined"->"align-justify";case "grid"->"grid-2x2";case "dots"->"grip";case "cornell"->"panel-left";default->"file";};}
    void paperSettings(PaperViewport v){
        var page=v.current();var m=ui.menu("纸张与留白");
        if(page.source<0&&!page.data.has("image")){
            for(String s:new String[]{"blank","lined","grid","dots","cornell"})
                m.option(page.data.optString("template").equals(s)?"check":templateIcon(s),templateName(s),()->{Book.put(page.data,"template",s);v.doc.save(false);});
            m.option("palette","纸张颜色",()->{
                var list=ui.menu("纸色");int[] colors={-1,0xfffdf8e9,0xffecf6ed,0xfff0f4fa,0xff252c36};
                String[] names={"纯白","米黄","浅绿","灰蓝","深灰"};for(int i=0;i<names.length;i++){int k=i;
                    list.option("circle",names[i],()->{Book.put(page.data,"color",colors[k]);v.doc.save(false);});}list.show();
            });
            m.option("rows-2","格线间距",()->ui.ask("格线间距","20–180",String.valueOf(page.data.optInt("spacing",43)),true,s->{
                try{int step=Integer.parseInt(s);Book.put(page.data,"spacing",Math.min(180,Math.max(20,step)));v.doc.save(false);}catch(Exception ignored){}
            }));
        }
        m.option("panel-left","留白与布局",()->layout(v)).show();
    }
    void layers(PaperViewport v){
        var doc=v.doc;var m=ui.menu("图层");for(int i=doc.layers.length()-1;i>=0;i--){
            var l=doc.layers.optJSONObject(i);if(l==null)continue;String id=l.optString("id");
            String name=l.optString("name","书写层");int pos=i;var label=name+(doc.layer.equals(id)?"   ·   当前":"")+(l.optBoolean("locked")?"   ·   锁定":"");
            m.option(l.optBoolean("visible",true)?"layers":"eye-off",label,()->{
                boolean visible=l.optBoolean("visible",true),locked=l.optBoolean("locked");
                var inner=ui.menu(name)
                    .option("pen-tool","在此层书写",()->{doc.layer=id;Book.put(l,"visible",true);Book.put(l,"locked",false);doc.save(false);})
                    .option(visible?"eye-off":"eye",visible?"隐藏":"显示",()->{Book.put(l,"visible",!visible);v.ink.clearSelection();doc.save(false);})
                    .option(locked?"lock-open":"lock-keyhole",locked?"解锁":"锁定",()->{Book.put(l,"locked",!locked);v.ink.clearSelection();doc.save(false);})
                    .option("pencil","重命名",()->ui.ask("图层名称","名称",name,s->{Book.put(l,"name",s);doc.save(false);}));
                if(pos<doc.layers.length()-1)inner.option("arrow-up","上移",()->swapLayer(doc,pos,pos+1));
                if(pos>0)inner.option("arrow-down","下移",()->swapLayer(doc,pos,pos-1));inner.show();
            });
        }
        m.divider().option("plus","添加图层",()->ui.ask("新图层","名称","图层 "+(doc.layers.length()+1),s->{
            doc.layer=Book.uuid();doc.layers.put(Book.layer(doc.layer,s));doc.save(false);layers(v);
        })).show();
    }
    void swapLayer(DeskBook doc,int from,int to){ui.guarded(()->{var a=doc.layers.get(from);doc.layers.put(from,doc.layers.get(to));doc.layers.put(to,a);doc.save(false);});}
}
