package io.github.dafeiyu.noteask;

import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;

/** Render in memory immediately. A single writer commits each pen-up and its inverse in one transaction. */
final class InkStore implements AutoCloseable {
    private static final ExecutorService WRITER=Executors.newSingleThreadExecutor(r->new Thread(r,"pen-up-journal"));
    static final class Edit {
        final String page;final List<InkMark> before,after;
        Edit(String key,List<InkMark> removed,List<InkMark> inserted){page=key;before=new ArrayList<>(removed);after=new ArrayList<>(inserted);}
        Edit reverse(){return new Edit(page,after,before);}
    }
    final SQLiteDatabase db;
    final Book book;
    final Handler main=new Handler(Looper.getMainLooper());
    final LinkedHashMap<String,List<InkMark>> pages=new LinkedHashMap<>(16,.75f,true);
    final Set<String> loading=new HashSet<>();
    final ArrayDeque<Edit> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    final Map<String,Integer> writing=new HashMap<>();
    final ArrayList<Edit> failed=new ArrayList<>();
    final Consumer<String> error;
    private LayerOrder order=new LayerOrder(null);
    void useLayers(JSONArray layers){
        order=new LayerOrder(layers);
        for(var list:pages.values())order.sort(list);
    }
    Runnable changed=()->{};
    boolean closed;volatile boolean writeError;
    InkStore(Book b,Consumer<String> message){
        book=b;error=message;
        db=SQLiteDatabase.openOrCreateDatabase(new File(b.dir,"ink.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS marks(page TEXT NOT NULL,id TEXT PRIMARY KEY,data TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS page_idx ON marks(page)");
        db.execSQL("CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT,changed INTEGER,page TEXT,beforeJson TEXT,afterJson TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS revisions(id INTEGER PRIMARY KEY AUTOINCREMENT,stamp INTEGER,info TEXT)");
    }
    static List<InkMark> load(SQLiteDatabase database,String key){
        ArrayList<InkMark> result=new ArrayList<>();
        try(var cursor=database.rawQuery("SELECT data FROM marks WHERE page=? ORDER BY rowid",new String[]{key})){
            while(cursor.moveToNext()){
                try{result.add(InkMark.parse(cursor.getString(0)));}catch(JSONException ex){throw new IllegalStateException("笔迹记录需要修复",ex);}
            }
        }
        return result;
    }
    static List<InkMark> read(Book b,String key){
        File f=new File(b.dir,"ink.db");if(!f.isFile())return new ArrayList<>();
        try(SQLiteDatabase database=SQLiteDatabase.openDatabase(f.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY)){return load(database,key);}
    }
    List<InkMark> get(String key){
        var current=pages.get(key);
        if(current==null&&!closed&&loading.add(key)){
            WRITER.execute(()->{
                try{
                    var loaded=load(db,key);
                    main.post(()->{
                        loading.remove(key);if(closed)return;
                        if(!pages.containsKey(key)){order.sort(loaded);pages.put(key,loaded);}
                        if(pages.size()>14){
                            var it=pages.keySet().iterator();
                            while(it.hasNext()&&pages.size()>12){var candidate=it.next();if(!writing.containsKey(candidate))it.remove();}
                        }
                        changed.run();
                    });
                }catch(RuntimeException e){main.post(()->{if(!closed)error.accept("笔迹加载异常，原件已保留");});}
            });
        }
        return current;
    }
    List<InkMark> require(String key){
        var items=pages.get(key);
        if(items==null){items=load(db,key);order.sort(items);pages.put(key,items);}return items;
    }
    void add(String page,InkMark m){apply(new Edit(page,List.of(),List.of(m)));}
    void replace(String page,List<InkMark> before,List<InkMark> after){apply(new Edit(page,before,after));}
    void apply(Edit edit){
        if(closed||edit.before.isEmpty()&&edit.after.isEmpty())return;
        undo.addLast(edit);while(undo.size()>85)undo.removeFirst();redo.clear();commit(edit);
    }
    void undo(){if(!undo.isEmpty()){Edit e=undo.removeLast();redo.addLast(e);commit(e.reverse());}}
    void redo(){if(!redo.isEmpty()){Edit e=redo.removeLast();undo.addLast(e);commit(e);}}
    private static String packed(List<InkMark> rows){
        StringJoiner part=new StringJoiner(",","[","]");for(InkMark m:rows)part.add(m.encode());return part.toString();
    }
    private static List<InkMark> unpack(String s)throws JSONException{
        JSONArray a=new JSONArray(s);var r=new ArrayList<InkMark>();
        for(int i=0;i<a.length();i++)r.add(InkMark.parse(a.getJSONObject(i).toString()));return r;
    }
    private void commit(Edit edit){
        List<InkMark> current=require(edit.page);Set<String> outgoing=new HashSet<>();
        for(InkMark m:edit.before)outgoing.add(m.id);
        for(InkMark m:edit.after)outgoing.add(m.id);
        current.removeIf(m->outgoing.contains(m.id));current.addAll(edit.after);
        order.sort(current);
        writing.merge(edit.page,1,Integer::sum);book.set("modified",System.currentTimeMillis());
        WRITER.execute(()->write(edit));changed.run();
    }
    private void write(Edit e){
        try{
            db.beginTransaction();
            try{
                for(InkMark m:e.before)db.execSQL("DELETE FROM marks WHERE id=? AND page=?",new Object[]{m.id,e.page});
                for(InkMark m:e.after)db.execSQL("INSERT OR REPLACE INTO marks(page,id,data) VALUES(?,?,?)",new Object[]{e.page,m.id,m.encode()});
                db.execSQL("INSERT INTO history(changed,page,beforeJson,afterJson) VALUES(?,?,?,?)",
                    new Object[]{System.currentTimeMillis(),e.page,packed(e.before),packed(e.after)});
                db.execSQL("DELETE FROM history WHERE id <= (SELECT max(id)-350 FROM history)");
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }catch(Exception ex){
            writeError=true;
            main.post(()->{failed.add(e);if(!closed)error.accept("笔迹未能写入，请检查剩余空间后再退出");});
        }finally{
            main.post(()->{Integer n=writing.get(e.page);if(n!=null&&n>1)writing.put(e.page,n-1);else writing.remove(e.page);});
        }
    }
    static void barrier()throws Exception{WRITER.submit(()->{}).get(25,TimeUnit.SECONDS);}
    static void addDirect(SQLiteDatabase db,String page,InkMark mark){
        db.execSQL("INSERT OR REPLACE INTO marks(page,id,data) VALUES(?,?,?)",new Object[]{page,mark.id,mark.encode()});
    }
    void revertRecent(String page,Consumer<Boolean> done){
        WRITER.execute(()->{
            try(var row=db.rawQuery("SELECT beforeJson,afterJson FROM history WHERE page=? ORDER BY id DESC LIMIT 1",new String[]{page})){
                if(row.moveToFirst()){
                    Edit reverse=new Edit(page,unpack(row.getString(1)),unpack(row.getString(0)));
                    main.post(()->{if(!closed){apply(reverse);done.accept(true);}});return;
                }
            }catch(Exception ignored){}
            main.post(()->done.accept(false));
        });
    }
    @Override public void close(){
        if(closed)return;closed=true;changed=()->{};pages.clear();undo.clear();redo.clear();
        WRITER.execute(db::close);
    }
}
