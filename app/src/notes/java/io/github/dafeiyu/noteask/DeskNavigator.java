package io.github.dafeiyu.noteask;

import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

final class DeskNavigator {
    final DeskActivity ui;
    PaperViewport paper;
    AlertDialog dialog;
    LinearLayout tabs,controls;
    RecyclerView content;
    Pages adapter;
    TextView footer;
    String section;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService queue=Executors.newSingleThreadExecutor();
    volatile int task;
    final List<Row> rows=new ArrayList<>();
    static final class Row {
        int page;String label,detail;InkMark object;int depth;int[] range;
        Row(int n,String title,String more){page=n;label=title;detail=more;}
    }
    DeskNavigator(DeskActivity host){ui=host;}
    int d(float size){return ui.dp(size);}
    void open(PaperViewport target,String tab){
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();paper=target;ui.hideBubble(null);ui.hideKeyboard();
        var root=ui.pad(ui.col(),14,10,14,9);root.setBackground(ui.bg(ui.white,18));var header=ui.row();
        ui.flex(header,ui.shortText(ui.heading(target.doc.book.title())));
        ui.tool(header,"plus","新增页面",()->{dialog.dismiss();ui.tools.newPage(paper);});ui.tool(header,"x","关闭",()->dialog.dismiss());
        root.addView(header,-1,d(44));tabs=ui.row();var scroll=new HorizontalScrollView(ui);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(tabs);
        root.addView(scroll,-1,d(44));controls=ui.col();root.addView(controls,-1,-2);
        content=new RecyclerView(ui);content.setItemAnimator(null);content.setClipToPadding(false);content.setPadding(0,d(5),0,d(10));ui.flex(root,content);
        footer=ui.pad(ui.sub(""),7,5);root.addView(footer,-1,d(32));ui.tap(footer,()->{dialog.dismiss();ui.askPage(paper);});
        dialog=new AlertDialog.Builder(ui).setView(root).create();dialog.setOnDismissListener(x->{task++;main.removeCallbacksAndMessages(null);});
        dialog.show();var w=dialog.getWindow();if(w!=null){
            w.setBackgroundDrawable(ui.bg(ui.white,19));w.setDimAmount(.18f);w.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            var attrs=w.getAttributes();attrs.x=d(8);w.setAttributes(attrs);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setLayout(Math.min(d(388),ui.getResources().getDisplayMetrics().widthPixels-d(20)),Math.max(d(230),ui.screen.getHeight()-d(16)));
        }
        select(tab);
    }
    void select(String key){
        task++;section=key;tabs.removeAllViews();rows.clear();controls.removeAllViews();
        for(String s:new String[]{"页面","大纲","书签","批注","搜索"}){
            boolean chosen=key.equals(s);var t=ui.pad(ui.text(s,13,chosen?ui.blue:ui.muted,chosen),10,7);t.setGravity(Gravity.CENTER);
            if(chosen)t.setBackground(ui.bg(ui.pale,11));tabs.addView(t,-2,d(34));ui.gap(tabs,3);
            ui.tap(t,()->{ui.hideKeyboard();select(s);});
        }
        adapter=new Pages(key.equals("页面"));content.setLayoutManager(new GridLayoutManager(ui,adapter.thumbs?3:1));content.setAdapter(adapter);
        footer.setText((paper.page()+1)+" / "+paper.size());
        switch(key){
            case "页面" -> {
                for(int i=0;i<paper.size();i++)rows.add(new Row(i,String.valueOf(i+1),""));
                adapter.notifyDataSetChanged();content.scrollToPosition(Math.max(0,paper.page()-2));
            }
            case "大纲" -> {
                var array=paper.doc.outline;
                for(int i=0;i<array.length();i++){var obj=array.optJSONObject(i);if(obj==null)continue;int page=paper.doc.number(obj.optString("page"));if(page<0)continue;
                    Row row=new Row(page,obj.optString("label"),"");row.depth=Math.min(6,obj.optInt("depth"));rows.add(row);}
                control("list-plus","添加当前页到大纲",()->ui.ask("大纲标题","名称","",s->ui.guarded(()->{
                    array.put(new JSONObject().put("id",Book.uuid()).put("label",s).put("page",paper.current().id).put("depth",0));
                    paper.doc.save(true);select("大纲");
                })));
                finishRows("还没有大纲");
            }
            case "书签" -> {
                control(paper.current().bookmark()?"bookmark":"bookmark-plus",paper.current().bookmark()?"移除当前页书签":"收藏当前页",()->{ui.toggleBookmark(paper);select("书签");});
                for(int i=0;i<paper.size();i++){
                    var p=paper.doc.pages.get(i);if(p.bookmark())rows.add(new Row(i,p.data.optString("bookmarkTitle","第 "+(i+1)+" 页"),""));
                }finishRows("还没有书签");
            }
            case "批注" -> marks();
            case "搜索" -> {
                EditText search=ui.editor("查找这份笔记","");search.setSingleLine(true);search.setTextSize(14);
                controls.addView(search,-1,d(44));ui.gap(controls,4);footer.setText("");
                final Runnable go=()->search(search.getText().toString().trim());
                WhaleUi.changed(search,s->{task++;main.removeCallbacks(go);main.postDelayed(go,310);});
                search.setOnEditorActionListener((v,action,event)->{main.removeCallbacks(go);ui.hideKeyboard();go.run();return true;});
                ui.showKeyboard(search);
            }
        }
    }
    void control(String icon,String label,Runnable job){controls.addView(ui.item(icon,label,false,job),-1,d(43));}
    void finishRows(String empty){
        adapter.notifyDataSetChanged();footer.setText(rows.isEmpty()?empty:rows.size()+" 项   ·   第 "+(paper.page()+1)+" 页");
    }
    void marks(){
        int t=task;var model=paper.doc;footer.setText("正在查找批注");
        queue.execute(()->{
            ArrayList<Row> found=new ArrayList<>();
            try{
                InkStore.barrier();try(var c=model.ink.db.rawQuery("SELECT page,data FROM marks ORDER BY rowid DESC",null)){
                    Map<String,Integer> order=new HashMap<>();for(int i=0;i<model.pages.size();i++)order.put(model.pages.get(i).id,i);
                    Set<Integer> handwriting=new HashSet<>();
                    while(c.moveToNext()&&t==task){
                        Integer n=order.get(c.getString(0));if(n==null)continue;
                        InkMark m=InkMark.parse(c.getString(1));if(!model.visible(m.layer))continue;
                        String label=switch(m.kind){case "annotation"->"文字批注";case "highlight"->"高亮";case "comment"->"便签";case "quote"->"摘录";case "text"->"文字";
                            case "audio"->"录音";case "link"->"链接";case "image"->"图片";case "underline"->"下划线";case "strike"->"删除线";default->"手写";};
                        if("手写".equals(label)&&!handwriting.add(n))continue;if(m.marker()&&m.text.isEmpty()&&!m.kind.equals("marker"))continue;
                        Row row=new Row(n,label+(m.text.isEmpty()?"":" · "+ReadingPlan.cut(m.text,85)),ReadingPlan.cut(m.quotation,90));row.object=m;found.add(row);
                    }
                    found.sort(Comparator.comparingInt(i->i.page));
                }
            }catch(Exception ignored){}
            main.post(()->{if(t==task){rows.addAll(found);finishRows("还没有批注");}});
        });
    }
    void search(String q){
        int t=++task;rows.clear();adapter.notifyDataSetChanged();if(q.isEmpty()){footer.setText("");return;}
        var model=paper.doc;int all=paper.size(),first=paper.page();footer.setText("正在搜索");
        var list=new ArrayList<>(model.pages);
        queue.execute(()->{
            int hits=0,unread=0;
            for(int step=0;step<all&&t==task;step++){
                int n=(first+step)%all;var m=model.index.map(n+1,false);
                if(m.text.isEmpty()&&!m.scanned&&list.get(n).source>=0){
                    if(all<=30||step<3)m=model.index.map(n+1,true);else unread++;
                }
                List<Row> batch=new ArrayList<>();
                for(int[] range:m.find(q)){
                    Row row=new Row(n,m.excerpt(Math.max(0,range[0]-18),Math.min(m.glyphs.size()-1,range[1]+42)),"");
                    row.range=range;batch.add(row);if(++hits>=1000)break;
                }
                try{
                    for(var mark:InkStore.load(model.ink.db,list.get(n).id))if(model.visible(mark.layer)&&!mark.text.isEmpty()&&mark.text.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))){
                        Row r=new Row(n,ReadingPlan.focus(mark.text,q,120),"批注");r.object=mark;batch.add(r);hits++;
                    }
                }catch(Exception ignored){}
                if(!batch.isEmpty()||step%12==0){
                    int done=step+1;main.post(()->{if(task!=t)return;int start=rows.size();rows.addAll(batch);adapter.notifyItemRangeInserted(start,batch.size());footer.setText(rows.size()+" 处   ·   "+done+" / "+all);});
                }
                if(hits>=1000)break;
            }
            final int left=unread;
            main.post(()->{if(task==t){
                footer.setText(rows.size()+" 处"+(left>0?"  ·  "+left+" 页未识别":""));
                if(left>0)control("scan-text","识别剩余扫描页",()->ocrSearch(q));
            }});
        });
    }
    void ocrSearch(String q){
        int t=++task;var index=paper.doc.index;int all=paper.size();
        while(controls.getChildCount()>2)controls.removeViewAt(controls.getChildCount()-1);
        queue.execute(()->{
            for(int i=1;i<=all&&t==task;i++){int k=i;var m=index.map(i,false);if(m.text.isEmpty()&&!m.scanned)index.map(i,true);
                main.post(()->{if(t==task)footer.setText("本地识别  "+k+" / "+all);});}
            main.post(()->{if(t==task)search(q);});
        });
    }
    void pick(Row row){
        dialog.dismiss();ui.hideKeyboard();paper.jump(row.page,true);
        var page=paper.doc.pages.get(row.page);
        if(row.object!=null){
            paper.reveal(row.page,row.object.bounds());
            if("annotation".equals(row.object.kind))ui.tools.showAnnotation(paper,row.page,row.object);
            else paper.ink.select(row.page,List.of(row.object));
        }else if(row.range!=null)paper.inspect(row.page,true,m->{
            paper.words.set(row.page,m,row.range[0],row.range[1]);paper.reveal(row.page,paper.words.area());ui.selectionBubble(paper);
        });
    }
    void hold(Row row){
        if(section.equals("书签")){
            var p=paper.doc.pages.get(row.page);
            ui.menu(row.label).option("pencil","给书签命名",()->ui.ask("书签名称","名称",row.label,v->{Book.put(p.data,"bookmarkTitle",v);paper.doc.save(false);select("书签");}))
                .option("trash-2","移除书签",()->{Book.put(p.data,"bookmark",false);paper.doc.save(false);select("书签");}).show();return;
        }
        if(section.equals("大纲")){
            for(int i=0;i<paper.doc.outline.length();i++){
                JSONObject o=paper.doc.outline.optJSONObject(i);if(o==null||!o.optString("label").equals(row.label)||!o.optString("page").equals(paper.doc.pages.get(row.page).id))continue;
                int pos=i;ui.menu(row.label).option("pencil","重命名",()->ui.ask("重命名大纲","名称",row.label,s->{Book.put(o,"label",s);paper.doc.save(true);select("大纲");}))
                    .option("trash-2","移除大纲项",()->{paper.doc.outline.remove(pos);paper.doc.save(true);select("大纲");}).show();return;
            }
        }
        dialog.dismiss();paper.jump(row.page,true);ui.tools.pageMenu(paper);
    }
    class Tile extends RecyclerView.ViewHolder {
        TextView title,detail,badge;ImageView image;Future<?> load;
        Tile(LinearLayout card,boolean thumbnail){
            super(card);title=ui.text("",13,ui.ink,false);detail=ui.sub("");badge=ui.sub("");
            if(thumbnail){
                card.setGravity(Gravity.CENTER_HORIZONTAL);image=new ImageView(ui);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                image.setBackground(ui.bg(ui.soft,6));card.addView(image,-1,d(119));title.setGravity(Gravity.CENTER);card.addView(title,-1,d(28));
            }else{
                var box=ui.col();title.setMaxLines(3);box.addView(title);detail.setMaxLines(2);box.addView(detail);ui.flex(card,box);
                ui.gap(card,8);card.addView(badge);
            }
        }
    }
    class Pages extends RecyclerView.Adapter<Tile>{
        final boolean thumbs;Pages(boolean thumbs){this.thumbs=thumbs;}
        @Override public int getItemCount(){return rows.size();}
        @Override public Tile onCreateViewHolder(ViewGroup parent,int type){
            var card=ui.pad(thumbs?ui.col():ui.row(),thumbs?6:9,thumbs?7:10);card.setMinimumHeight(d(48));
            card.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));return new Tile(card,thumbs);
        }
        @Override public void onViewRecycled(Tile tile){if(tile.load!=null)tile.load.cancel(false);tile.itemView.setTag(null);}
        @Override public void onBindViewHolder(Tile tile,int index){
            Row row=rows.get(index);var p=paper.doc.pages.get(row.page);boolean on=paper.page()==row.page;
            tile.itemView.setTag(row);tile.itemView.setBackground(ui.bg(on?ui.pale:Color.TRANSPARENT,12));tile.title.setTextColor(on?ui.blue:ui.ink);
            tile.title.setText((thumbs&&p.bookmark()?"◆  ":"")+row.label);ui.tap(tile.itemView,()->pick(row));tile.itemView.setOnLongClickListener(v->{hold(row);return true;});
            tile.itemView.setContentDescription("第 "+(row.page+1)+" 页 "+row.label);
            if(thumbs){
                tile.image.setImageDrawable(null);if(tile.load!=null)tile.load.cancel(false);
                var doc=paper.doc;tile.load=Shelf.PREVIEWS.submit(()->{
                    try{if(tile.itemView.getTag()!=row||doc.closed)return;
                        Bitmap bmp=PageOutput.render(doc.book,p,InkStore.read(doc.book,p.id),doc.layers,335,true,true);
                        main.post(()->{if(tile.itemView.getTag()==row&&!doc.closed)tile.image.setImageBitmap(bmp);});}
                    catch(Exception ignored){}
                });
            }else{
                tile.title.setPadding(d(row.depth*10),0,0,0);tile.detail.setText(row.detail);tile.detail.setVisibility(row.detail.isEmpty()?View.GONE:View.VISIBLE);
                tile.badge.setText(String.valueOf(row.page+1));
            }
        }
    }
    void other(boolean side){chooseBook(side?"对照阅读":"打开笔记",false,b->ui.readOther(b,side));}
    void chooseBook(String title,boolean includeCurrent,Consumer<Book> done){
        var root=ui.pad(ui.col(),18,14);var bar=ui.row();ui.flex(bar,ui.heading(title));
        AlertDialog popup=new AlertDialog.Builder(ui).setView(root).create();ui.tool(bar,"x","关闭",popup::dismiss);root.addView(bar);ui.gap(root,6);
        EditText field=ui.editor("搜索笔记","");field.setSingleLine();root.addView(field,-1,d(44));ui.gap(root,8);
        ListView list=new ListView(ui);list.setDivider(null);list.setVerticalScrollBarEnabled(false);root.addView(list,-1,d(Math.max(160,Math.min(425,ui.sh()-245))));
        ArrayList<Book> all=new ArrayList<>(),filtered=new ArrayList<>();
        BaseAdapter a=new BaseAdapter(){
            public int getCount(){return filtered.size();}
            public Object getItem(int i){return filtered.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int position,View recycled,ViewGroup parent){
                Book b=filtered.get(position);var row=ui.pad(ui.row(),6,10);row.addView(ui.icon("book-open",b.kind(),ui.blue,19,null),d(31),d(32));ui.gap(row,9);
                var block=ui.col();block.addView(ui.shortText(ui.label(b.title())));ui.gap(block,4);block.addView(ui.shortText(ui.sub((b.folder().isEmpty()?"":b.folder()+"  ·  ")+b.count()+" 页")));ui.flex(row,block);return row;
            }
        };
        list.setAdapter(a);list.setOnItemClickListener((parent,row,pos,id)->{popup.dismiss();ui.hideKeyboard();done.accept(filtered.get(pos));});
        Consumer<String> filter=s->{filtered.clear();String query=s.trim().toLowerCase(Locale.ROOT);
            for(Book b:all)if(!b.trashed()&&(includeCurrent||!b.id.equals(ui.active.doc.book.id))&&(b.title()+" "+b.tags()+" "+b.folder()).toLowerCase(Locale.ROOT).contains(query))filtered.add(b);
            a.notifyDataSetChanged();};
        WhaleUi.changed(field,filter);ui.showDialog(popup,460);
        ui.work(()->Shelf.all(ui),listResult->{all.addAll(listResult);all.sort((a1,b)->Long.compare(b.data.optLong("opened"),a1.data.optLong("opened")));filter.accept(field.getText().toString());});
    }
    void close(){task++;if(dialog!=null)dialog.dismiss();queue.shutdownNow();main.removeCallbacksAndMessages(null);}
}
