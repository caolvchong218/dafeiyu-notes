package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.*;
import org.json.*;

/** A folder library with stable covers and recycled cells, even for large local collections. */
public final class LibraryActivity extends WhaleUi {
    private final ArrayList<Book> collection=new ArrayList<>();
    private final ArrayList<Object> visible=new ArrayList<>();
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private final LruCache<String,Bitmap> covers=new LruCache<>(20*1024*1024){
        @Override protected int sizeOf(String key,Bitmap value){return value.getAllocationByteCount();}
    };
    private FrameLayout screen,shade;
    private LinearLayout root,side,body,nav,tabs,footer;
    private TextView title,summary,none;
    private RecyclerView grid;
    private Adapter adapter;
    private EditText search;
    private String area="所有文档",folder="",kind="全部",query="";
    private boolean listMode,picking,loaded,collapse,showSearch;
    private int sort=LibraryOrder.READ;
    LibraryDrag drag;
    private View undoBar;
    private final Runnable clearUndo=this::dismissUndo;
    private LibraryOrder order=new LibraryOrder();
    Set<String> foldersForDrop(){return folderNames;}
    private long lastOpened;
    private Book resumeBook;
    private Set<String> folderNames=new LinkedHashSet<>();
    private Set<String> starredFolders=Collections.emptySet();
    private ExportHub export;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);export=new ExportHub(this);
        listMode=options.getBoolean("list",false);sort=options.getInt("mixedSort",LibraryOrder.READ);collapse=options.getBoolean("collapse",false);
        if(state!=null){folder=state.getString("folder","");area=state.getString("area","所有文档");kind=state.getString("kind","全部");}
        screen=new FrameLayout(this);root=row();root.setBackgroundColor(white);screen.addView(root,new FrameLayout.LayoutParams(-1,-1));
        side=col();side.setBackgroundColor(rail);body=col();root.addView(side,dp(218),-1);root.addView(body,new LinearLayout.LayoutParams(0,-1,1));
        nav=row();tabs=row();footer=row();body.addView(nav,-1,dp(68));body.addView(tabs,-1,dp(48));
        FrameLayout stage=new FrameLayout(this);body.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        grid=new RecyclerView(this);grid.setClipToPadding(false);grid.setItemAnimator(null);grid.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        grid.setPadding(dp(18),dp(12),dp(18),dp(30));grid.setHasFixedSize(true);adapter=new Adapter();grid.setAdapter(adapter);
        drag=new LibraryDrag(this,screen,grid,side,this::dropped);
        stage.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        none=text("正在整理资料库…",15,muted,false);none.setGravity(Gravity.CENTER);stage.addView(none,new FrameLayout.LayoutParams(-1,-1));
        body.addView(footer);footer.setVisibility(View.GONE);setContentView(screen);
        grid.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)grid.post(this::layout);});
        build();layout();load();
        // A cold launch should return to the reader only if it was the last screen.
        // Back to the library, file imports and backup commands stay on their own route.
        if(state==null&&Intent.ACTION_MAIN.equals(getIntent().getAction())&&!getIntent().hasExtra("command")
                &&options.getBoolean(DeskSession.AT_DESK,false)){
            String id=DeskSession.load(options).focus;
            if(id!=null)startActivity(DeskActivity.read(this,id));
        }
    }
    private void load(){
        work(()->{List<Book> list=Shelf.scan(this);FolderIndex index=Shelf.folderInfo(this);
            folderNames=index.names;starredFolders=index.stars;return list;},list->{
            collection.clear();collection.addAll(list);loaded=true;updateResumeBook();build();refresh(false);
            String command=getIntent().getStringExtra("command");getIntent().removeExtra("command");
            if("backup".equals(command))export.backup(collection);
            else if("restore".equals(command))export.chooseRestore();
        });
    }
    private void updateResumeBook(){
        DeskSession previous=DeskSession.load(options);
        resumeBook=null;
        if(previous.tabs.isEmpty())return;
        var books=new HashMap<String,Book>();
        for(Book b:collection)if(!b.trashed())books.put(b.id,b);
        var current=previous.retain(books.keySet());
        if(!current.tabs.equals(previous.tabs))current.save(options,options.getBoolean(DeskSession.AT_DESK,false));
        resumeBook=books.get(current.focus);
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);}
    private final Runnable reloadFiled=()->{if(!isFinishing()&&!isDestroyed())load();};
    private final SharedPreferences.OnSharedPreferenceChangeListener filingChanged=(prefs,key)->{
        grid.removeCallbacks(reloadFiled);grid.postDelayed(reloadFiled,250);
    };
    @Override protected void onResume(){
        super.onResume();
        if(FishTheme.dark(this)!=dark){recreate();return;}
        getSharedPreferences(JmFiling.PREF,0).registerOnSharedPreferenceChangeListener(filingChanged);
        JmFiling.recover(this);
        if(loaded)load();
    }
    @Override protected void onPause(){
        getSharedPreferences(JmFiling.PREF,0).unregisterOnSharedPreferenceChangeListener(filingChanged);
        grid.removeCallbacks(reloadFiled);super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putString("folder",folder);out.putString("kind",kind);out.putString("area",area);super.onSaveInstanceState(out);
    }
    private void layout(){
        int cols=listMode?1:Math.max(2,Math.min(8,(int)(Math.max(dp(289),grid.getWidth()-dp(36))/dp(145))));
        if(!(grid.getLayoutManager() instanceof GridLayoutManager gm)||gm.getSpanCount()!=cols){
            grid.setLayoutManager(new GridLayoutManager(this,cols));grid.setItemViewCacheSize(15);
        }
    }
    private void build(){
        renderSide();renderTop();renderTabs();renderSelection();
    }
    private void renderSide(){
        side.removeAllViews();side.setVisibility(compact()||collapse?View.GONE:View.VISIBLE);
        fillSidebar(side);
    }
    private void fillSidebar(LinearLayout p){
        pad(p,12,15,12,12);p.setBackgroundColor(rail);
        var brand=pad(row(),6,0);var whale=new ImageView(this);
        whale.setImageResource(R.drawable.ic_deepseek_whale);whale.setColorFilter(blue);
        brand.addView(whale,dp(31),dp(31));gap(brand,9);flex(brand,text("大肥鱼笔记",17,ink,true));
        tool(brand,"panel-left-close","收起侧栏",this::toggleSide).tint(muted);p.addView(brand,-1,dp(48));gap(p,17);
        var primary=col();
        String[] names={"所有文档","最近使用","我的收藏","标签"},icons={"library","clock-3","star","tags"};
        for(int i=0;i<names.length;i++){
            String title=names[i];var shortcut=item(icons[i],title,area.equals(title)&&folder.isEmpty(),()->{
                if(title.equals("标签")){closeDrawer();chooseTag();}else navigate(title,"");
            });if(i==0)drag.target(shortcut,"");primary.addView(shortcut);gap(primary,4);
        }
        primary.addView(item("message-circle","AI 伴读",false,()->{closeDrawer();openChat();}));
        p.addView(primary);gap(p,12);line(p);gap(p,9);
        var fhead=pad(row(),8,0,0,0);flex(fhead,text("文件夹",12,muted,true));tool(fhead,"folder-plus","新建文件夹",()->newFolder("")).tint(muted);p.addView(fhead);
        var folders=col();var sorted=new ArrayList<>(folderNames);sorted.sort(String.CASE_INSENSITIVE_ORDER);
        for(String name:sorted){
            if(!Shelf.under(folder,Shelf.parent(name)))continue;
            var entry=item("folder",Shelf.basename(name),name.equals(folder),()->navigate("所有文档",name));
            drag.target(entry,name);
            entry.setOnLongClickListener(v->{folderActions(name);return true;});
            entry.setPadding(dp(10+Math.min(4,name.split("/").length-1)*13),dp(2),dp(6),dp(2));folders.addView(entry);
        }
        if(sorted.isEmpty())folders.addView(pad(sub("新建文件夹整理资料"),10,12));
        ScrollView foldersScroll=scroll(folders);if(p==side)drag.railList(foldersScroll);
        flex(p,foldersScroll);gap(p,10);line(p);gap(p,8);
        p.addView(item("download","本地下载",false,()->{
            closeDrawer();
            JmActivity.openDownloads(this);
        }));
        p.addView(item("trash-2","回收站",area.equals("回收站"),()->navigate("回收站","")));
        p.addView(item("settings","设置",false,()->{closeDrawer();startActivity(new Intent(this,NotebookSettings.class));}));
    }
    private void closeDrawer(){if(shade!=null){screen.removeView(shade);shade=null;}}
    private void toggleSide(){
        if(shade!=null){closeDrawer();return;}
        if(compact()){
            shade=new FrameLayout(this);shade.setBackgroundColor(0x35000000);shade.setOnClickListener(v->closeDrawer());
            var p=col();p.setClickable(true);fillSidebar(p);shade.addView(p,new FrameLayout.LayoutParams(dp(244),-1,Gravity.START));
            screen.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        }else{collapse=!collapse;options.edit().putBoolean("collapse",collapse).apply();renderSide();renderTop();}
    }
    private void navigate(String target,String path){
        closeDrawer();hideKeyboard();area=target;folder=path;kind="全部";query="";showSearch=false;picking=false;selected.clear();build();refresh(true);
    }
    private void chooseTag(){
        TreeSet<String> tags=new TreeSet<>();for(Book b:collection)if(!b.trashed())for(String t:b.tags().split("[\\s,，]+"))if(!t.isEmpty())tags.add(t);
        if(tags.isEmpty()){info("点文档旁的更多操作添加标签");return;}
        var m=menu("标签");for(String t:tags)m.option("tag",t,()->navigate("# "+t,""));m.show();
    }
    private void openChat(){startActivity(new Intent(this,HomeActivity.class));}
    private void renderTop(){
        nav.removeAllViews();pad(nav,compact()?9:20,10);if(compact()||collapse)tool(nav,"panel-left","打开侧栏",this::toggleSide);
        if(showSearch){
            var box=pad(row(),9,1);box.setBackground(bg(soft,15));box.addView(icon("search","搜索",muted,20,null),dp(33),dp(42));
            search=editor("搜索所有文件名、标签与文件夹",query);search.setBackgroundColor(Color.TRANSPARENT);pad(search,4,5);flex(box,search);
            tool(box,"x","清空",()->search.setText("")).tint(muted);flex(nav,box);
            changed(search,s->{query=s.trim();refresh(true);});
            gap(nav,12);nav.addView(button("取消",false,()->{hideKeyboard();showSearch=false;query="";renderTop();refresh(true);}));
            return;
        }
        if(!folder.isEmpty())drag.target(tool(nav,"chevron-left","上级文件夹",()->navigate("所有文档",Shelf.parent(folder))),Shelf.parent(folder));
        LinearLayout titles=col();
        title=shortText(text(folder.isEmpty()?area:Shelf.basename(folder),compact()?19:22,ink,true));titles.addView(title);
        summary=shortText(sub(""));gap(titles,4);titles.addView(summary);flex(nav,pad(titles,5,0));
        if(picking){nav.addView(button("全选",false,this::allVisible));gap(nav,9);nav.addView(button("完成",true,()->setPicking(false)));return;}
        if(resumeBook!=null&&sw()>=780&&!area.equals("回收站")){
            Book book=resumeBook;
            var resume=button("继续阅读",false,()->open(book));
            resume.setContentDescription("继续阅读 "+book.title());
            nav.addView(resume);gap(nav,5);
        }
        if((compact()||collapse)&&sw()>=480)tool(nav,"message-circle","AI 伴读",this::openChat).tint(blue);
        tool(nav,"search","全局搜索",()->{showSearch=true;renderTop();showKeyboard(search);});
        if(!compact())tool(nav,"square-check","多选",()->setPicking(true));
        tool(nav,"ellipsis","文档操作",this::more);gap(nav,9);
        if(!area.equals("回收站")){
            var importBtn=pad(row(),13,0);importBtn.setBackground(bg(0xff3768ed,13));
            importBtn.addView(icon("file-up","导入",Color.WHITE,18,null),dp(23),dp(41));gap(importBtn,4);
            importBtn.addView(text("导入",14,Color.WHITE,true));tap(importBtn,()->pick(false));nav.addView(importBtn);gap(nav,9);
            var add=icon("plus","新建笔记",blue,23,this::createMenu).fill(pale);nav.addView(add,dp(41),dp(41));
        }
    }
    private void renderTabs(){
        tabs.removeAllViews();pad(tabs,compact()?10:23,0);
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);
        var filters=row();scroll.addView(filters);
        for(String name:List.of("全部","PDF","笔记","文件夹","其他")){
            boolean current=kind.equals(name);
            var t=pad(text(name,14,current?blue:muted,current),17,8);t.setGravity(Gravity.CENTER);
            if(current)t.setBackground(bg(pale,16));
            tap(t,()->{kind=name;renderTabs();refresh(true);});filters.addView(t,-2,dp(35));gap(filters,4);
        }
        flex(tabs,scroll);gap(tabs,4);
        var order=pad(row(),2,0);
        if(!compact())order.addView(sub(sort==0?"修改时间":sort==1?"阅读时间":sort==2?"名称":"创建时间"));
        order.addView(icon("arrow-up-down","排序",muted,17,null),dp(31),dp(38));tap(order,this::chooseSort);tabs.addView(order);
        tool(tabs,listMode?"layout-grid":"list",listMode?"切换为网格":"切换为列表",()->{
            listMode=!listMode;options.edit().putBoolean("list",listMode).apply();grid.setAdapter(adapter);layout();renderTabs();refresh(true);
        }).tint(muted);
    }
    private void chooseSort(){
        var m=menu("排序");int i=0;for(String s:List.of("最近修改","最近阅读","名称","创建时间")){
            int index=i++;m.option(sort==index?"check":"arrow-up-down",s,()->{sort=index;options.edit().putInt("mixedSort",sort).apply();renderTabs();refresh(true);});
        }m.show();
    }
    private void more(){
        var m=menu("文档操作");
        Book book=resumeBook;
        if(book!=null)m.option("book-open","继续阅读",book.title(),()->open(book));
        m.option("square-check","批量选择",()->setPicking(true))
            .option("folder-plus","新建文件夹",()->newFolder(folder)).option("image-plus","从相册导入",()->pick(true))
            .option("combine","合并选定文档",()->setPicking(true))
            .option("file-archive","备份资料库",()->export.backup(collection))
            .option("archive-restore","从备份恢复",()->export.chooseRestore());
        if(!folder.isEmpty())m.option("folder","当前文件夹设置",()->folderActions(folder));
        m.option("settings","设置",()->startActivity(new Intent(this,NotebookSettings.class))).show();
    }
    private void createMenu(){
        menu("新建").option("notebook-pen","新建笔记",()->newBook(false)).option("expand","无界笔记",()->newBook(true))
            .option("folder-plus","文件夹",()->newFolder(folder)).divider()
            .option("file-up","导入文档",()->pick(false)).option("image-plus","从相册导入",()->pick(true))
            .option("camera","拍照建笔记",this::camera).show();
    }
    private void newBook(boolean infinite){
        var box=pad(col(),23,20);box.addView(heading(infinite?"新建无界笔记":"新建笔记"));gap(box,16);
        EditText name=editor("笔记名称","");box.addView(name);gap(box,20);
        box.addView(sub("纸张"));gap(box,10);var types=row();box.addView(types);
        String[] ids={"blank","lined","grid","dots","cornell"},labels={"空白","横线","方格","点阵","康奈尔"};
        int[] selected={0},paper={-1};boolean[] horizontal={false};
        var swatches=row();Runnable[] choose=new Runnable[1];choose[0]=()->{
            types.removeAllViews();for(int i=0;i<ids.length;i++){
                int idx=i;var cell=pad(col(),4,5);cell.setGravity(Gravity.CENTER);
                var sample=new View(this){
                    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);
                        PaperPaint.pattern(canvas,getWidth(),getHeight(),ids[idx],paper[0],dp(9));}
                };
                sample.setBackground(panel(white,4));cell.addView(sample,dp(46),dp(63));gap(cell,6);cell.addView(text(labels[i],11,selected[0]==idx?blue:muted,false));
                if(idx==selected[0])cell.setBackground(bg(pale,12));
                tap(cell,()->{selected[0]=idx;choose[0].run();});flex(types,cell);
            }
            swatches.removeAllViews();
            for(int color:new int[]{-1,0xfffff8e3,0xffeef5fe,0xffe9f8ee,0xff272c34}){
                var v=icon("check","纸张颜色",paper[0]==color?blue:Color.TRANSPARENT,18,()->{paper[0]=color;choose[0].run();});
                v.setBackground(panel(color,18));swatches.addView(v,dp(35),dp(35));gap(swatches,12);
            }
        };
        choose[0].run();gap(box,18);box.addView(swatches);
        gap(box,19);var landscape=new androidx.appcompat.widget.SwitchCompat(this);landscape.setText("横向纸张");landscape.setTextColor(ink);landscape.setOnCheckedChangeListener((s,v)->horizontal[0]=v);box.addView(landscape);
        AlertDialog d=new AlertDialog.Builder(this).setView(box).setNegativeButton("取消",null).setPositiveButton("创建",(dialog,id)->{
            String title=name.getText().toString();work(()->Shelf.blank(this,title,folder,ids[selected[0]],paper[0],horizontal[0],infinite),this::open);
        }).create();showDialog(d,466);
    }
    private void newFolder(String base){
        closeDrawer();ask("新建文件夹","文件夹名称","",name->guarded(()->{Shelf.addFolder(this,Shelf.join(base,Shelf.validFolder(name)));load();}));
    }
    private void toggleFolderStar(String path){
        guarded(()->{Shelf.starFolder(this,path,!starredFolders.contains(path));load();});
    }
    private void folderActions(String path){
        closeDrawer();menu(Shelf.basename(path))
            .option("star",starredFolders.contains(path)?"取消收藏":"收藏文件夹",()->toggleFolderStar(path))
            .option("square-pen","重命名",()->ask("重命名文件夹","文件夹名称",Shelf.basename(path),v->guarded(()->{
                String dest=Shelf.join(Shelf.parent(path),Shelf.validFolder(v));if(path.equals(dest))return;
                Shelf.renameFolder(this,path,dest);if(Shelf.under(folder,path))folder=dest+folder.substring(path.length());load();
            }))).option("folder-input","移动到…",()->pickFolder(to->guarded(()->{
                Shelf.renameFolder(this,path,Shelf.join(to,Shelf.basename(path)));folder="";load();
            }))).option("folder-plus","添加子文件夹",()->newFolder(path))
            .option("trash-2","移到回收站",()->confirm("移入回收站？","文件夹内的文档均可从回收站恢复。","移入",()->guarded(()->{
                long time=System.currentTimeMillis();for(Book b:collection)if(Shelf.under(b.folder(),path))b.set("trash",time).save();
                updateResumeBook();
                var names=Shelf.folders(this);names.removeIf(f->Shelf.under(f,path));Shelf.storeFolders(this,names);navigate("所有文档","");load();
            }))).show();
    }
    private void pick(boolean images){
        Intent i=new Intent(images?Intent.ACTION_PICK:Intent.ACTION_OPEN_DOCUMENT);
        if(images)i.setDataAndType(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*");
        else i.setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(i,images?11:10);}catch(Exception e){if(images)pick(false);else info("系统未提供文件选择器");}
    }
    private void camera(){
        try{File f=new File(getCacheDir(),"shared/photo.jpg");f.getParentFile().mkdirs();
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".files",f);
            Intent i=new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("照片",uri));startActivityForResult(i,12);
        }catch(Exception e){info("相机不可用，可从相册导入");}
    }
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);if(res!=RESULT_OK)return;
        if(export.result(req,data))return;
        try{
            if(req==12){File f=new File(getCacheDir(),"shared/photo.jpg");if(f.isFile()&&f.length()>0)
                work(()->PortableBook.fromPhoto(this,f,folder),this::open);return;}
            if((req==10||req==11)&&data!=null){
                var uris=IntakeFormats.uris(data);var i=ReadingBridge.toNotes(uris,data.getType()==null?"*/*":data.getType());
                i.putExtra("folder",folder).putExtra("library",true);startActivityForResult(i,13);
            }
        }catch(Exception e){info(Shelf.error(e));}
    }
    private void open(Book b){
        if(b.trashed()){bookActions(b);return;}
        if(SystemClock.elapsedRealtime()-lastOpened<380)return;lastOpened=SystemClock.elapsedRealtime();
        startActivity(DeskActivity.read(this,b.id));
    }
    private void refresh(boolean top){
        if(grid==null)return;
        visible.clear();boolean trash=area.equals("回收站");String key=query.toLowerCase(Locale.ROOT);
        if((area.equals("所有文档")||area.equals("我的收藏")||!key.isEmpty())&&(kind.equals("全部")||kind.equals("文件夹"))&&!trash&&!picking){
            ArrayList<String> folders=new ArrayList<>(folderNames);folders.sort(String.CASE_INSENSITIVE_ORDER);
            for(String path:folders){
                boolean show=!key.isEmpty()?path.toLowerCase(Locale.ROOT).contains(key)
                    :area.equals("我的收藏")?starredFolders.contains(path):Shelf.parent(path).equals(folder);
                if(show)visible.add(path);
            }
        }
        List<Book> docs=new ArrayList<>();
        for(Book b:collection){
            if(trash!=b.trashed())continue;
            if(!key.isEmpty()){
                if(!(b.title()+" "+b.tags()+" "+b.folder()).toLowerCase(Locale.ROOT).contains(key))continue;
            }else if(!trash){
                if(area.equals("所有文档")&&!folder.equals(b.folder()))continue;
                if(area.equals("我的收藏")&&!b.star())continue;
                if(area.equals("最近使用")&&b.data.optLong("opened")<=0)continue;
                if(area.startsWith("# ")&&!Arrays.asList(b.tags().split("[\\s,，]+")).contains(area.substring(2)))continue;
            }
            if(kind.equals("文件夹"))continue;
            if(kind.equals("其他")?(b.kind().equals("PDF")||b.kind().equals("笔记")):!kind.equals("全部")&&!b.kind().equals(kind))continue;
            docs.add(b);
        }
        int mode=trash?LibraryOrder.TRASH:area.equals("最近使用")?LibraryOrder.READ:sort;
        order=new LibraryOrder();
        for(Book b:collection)order.add(b.id,b.title(),b.folder(),b.data.optLong("opened"),b.data.optLong("modified"),b.data.optLong("created"),b.data.optLong("trash"));
        visible.addAll(docs);
        visible.sort((a,b)->LibraryOrder.compare(entry(a),entry(b),mode));
        if(summary!=null){
            String count=visible.size()+" 项"+(folder.isEmpty()?"":"   /   "+folder);
            if(area.equals("所有文档")&&folder.isEmpty()&&key.isEmpty()&&kind.equals("全部")){
                int total=0;for(Book item:collection)if(!item.trashed())total++;
                count=(visible.size()-docs.size())+" 个文件夹   ·   共 "+total+" 份文档";
            }
            summary.setText(picking?"已选 "+selected.size()+" 份":count);
        }
        none.setVisibility(visible.isEmpty()?View.VISIBLE:View.GONE);
        none.setText(!loaded?"正在整理资料库…":trash?"回收站为空":!key.isEmpty()?"未找到匹配的文档或标签":"这里还没有文档");
        adapter.notifyDataSetChanged();if(top)grid.scrollToPosition(0);
    }
    private LibraryOrder.Entry entry(Object item){
        return item instanceof Book b?order.document(b.id):order.folder((String)item);
    }
    private void dropped(Book book,String to){
        String original=book.folder(),oldName=book.title();
        work(()->Shelf.relocate(this,book.id,original,to,oldName),moved->{
            if(moved==null)return;
            load();
            dismissUndo();
            var bar=pad(row(),17,3,6,3);
            bar.setBackground(bg(dark?0xff35445d:0xff25334a,16));bar.setElevation(dp(6));bar.setClickable(true);
            var label=shortText(text("已移至"+(to.isEmpty()?"根目录":"「"+Shelf.basename(to)+"」"),14,Color.WHITE,false));
            flex(bar,label);
            var reverse=text("撤销",15,0xffbad3ff,true);
            reverse.setGravity(Gravity.CENTER);bar.addView(reverse,dp(68),dp(46));
            tap(reverse,()->{
                dismissUndo();
                work(()->Shelf.relocate(this,book.id,to,original,oldName),back->load());
            });
            var lp=new FrameLayout.LayoutParams(Math.min(screen.getWidth()-dp(32),dp(336)),-2,Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
            lp.bottomMargin=dp(24);undoBar=bar;screen.addView(bar,lp);
            bar.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            int timeout=getSystemService(android.view.accessibility.AccessibilityManager.class).getRecommendedTimeoutMillis(7200,
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT|android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
            screen.postDelayed(clearUndo,timeout);
        });
    }
    private void dismissUndo(){
        if(undoBar==null)return;
        screen.removeCallbacks(clearUndo);screen.removeView(undoBar);undoBar=null;
    }
    @Override protected void onStop(){if(drag!=null)drag.finish();dismissUndo();super.onStop();}
    private void setPicking(boolean flag){
        picking=flag;selected.clear();showSearch=false;hideKeyboard();renderTop();renderSelection();refresh(false);
    }
    private void allVisible(){
        int count=0;for(Object item:visible)if(item instanceof Book)count++;
        if(selected.size()==count)selected.clear();else for(Object item:visible)if(item instanceof Book b)selected.add(b.id);
        renderSelection();refresh(false);
    }
    private void select(Book b){
        if(!picking){picking=true;renderTop();}
        if(!selected.add(b.id))selected.remove(b.id);renderSelection();refresh(false);
    }
    private List<Book> selection(){
        var result=new ArrayList<Book>();for(Book b:collection)if(selected.contains(b.id))result.add(b);
        if(result.isEmpty())info("请先选择文档");return result;
    }
    private void renderSelection(){
        footer.removeAllViews();footer.setVisibility(picking?View.VISIBLE:View.GONE);if(!picking)return;
        pad(footer,15,10);footer.setGravity(Gravity.CENTER);footer.setBackgroundColor(rail);
        if(area.equals("回收站")){footer.addView(button("恢复",true,()->batchTrash(selection(),false)));return;}
        footer.addView(button("移动",false,()->move(selection())));gap(footer,8);
        footer.addView(button("标签",false,()->tags(selection())));gap(footer,8);
        footer.addView(button("导出",false,()->export.choose(selection())));gap(footer,8);
        if(!compact()){footer.addView(button("合并",false,()->merge(selection())));gap(footer,8);}
        tool(footer,"trash-2","移到回收站",()->batchTrash(selection(),true)).tint(danger);
    }
    private void merge(List<Book> books){
        if(books.size()<2){info("至少选择两份文档");return;}
        ask("创建合并后的文档","合并后名称","合并笔记",s->{info("正在合并，原件保留");work(()->PortableBook.merge(this,books,s,folder),b->{setPicking(false);open(b);});});
    }
    private void tags(List<Book> docs){
        if(docs.isEmpty())return;
        ask("文档标签","用空格分开多个标签",docs.size()==1?docs.get(0).tags():"",s->guarded(()->{
            for(Book b:docs)b.set("tags",s).touch();setPicking(false);load();
        }));
    }
    private void batchTrash(List<Book> docs,boolean remove){
        if(docs.isEmpty())return;
        Runnable act=()->guarded(()->{
            long now=remove?System.currentTimeMillis():0;
            for(Book b:docs)b.set("trash",now).save();
            if(remove)updateResumeBook();
            setPicking(false);load();info((remove?"已移入回收站 ":"已恢复 ")+docs.size()+" 份");
        });
        if(remove)confirm("移到回收站？","可随时恢复这 "+docs.size()+" 份文档和关联笔迹，原始文件不变。","移入",act);else act.run();
    }
    private void pickFolder(java.util.function.Consumer<String> task){
        var m=menu("选择文件夹").option("library","根目录",()->task.accept(""));
        for(String p:folderNames)m.option("folder",p,()->task.accept(p));m.show();
    }
    private void move(List<Book> docs){
        if(docs.isEmpty())return;pickFolder(to->guarded(()->{
            for(Book b:docs)if(!b.folder().equals(to))b.set("title",Shelf.unique(this,b.title(),to)).set("folder",to).touch();
            setPicking(false);load();
        }));
    }
    private void star(Book b){guarded(()->{b.set("favorite",!b.star()).save();refresh(false);});}
    private void bookActions(Book b){
        if(b.trashed()){menu(b.title()).option("archive-restore","恢复文档",()->batchTrash(List.of(b),false)).show();return;}
        menu(b.title()).option("book-open","打开阅读",()->open(b)).option("star",b.star()?"取消收藏":"收藏",()->star(b))
            .option("square-pen","重命名",()->ask("文档名称","名称",b.title(),s->guarded(()->{
                String name=Book.safeTitle(s);if(name.isEmpty()||name.equals(b.title()))return;
                b.set("title",Shelf.unique(this,name,b.folder())).touch();refresh(false);
            }))).option("tags","编辑标签",()->tags(List.of(b))).option("folder-input","移动到…",()->move(List.of(b)))
            .option("copy","创建副本",()->work(()->PortableBook.duplicate(this,b),copy->{info("已创建副本");load();}))
            .option("share-2","导出或分享",()->export.choose(List.of(b)))
            .option("book-copy","在 Notein 中打开副本",()->export.toNotein(b))
            .divider().option("trash-2","移到回收站",()->batchTrash(List.of(b),true)).show();
    }
    private void preview(Book b,ImageView image){
        String key=b.id+"-"+b.cover().lastModified();image.setTag(key);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap hit=covers.get(key);if(hit!=null){image.setImageBitmap(hit);return;}
        image.setImageDrawable(null);
        Shelf.PREVIEWS.execute(()->{
            Bitmap bmp=BitmapFactory.decodeFile(b.cover().getAbsolutePath());
            if(bmp==null){bmp=Bitmap.createBitmap(160,216,Bitmap.Config.ARGB_8888);var canvas=new Canvas(bmp);PaperPaint.pattern(canvas,160,216,"lined",0xfffdfdfa,15);}
            Bitmap result=bmp;covers.put(key,result);
            image.post(()->{if(key.equals(image.getTag()))image.setImageBitmap(result);});
        });
    }
    private final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout box;final FrameLayout cover;
        final ImageView img;final TextView name,date;
        final Symbol menu,star,check;
        Holder(boolean list){
            super(list?row():col());
            box=(LinearLayout)itemView;pad(box,list?11:10,8,10,list?8:15);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));box.setGravity(list?Gravity.CENTER_VERTICAL:Gravity.TOP);
            cover=new FrameLayout(LibraryActivity.this);
            img=new ImageView(LibraryActivity.this);img.setAdjustViewBounds(true);img.setBackgroundColor(Color.WHITE);
            img.setElevation(dp(1.3f));img.setClipToOutline(true);img.setBackground(bg(Color.WHITE,5));
            cover.addView(img,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
            star=icon("star","收藏",muted,16,null);check=icon("check","选中",Color.WHITE,16,null);
            check.setBackground(bg(0xff3768ed,15));cover.addView(check,new FrameLayout.LayoutParams(dp(28),dp(28),Gravity.TOP|Gravity.END));
            if(list){box.addView(cover,dp(49),dp(60));gap(box,15);}
            else{box.addView(cover,-1,dp(149));gap(box,10);}
            name=text("",14,ink,true);name.setMaxLines(list?1:2);name.setEllipsize(TextUtils.TruncateAt.END);
            date=shortText(sub(""));var labels=col();labels.addView(name);gap(labels,5);labels.addView(date);
            menu=icon("ellipsis","更多",muted,18,null);
            if(list){flex(box,labels);box.addView(star,dp(39),dp(42));box.addView(menu,dp(40),dp(42));}
            else{
                cover.addView(star,new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.TOP|Gravity.START));
                var caption=row();caption.setGravity(Gravity.TOP);flex(caption,labels);
                caption.addView(menu,dp(28),dp(28));box.addView(caption);
            }
        }
        void bind(Object value){
            boolean dir=value instanceof String;String path=dir?(String)value:"";Book b=dir?null:(Book)value;
            boolean chosen=!dir&&selected.contains(b.id);
            drag.target(box,dir?path:null);
            drag.bind(box,!dir&&!picking&&!b.trashed()?b:null);
            box.setBackground(bg(chosen?pale:Color.TRANSPARENT,12));
            check.setVisibility(chosen?View.VISIBLE:View.GONE);
            boolean favorite=dir?starredFolders.contains(path):b.star();
            star.setVisibility(!picking&&(listMode||favorite)?View.VISIBLE:View.GONE);
            star.solid(favorite).tint(favorite?0xfff3a632:muted);star.setBackground(bg(white,14));
            star.setContentDescription(favorite?"取消收藏":dir?"收藏文件夹":"收藏文档");
            name.setText(dir?Shelf.basename(path):b.title());
            if(dir){
                int count=order.folder(path).count;
                String parent=Shelf.parent(path);
                boolean showParent=(!query.isEmpty()||area.equals("我的收藏"))&&!parent.isEmpty();
                date.setText(count+" 份文档"+(showParent?"  ·  "+parent:""));img.setTag(null);img.setImageDrawable(new FolderArt(path.hashCode(),dark));
                tap(star,()->toggleFolderStar(path));
                img.setBackgroundColor(Color.TRANSPARENT);img.setElevation(0);
            }else{
                img.setBackground(bg(Color.WHITE,5));img.setElevation(dp(1.4f));
                long time=entry(b).time(b.trashed()?LibraryOrder.TRASH:area.equals("最近使用")?LibraryOrder.READ:sort);
                String stamp=new java.text.SimpleDateFormat("yy/MM/dd",Locale.CHINA).format(new Date(time>0?time:b.data.optLong("modified")));
                date.setText(stamp+"  ·  "+b.count()+" 页"+(listMode&&!b.folder().isEmpty()?"   /   "+b.folder():""));
                preview(b,img);tap(star,()->star(b));
            }
            box.setContentDescription(name.getText()+"，"+date.getText());
            tap(box,()->{if(dir)navigate("所有文档",path);else if(picking)select(b);else if(!drag.suppress(b))open(b);});
            if(dir)box.setOnLongClickListener(v->{folderActions(path);return true;});
            else if(picking||b.trashed())box.setOnLongClickListener(v->{select(b);return true;});
            tap(menu,()->{if(dir)folderActions(path);else if(picking)select(b);else bookActions(b);});
            menu.setContentDescription("更多操作 "+name.getText());
        }
    }
    private final class Adapter extends RecyclerView.Adapter<Holder>{
        @Override public int getItemCount(){return visible.size();}
        @Override public int getItemViewType(int pos){return listMode?1:0;}
        @Override public Holder onCreateViewHolder(ViewGroup p,int mode){return new Holder(mode==1);}
        @Override public void onBindViewHolder(Holder h,int i){h.bind(visible.get(i));}
    }
    static final class FolderArt extends Drawable {
        final int color,shade;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        FolderArt(int value,boolean dark){
            int[] themes={0xff8eaef9,0xff82c7c1,0xffe6b87d,0xffb0a0e5,0xff88b9d9,0xffdf9a9b};
            color=themes[(value&Integer.MAX_VALUE)%themes.length];shade=androidx.core.graphics.ColorUtils.blendARGB(color,0xff2c467b,.22f);
        }
        @Override public void draw(Canvas c){
            Rect box=getBounds();float w=box.width(),h=box.height(),k=Math.min(w/132f,h/120f);
            c.save();c.translate(box.left+(w-128*k)/2,box.top+(h-110*k)/2);c.scale(k,k);
            p.setColor(shade);c.drawRoundRect(2,10,59,38,9,9,p);c.drawRoundRect(2,19,126,107,9,9,p);
            p.setColor(0xffeaf0f8);c.drawRoundRect(9,18,115,84,5,5,p);
            p.setColor(0xffffffff);c.drawRoundRect(15,24,120,97,5,5,p);
            p.setColor(color);c.drawRoundRect(1,31,127,108,10,10,p);
            p.setColor(0x91ffffff);c.drawRoundRect(13,43,46,47,2,2,p);p.setColor(0x47ffffff);c.drawRoundRect(13,52,72,55,2,2,p);
            c.restore();
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    @Override public void onBackPressed(){
        if(shade!=null){closeDrawer();return;}
        if(showSearch){hideKeyboard();showSearch=false;query="";renderTop();refresh(true);return;}
        if(picking){setPicking(false);return;}
        if(!folder.isEmpty()||!area.equals("所有文档")){navigate("所有文档",Shelf.parent(folder));return;}
        super.onBackPressed();
    }
}
