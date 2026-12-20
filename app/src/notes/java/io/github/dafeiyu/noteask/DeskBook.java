package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** State and immutable-on-turn snapshots are separated from the scroll surface. */
final class DeskBook implements AutoCloseable {
    final Context context;
    final Book book;
    JSONObject structure;
    final ArrayList<Book.Page> pages=new ArrayList<>();
    final InkStore ink;
    JSONArray layers,outline,removed;
    BookIndex index;
    String layer;
    String layout;
    boolean horizontal,locked,closed,single;
    boolean dirty;
    float margin;
    Runnable refresh=()->{};
    final Consumer<String> warn;
    DeskBook(Context source,Book book,Consumer<String> warn)throws Exception{
        this.context=source.getApplicationContext();this.book=book;this.warn=warn;
        structure=book.pages();var arr=structure.getJSONArray("pages");if(arr.length()<1)throw new IOException("笔记暂无页面");
        for(int i=0;i<arr.length();i++)pages.add(new Book.Page(arr.getJSONObject(i)));
        outline=array("outline");layers=array("layers");removed=array("removed");
        if(layers.length()==0)layers.put(Book.layer("default","书写层"));
        layer=book.data.optString("layer",layers.getJSONObject(0).optString("id"));
        if(findLayer(layer)==null)layer=layers.getJSONObject(0).optString("id");
        layout=book.data.optString("layout","fixed");horizontal=book.data.optBoolean("horizontal");
        if(!layout.matches("fixed|free|infinite"))layout="fixed";
        single=book.data.optBoolean("single",false);
        locked=book.data.optBoolean("lockZoom");margin=Math.min(.85f,Math.max(0,(float)book.data.optDouble("margin",0)));
        ink=new InkStore(book,warn);ink.useLayers(layers);ink.changed=()->refresh.run();updateIndex();
    }
    JSONObject findLayer(String id){
        for(int i=0;i<layers.length();i++){var l=layers.optJSONObject(i);if(l!=null&&l.optString("id").equals(id))return l;}return null;
    }
    boolean visible(String id){return PageOutput.visible(layers,id);}
    boolean editable(String id){JSONObject l=findLayer(id);return l==null||l.optBoolean("visible",true)&&!l.optBoolean("locked");}
    JSONArray array(String key)throws Exception{
        JSONArray a=structure.optJSONArray(key);if(a==null){a=new JSONArray();structure.put(key,a);}return a;
    }
    int number(String id){for(int i=0;i<pages.size();i++)if(id.equals(pages.get(i).id))return i;return -1;}
    int pageOfSource(int source){for(int i=0;i<pages.size();i++)if(pages.get(i).source==source)return i;return -1;}
    void updateIndex(){
        if(index!=null)index.close();int[] locations=new int[pages.size()];String[] keys=new String[pages.size()];
        for(int i=0;i<pages.size();i++){locations[i]=pages.get(i).source;keys[i]=pages.get(i).id;}
        index=new BookIndex(context,book,new ArrayList<>(pages),locations,keys,outline,layers);
    }
    void save(boolean rebuild){
        ink.useLayers(layers);
        var array=new JSONArray();for(var p:pages)array.put(p.data);
        Book.put(structure,"pages",array);Book.put(structure,"layers",layers);Book.put(structure,"outline",outline);Book.put(structure,"removed",removed);
        book.set("count",pages.size()).set("layout",layout).set("layer",layer).set("horizontal",horizontal).set("single",single).set("lockZoom",locked).set("margin",margin);
        book.set("modified",System.currentTimeMillis());dirty=true;
        final JSONObject snap=Book.copy(structure),meta=Book.copy(book.data);
        Shelf.IO.execute(()->{try{Book.write(new File(book.dir,"pages.json"),snap);Shelf.saveReaderMetadata(book,meta);}
            catch(Exception e){warn.accept("没有保存页面变更，请检查存储空间");}});
        if(rebuild)updateIndex();refresh.run();
    }
    void savePosition(int pos,float zoom,float offset,float cross){
        book.set("current",Math.min(Math.max(0,pos),pages.size()-1)).set("layout",layout).set("layer",layer)
            .set("horizontal",horizontal).set("single",single).set("lockZoom",locked).set("margin",margin)
            .set("zoom",zoom).set("offset",offset).set("cross",cross);
        final JSONObject snap=Book.copy(book.data);
        Shelf.IO.execute(()->{try{Shelf.saveReaderMetadata(book,snap);}catch(IOException e){warn.accept("未能保存阅读位置");}});
    }
    void add(int at,Book.Page page){pages.add(Math.max(0,Math.min(pages.size(),at)),page);save(true);}
    void copy(int at){Book.Page p=pages.get(at);JSONObject data=Book.copy(p.data);
        Book.put(data,"id",Book.uuid());Book.Page copy=new Book.Page(data);
        ArrayList<InkMark> items=new ArrayList<>();for(var m:ink.require(p.id))items.add(m.copy(true));
        ink.replace(copy.id,List.of(),items);add(at+1,copy);}
    void move(int at,int to){if(at!=to){var p=pages.remove(at);pages.add(to,p);save(true);}}
    void remove(int n){
        if(pages.size()<2){warn.accept("需要保留至少一页");return;}
        Book.Page page=pages.remove(n);var entry=new JSONObject();Book.put(entry,"at",n);Book.put(entry,"page",page.data);removed.put(entry);save(true);
    }
    int restore(int n)throws Exception{
        JSONObject row=(JSONObject)removed.remove(n);int at=Math.min(pages.size(),Math.max(0,row.getInt("at")));
        add(at,new Book.Page(row.getJSONObject("page")));return at;
    }
    int at(){return book.current();}
    @Override public void close(){
        if(closed)return;closed=true;
        index.close();boolean touched=dirty||!ink.undo.isEmpty()||!ink.redo.isEmpty();
        ink.close();if(touched)Shelf.IO.execute(()->{try{InkStore.barrier();PageOutput.cover(book);}catch(Exception ignored){}});
    }
    static final class BookIndex extends ReadIndex {
        final Book book;final List<Book.Page> pages;final JSONArray layers;
        final ConcurrentHashMap<Integer,PdfWords.MapPage> paper=new ConcurrentHashMap<>();
        BookIndex(Context c,Book b,List<Book.Page> pages,int[] sources,String[] ids,JSONArray outline,JSONArray layers){
            super(c,b.title(),b.pdf(),b.id,sources,ids,outline);book=b;this.pages=pages;this.layers=layers;
        }
        @Override PdfWords.MapPage map(int number,boolean ocr){
            if(number<1||number>count()||sources[number-1]>=0)return super.map(number,ocr);
            Book.Page p=pages.get(number-1);var cached=paper.get(number);if(cached!=null)return cached;
            var result=new PdfWords.MapPage();
            if(ocr)try{
                List<InkMark> items=InkStore.read(book,p.id);
                if(!items.isEmpty()||p.data.has("image")){
                    Bitmap rendered=PageOutput.render(book,p,items,layers,1720,true,false);
                    try{result=PdfWords.recognize(rendered);}finally{rendered.recycle();}
                    if(paper.size()>=6)paper.clear();paper.put(number,result);
                }
            }catch(Exception ignored){}
            remember(number,result);return result;
        }
        @Override ReadingPlan.Page page(int number,boolean ocr)throws Exception{
            var page=super.page(number,ocr);Book.Page p=pages.get(number-1);
            StringBuilder note=new StringBuilder();int writing=0;boolean figures=false;
            List<InkMark> visibleMarks=InkStore.read(book,p.id);
            visibleMarks.sort((a,b)->Boolean.compare(b.kind.equals("annotation"),a.kind.equals("annotation")));
            for(var m:visibleMarks){
                if(!PageOutput.visible(layers,m.layer))continue;
                if(m.kind.equals("annotation"))note.append('\n').append(ReadingPlan.cut(m.evidence(),2800));
                else if(!m.text.isEmpty()&&!m.marker()&&!m.kind.equals("underline")&&!m.kind.equals("strike"))note.append('\n').append(ReadingPlan.cut(m.text,950));
                else if(m.kind.equals("image"))figures=true;else if(!m.marker())writing++;
                if(note.length()>3000)break;
            }
            if(note.length()>0)page.text="〔本页个人批注，非原文〕"+note+"\n〔本页原文〕\n"+page.text;
            page.visual|=figures||p.source<0||writing>=6;return page;
        }
        @Override String picture(int n,int size,RectF crop)throws Exception{
            Book.Page target=pages.get(n-1);var marks=InkStore.read(book,target.id);
            if(marks.isEmpty()&&target.source>=0&&target.angle==0)return super.picture(n,size,crop);
            Bitmap bmp=PageOutput.render(book,target,marks,layers,crop==null?size:2150,true,crop==null);
            try{
                if(crop==null)return data(bmp);
                int x=Math.max(0,(int)(bmp.getWidth()*crop.left)),y=Math.max(0,(int)(bmp.getHeight()*crop.top));
                int w=Math.min(bmp.getWidth()-x,(int)Math.ceil(bmp.getWidth()*crop.width())),h=Math.min(bmp.getHeight()-y,(int)Math.ceil(bmp.getHeight()*crop.height()));
                if(w<4||h<4)return data(bmp);
                Bitmap section=Bitmap.createBitmap(bmp,x,y,w,h);
                try{return data(section);}finally{if(section!=bmp)section.recycle();}
            }finally{bmp.recycle();}
        }
    }
}
