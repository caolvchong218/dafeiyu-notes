package io.github.dafeiyu.noteask;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Stable book/page IDs keep chat, ink and links valid across moves and renames. */
final class Book {
    final File dir;
    final String id;
    JSONObject data;
    private Book(File directory,JSONObject json)throws IOException{
        id=json.optString("id");dir=directory;data=json;
        if(!validId(id)||!dir.getName().equals(id))throw new IOException("文档编号不匹配");
    }
    static String uuid(){return UUID.randomUUID().toString();}
    static boolean validId(String id){return id!=null&&id.matches("[0-9A-Fa-f-]{32,38}");}
    static Book read(File folder)throws IOException{
        return new Book(folder,json(new File(folder,"book.json")));
    }
    static Book open(Context c,String id)throws IOException{
        if(!validId(id))throw new IOException("无效文档");
        return read(new File(Shelf.root(c),id));
    }
    static Book create(File folder,String title,String kind,String path)throws Exception{
        long now=System.currentTimeMillis();
        return new Book(folder,new JSONObject().put("id",folder.getName()).put("title",title)
            .put("kind",kind).put("folder",path).put("modified",now).put("created",now)
            .put("opened",now).put("favorite",false).put("current",0).put("count",1).put("layout","fixed"));
    }
    // AtomicFile.openRead treats an unfinished .new file as an interrupted write.
    // Readers and writers for a given path must share the same lock, even across Book instances.
    private static final Object[] FILE_LOCKS=new Object[64];
    static {for(int i=0;i<FILE_LOCKS.length;i++)FILE_LOCKS[i]=new Object();}
    static Object fileLock(File file){return FILE_LOCKS[file.getAbsolutePath().hashCode()&(FILE_LOCKS.length-1)];}
    static byte[] readBytes(File file)throws IOException{
        synchronized(fileLock(file)){return new AtomicFile(file).readFully();}
    }
    static JSONObject json(File file)throws IOException{
        try{return new JSONObject(new String(readBytes(file),StandardCharsets.UTF_8));}
        catch(JSONException e){throw new IOException("文档索引损坏，请从备份恢复",e);}
    }
    static void write(File dest,JSONObject json)throws IOException{
        byte[] content=json.toString().getBytes(StandardCharsets.UTF_8);
        synchronized(fileLock(dest)){
            var file=new AtomicFile(dest);FileOutputStream stream=file.startWrite();
            try{stream.write(content);file.finishWrite(stream);}
            catch(Exception e){file.failWrite(stream);throw new IOException("保存失败，请检查剩余空间",e);}
            if(!dest.isFile()||dest.length()!=content.length||new File(dest.getPath()+".new").exists())
                throw new IOException("保存未完成，请检查可用空间后重试");
        }
    }
    static JSONObject put(JSONObject obj,String key,Object value){
        try{return obj.put(key,value);}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    static JSONObject copy(JSONObject original){
        try{return new JSONObject(original.toString());}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    static String safeTitle(String value){
        if(value==null)return "";
        String s=value.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]"," ").trim().replaceAll("\\s+"," ");
        if(s.equals(".")||s.equals(".."))return "";
        if(s.codePointCount(0,s.length())>180)s=s.substring(0,s.offsetByCodePoints(0,180));
        return s;
    }
    static String nameOf(String raw){
        String s=safeTitle(raw);int dot=s.lastIndexOf('.');
        return dot>0?s.substring(0,dot).trim():s;
    }
    static String fileName(String raw){
        String s=safeTitle(raw);
        while(s.getBytes(StandardCharsets.UTF_8).length>191)s=s.substring(0,s.offsetByCodePoints(s.length(),-1));
        return s.isEmpty()?"笔记":s;
    }
    String title(){return data.optString("title","未命名笔记");}
    String folder(){return data.optString("folder");}
    String kind(){return data.optString("kind","笔记");}
    String hash(){return data.optString("sha");}
    String tags(){return data.optString("tags");}
    boolean star(){return data.optBoolean("favorite");}
    boolean trashed(){return data.optLong("trash")>0;}
    int count(){return Math.max(1,data.optInt("count",1));}
    int current(){return Math.min(count()-1,Math.max(0,data.optInt("current",0)));}
    File pdf(){return new File(dir,"source.pdf");}
    File original(){
        String filename=data.optString("original","");
        return filename.matches("(?:original|source)\\.[a-zA-Z0-9]{1,12}")?new File(dir,filename):pdf();
    }
    File cover(){return new File(dir,"cover.jpg");}
    File asset(String id){
        if(!id.matches("[a-zA-Z0-9-]{1,76}\\.[a-zA-Z0-9]{1,8}"))throw new IllegalArgumentException("文件路径无效");
        return new File(new File(dir,"media"),id);
    }
    Book set(String key,Object value){put(data,key,value);return this;}
    synchronized void save()throws IOException{write(new File(dir,"book.json"),data);}
    synchronized void touch()throws IOException{
        set("modified",System.currentTimeMillis());save();
    }
    JSONObject pages()throws IOException{return json(new File(dir,"pages.json"));}
    synchronized void savePages(JSONObject pages)throws IOException{
        write(new File(dir,"pages.json"),pages);set("count",pages.optJSONArray("pages").length());touch();
    }
    static JSONObject paper(String type,float w,float h){
        JSONObject p=new JSONObject();
        put(p,"id",uuid());put(p,"template",type);put(p,"width",w);put(p,"height",h);put(p,"color",-1);
        put(p,"source",-1);put(p,"angle",0);return p;
    }
    static JSONObject structure(JSONArray array){
        JSONObject structure=new JSONObject();put(structure,"pages",array);put(structure,"removed",new JSONArray());
        put(structure,"outline",new JSONArray());put(structure,"layers",new JSONArray().put(layer("default","书写层")));
        return structure;
    }
    static JSONObject layer(String id,String title){
        JSONObject o=new JSONObject();put(o,"id",id);put(o,"name",title);
        put(o,"visible",true);put(o,"locked",false);return o;
    }
    static final class Page {
        final JSONObject data;
        final String id;
        int source,angle;
        float width,height;
        Page(JSONObject object){
            data=object;id=data.optString("id");source=data.optInt("source",-1);
            width=(float)Math.max(1,data.optDouble("width",1240));height=(float)Math.max(1,data.optDouble("height",1754));
            angle=((data.optInt("angle",0)/90)%4+4)%4;
        }
        float w(){return angle%2==0?width:height;}
        float h(){return angle%2==0?height:width;}
        boolean bookmark(){return data.optBoolean("bookmark");}
        void rotate(){angle=(angle+1)%4;put(data,"angle",angle*90);}
        android.graphics.Matrix rotation(){
            android.graphics.Matrix m=new android.graphics.Matrix();m.setRotate(90f*angle);
            if(angle==1)m.postTranslate(height,0);else if(angle==2)m.postTranslate(width,height);else if(angle==3)m.postTranslate(0,width);
            return m;
        }
    }
}
