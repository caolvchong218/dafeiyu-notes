package io.github.dafeiyu.noteask;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Portable bundles use validated JSON and relative media IDs. Imported databases are never executed. */
final class PortableBook {
    static final String version="WhaleNotes/1";
    static String hash(File f)throws Exception{
        try(InputStream in=new BufferedInputStream(new FileInputStream(f))){
            MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] data=new byte[131072];int n;
            while((n=in.read(data))!=-1)md.update(data,0,n);return ImportDraft.hex(md.digest());
        }
    }
    static long transfer(InputStream in,OutputStream out,long max)throws IOException{
        byte[] data=new byte[131072];long size=0;int n;
        while((n=in.read(data))!=-1){if((size+=n)>max)throw new IOException("文档超过可用空间");out.write(data,0,n);}return size;
    }
    static void copy(File from,File to)throws IOException{
        if(!from.isFile())return;to.getParentFile().mkdirs();Files.copy(from.toPath(),to.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    static Book fromPhoto(Context c,File f,String folder)throws Exception{
        String digest=hash(f);
        for(Book known:Shelf.all(c))if(!known.trashed()&&digest.equals(known.hash()))return known;
        var b=Book.create(Shelf.folder(c),Shelf.unique(c,"照片",folder),"JPG",folder);
        File raw=new File(b.dir,"original.jpg");copy(f,raw);File made=InboxFiles.imagePdf(raw);
        if(!made.renameTo(b.pdf()))throw new IOException("照片转换失败");
        b.set("sha",digest).set("original","original.jpg").set("filename","照片.jpg");
        b.savePages(Shelf.pdfStructure(b.pdf(),b.cover()));Shelf.remember(b);return b;
    }
    static void entry(ZipOutputStream out,String name,String s)throws IOException{
        out.putNextEntry(new ZipEntry(name));out.write(s.getBytes(StandardCharsets.UTF_8));out.closeEntry();
    }
    static void entry(ZipOutputStream out,String name,File f)throws IOException{
        if(!f.isFile())return;out.putNextEntry(new ZipEntry(name));
        try(InputStream in=new BufferedInputStream(new FileInputStream(f))){transfer(in,out,Long.MAX_VALUE);}out.closeEntry();
    }
    static void write(ZipOutputStream out,Book b,String prefix)throws Exception{
        entry(out,prefix+"version",version);entry(out,prefix+"book.json",b.data.toString());
        entry(out,prefix+"pages.json",b.pages().toString());
        entry(out,prefix+"source.pdf",b.pdf());entry(out,prefix+"cover.jpg",b.cover());
        if(!b.original().equals(b.pdf()))entry(out,prefix+b.original().getName(),b.original());
        File[] files=new File(b.dir,"media").listFiles();if(files!=null)for(File file:files)
            if(file.isFile()&&media(file.getName()))entry(out,prefix+"media/"+file.getName(),file);
        File f=new File(b.dir,"ink.db");if(!f.isFile())return;
        out.putNextEntry(new ZipEntry(prefix+"marks.ndjson"));
        try(var db=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READONLY);
            var r=db.rawQuery("SELECT page,data FROM marks ORDER BY rowid",null)){
            while(r.moveToNext()){
                out.write((JSONObject.quote(r.getString(0))+"\t"+r.getString(1)+"\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        out.closeEntry();
    }
    static void archive(Context c,List<Book> books,OutputStream dest,boolean library)throws Exception{
        InkStore.barrier();
        try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(dest,131072))){
            out.setLevel(1);
            if(library||books.size()>1){
                entry(out,"library",version);entry(out,"folders.json",Shelf.folderInfo(c).encode().toString());
                for(Book book:books)write(out,book,"books/"+book.id+"/");
            }else write(out,books.get(0),"");
        }
    }
    static boolean media(String name){return name.matches("[a-zA-Z0-9-]{1,76}\\.[a-zA-Z0-9]{1,8}");}
    static String read(ZipFile zip,String name,int max)throws Exception{
        ZipEntry e=zip.getEntry(name);if(e==null)throw new IOException("备份文件不完整");
        return new String(OfficePages.limited(zip.getInputStream(e),max),StandardCharsets.UTF_8);
    }
    static void extract(ZipFile z,ZipEntry e,File target,long max)throws Exception{
        target.getParentFile().mkdirs();
        try(InputStream in=z.getInputStream(e);OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){
            transfer(in,out,max);
        }
    }
    static boolean goodFolder(String path){
        if(path.isEmpty())return true;if(path.length()>1400)return false;
        for(String p:path.split("/"))if(p.isEmpty()||!p.equals(Book.safeTitle(p)))return false;return true;
    }
    private static Book restoreOne(ZipFile z,String prefix,String parent,String hash,Map<String,String> remap,
                                   File dir,RestoreIndex index)throws Exception{
        if(!version.equals(read(z,prefix+"version",64)))throw new IOException("该笔记包版本无法识别");
        JSONObject meta=new JSONObject(read(z,prefix+"book.json",1048576));
        JSONObject structure=new JSONObject(read(z,prefix+"pages.json",24<<20));
        JSONArray pages=structure.getJSONArray("pages");Set<String> pageIds=new HashSet<>();
        if(pages.length()<1||pages.length()>50000)throw new IOException("备份页数异常");
        for(int i=0;i<pages.length();i++){
            var p=new Book.Page(pages.getJSONObject(i));
            if(!Book.validId(p.id)||!pageIds.add(p.id)||!Float.isFinite(p.width)||!Float.isFinite(p.height)||p.width>1e7f||p.height>1e7f)throw new IOException("备份页面异常");
        }
        if(structure.optJSONArray("layers")==null||structure.getJSONArray("layers").length()==0)
            structure.put("layers",new JSONArray().put(Book.layer("default","书写层")));
        if(parent==null){parent=meta.optString("folder");if(!goodFolder(parent))parent="";}
        if(!Book.validId(meta.optString("id"))||!dir.mkdirs())throw new IOException("无法创建恢复副本");
        String title=Book.safeTitle(meta.optString("title","恢复的笔记"));
        var b=Book.create(dir,index.reserve(parent,title.isEmpty()?"恢复的笔记":title),meta.optString("kind","笔记"),parent);
        for(String key:new String[]{"favorite","tags","created","opened","current","layout","original","filename","source",
                "zoom","scroll","layer","horizontal","lockZoom","margin","offset","cross"})if(meta.has(key))b.set(key,meta.get(key));
        b.set("sha",meta.optString("sha")).set("archiveSha",hash).set("restoredFrom",meta.getString("id"));
        long budget=3L<<30;
        Enumeration<? extends ZipEntry> files=z.entries();
        while(files.hasMoreElements()){
            var e=files.nextElement();String name=e.getName();if(!name.startsWith(prefix))continue;
            String local=name.substring(prefix.length());File dest;
            if(local.equals("source.pdf")||local.equals("cover.jpg")||local.matches("original\\.[a-zA-Z0-9]{1,12}"))dest=new File(dir,local);
            else if(local.startsWith("media/")&&media(local.substring(6)))dest=b.asset(local.substring(6));else continue;
            extract(z,e,dest,budget);budget-=dest.length();
        }
        var marks=z.getEntry(prefix+"marks.ndjson");
        if(marks!=null){
            if(marks.getSize()<0||marks.getSize()>(512L<<20))throw new IOException("备份笔迹过大");
            try(var ink=new InkStore(b,x->{});var input=new BufferedReader(new InputStreamReader(z.getInputStream(marks),StandardCharsets.UTF_8))){
                String row;ink.db.beginTransaction();
                try{
                    while((row=input.readLine())!=null){
                        int cut=row.indexOf('\t');if(cut<0||cut>90||row.length()>20000000)throw new IOException("笔迹记录损坏");
                        String page=new JSONArray("["+row.substring(0,cut)+"]").getString(0);
                        var m=InkMark.parse(row.substring(cut+1));
                        if(!m.asset.isEmpty()&&!media(m.asset))throw new IOException("媒体编号异常");
                        m.link=RestoreIndex.rewrite(m.link,remap);
                        if(!Book.validId(page))throw new IOException("笔迹页码异常");
                        InkStore.addDirect(ink.db,page,m);
                    }ink.db.setTransactionSuccessful();
                }finally{ink.db.endTransaction();}
            }
        }
        if(b.original().isFile()){
            String actual=hash(b.original());
            if(!b.hash().isEmpty()&&!b.hash().equalsIgnoreCase(actual))throw new IOException("备份中的原件校验失败");
            b.set("sha",actual);
        }else if(!b.hash().isEmpty()||!b.data.optString("original").isEmpty())throw new IOException("备份缺少文档原件");
        // Saving an edited document touches its revision. Recovering an old snapshot must not.
        Book.write(new File(dir,"pages.json"),structure);
        b.set("count",pages.length()).set("modified",meta.optLong("modified")).save();
        return b;
    }
    /** Called by the book importer. The per-book action deliberately creates a new, independent book. */
    static Book restore(Context c,File archive,String dest,String hash)throws Exception{
        return receive(c,archive,dest,hash).book;
    }
    static Shelf.Result receive(Context c,File archive,String dest,String hash)throws Exception{
        try(var z=new ZipFile(archive)){
            var result=unpack(c,z,dest,hash);
            if(!result.added.isEmpty())return new Shelf.Result(result.added.get(result.added.size()-1),false);
            if(result.existing!=null)return new Shelf.Result(result.existing,true);
            throw new IOException("备份中没有可恢复的笔记");
        }
    }
    static ArrayList<Book> restoreLibrary(Context c,ZipFile z)throws Exception{
        if(z.getEntry("library")==null)throw new IOException("不是大肥鱼笔记资料库");
        return unpack(c,z,null,"").added;
    }
    private static final class Batch {
        final ArrayList<Book> added=new ArrayList<>();
        Book existing;
    }

    private static Batch unpack(Context c,ZipFile z,String dest,String hash)throws Exception{
        if(z.size()>200000)throw new IOException("备份文件条目过多");
        boolean many=z.getEntry("library")!=null;
        if(many&&!version.equals(read(z,"library",64)))throw new IOException("不是大肥鱼笔记备份");
        var result=new Batch();
        var known=new RestoreIndex();
        Map<String,Book> live=new HashMap<>();
        for(Book b:Shelf.scan(c)){known.include(b.data);live.put(b.id,b);}
        Map<String,String> targets=new LinkedHashMap<>();
        List<String> pending=new ArrayList<>();
        FolderIndex folders=null;
        if(many){
            if(z.getEntry("folders.json")!=null){
                folders=Shelf.folderInfo(c);
                folders.merge(FolderIndex.read(read(z,"folders.json",4<<20)),PortableBook::goodFolder);
            }
            Enumeration<? extends ZipEntry> list=z.entries();
            while(list.hasMoreElements()){
                String name=list.nextElement().getName();
                if(!name.matches("books/[0-9a-fA-F-]{32,38}/version"))continue;
                String id=name.split("/")[1];
                if(targets.containsKey(id))throw new IOException("备份中出现重复的文档标识");
                if(!version.equals(read(z,name,64)))throw new IOException("备份中有无法识别的笔记版本");
                var meta=new JSONObject(read(z,"books/"+id+"/book.json",1<<20));
                if(!id.equals(meta.optString("id")))throw new IOException("备份中的文档标识不一致");
                String prior=known.find(meta);
                if(prior!=null){
                    targets.put(id,prior);result.existing=live.get(prior);
                }else{
                    targets.put(id,new File(Shelf.root(c),id).exists()?Book.uuid():id);
                    pending.add(id);
                }
            }
            if(targets.isEmpty())throw new IOException("备份中没有可恢复的笔记");
        }else{
            JSONObject meta=new JSONObject(read(z,"book.json",1<<20));
            String id=meta.optString("id");
            if(!Book.validId(id))throw new IOException("文档标识无效");
            targets.put(id,Book.uuid());
            pending.add(id);
        }
        if(pending.isEmpty()){
            if(folders!=null)Shelf.saveFolderInfo(c,folders);
            return result;
        }

        // Stage the complete batch in a fresh private directory. A corrupt last
        // book must not leave the first books visible or replace any local edits.
        File stage=new File(c.getCacheDir(),"restore-"+Book.uuid());
        if(!stage.mkdir())throw new IOException("暂时无法创建恢复目录");
        List<File> published=new ArrayList<>();
        try{
            for(String id:pending){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                File dir=new File(stage,targets.get(id));
                restoreOne(z,many?"books/"+id+"/":"",many?null:dest,many?"":hash,targets,dir,known);
            }
            InkStore.barrier();
            for(String id:pending){
                File ready=new File(stage,targets.get(id));
                File target=new File(Shelf.root(c),ready.getName());
                if(target.exists())throw new IOException("书架内容已变化，请重试");
                Files.move(ready.toPath(),target.toPath());
                published.add(target);
                result.added.add(Book.read(target));
            }
            if(folders!=null)Shelf.saveFolderInfo(c,folders);
            for(Book b:result.added)Shelf.remember(b);
            return result;
        }catch(Exception problem){
            // Only roll back folders that this invocation moved out of stage.
            for(File f:published){
                try{Files.move(f.toPath(),new File(stage,f.getName()).toPath());}
                catch(IOException rollback){problem.addSuppressed(rollback);}
            }
            Shelf.scan(c);
            throw problem;
        }finally{
            try{InkStore.barrier();}finally{discardStage(stage);}
        }
    }
    private static void discardStage(File stage){
        // The archive itself and the live library are outside this private temporary tree.
        File[] children=stage.listFiles();
        if(children!=null)for(File child:children){
            if(child.isDirectory()&&!Files.isSymbolicLink(child.toPath()))discardStage(child);
            else child.delete();
        }
        stage.delete();
    }
    static Book notein(Context c,File archive,String parent,String hash)throws Exception{
        try(var z=new ZipFile(archive)){
            JSONObject meta=new JSONObject(read(z,"note_meta.json",1<<20));
            if(meta.optBoolean("lockAdded"))throw new IOException("请先在 Notein 中解锁该笔记");
            Enumeration<? extends ZipEntry> entries=z.entries();ZipEntry pdf=null;
            while(entries.hasMoreElements()){ZipEntry e=entries.nextElement();if(e.getName().startsWith("note_pdf_")){pdf=e;break;}}
            if(pdf==null)throw new IOException("这种原生笔记请用电脑的笔迹迁移工具导入");
            String title=Book.safeTitle(meta.optString("title","导入笔记"));var b=Book.create(Shelf.folder(c),Shelf.unique(c,title,parent),"PDF",parent);
            extract(z,pdf,b.pdf(),2L<<30);b.set("sha",hash(b.pdf())).set("archiveSha",hash).set("source","Notein PDF").set("filename",title+".pdf");
            var structure=Shelf.pdfStructure(b.pdf(),b.cover());PdfWords.outline(b.pdf(),structure);
            b.savePages(structure);Shelf.remember(b);return b;
        }
    }
    static Book duplicate(Context c,Book from)throws Exception{
        InkStore.barrier();
        Book b=Book.create(Shelf.folder(c),Shelf.unique(c,from.title()+" 副本",from.folder()),from.kind(),from.folder());
        for(String key:new String[]{"tags","layout","current","original","filename","sha"})if(from.data.has(key))b.set(key,from.data.get(key));
        copy(from.pdf(),b.pdf());copy(from.cover(),b.cover());if(!from.original().equals(from.pdf()))copy(from.original(),b.original());
        File[] media=new File(from.dir,"media").listFiles();if(media!=null)for(File f:media)if(media(f.getName()))copy(f,b.asset(f.getName()));
        var model=from.pages();
        try(var store=new InkStore(b,s->{})){
            var file=new File(from.dir,"ink.db");
            if(file.isFile())try(var db=SQLiteDatabase.openDatabase(file.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY);
                var r=db.rawQuery("SELECT page,data FROM marks ORDER BY rowid",null)){
                store.db.beginTransaction();
                try{while(r.moveToNext()){var m=InkMark.parse(r.getString(1));
                    if(m.link.startsWith(from.id+"#"))m.link=b.id+m.link.substring(from.id.length());
                    InkStore.addDirect(store.db,r.getString(0),m);
                }store.db.setTransactionSuccessful();}finally{store.db.endTransaction();}
            }
        }
        b.savePages(model);Shelf.remember(b);return b;
    }
    static Book merge(Context c,List<Book> list,String title,String where)throws Exception{
        return combine(c,list,title,where,null);
    }
    static Book combine(Context c,List<Book> list,String title,String where,List<Integer> indices)throws Exception{
        InkStore.barrier();var dest=Book.create(Shelf.folder(c),Shelf.unique(c,title,where),"笔记",where);
        var all=new JSONArray();var model=Book.structure(all);var toc=model.getJSONArray("outline");
        try(var pdf=new PDDocument(MemoryUsageSetting.setupMixed(24L<<20).setTempDir(c.getCacheDir()));var store=new InkStore(dest,m->{})){
            for(Book src:list){
                JSONObject origin=src.pages();JSONArray pages=origin.getJSONArray("pages");
                var targets=new ArrayList<Integer>();if(indices==null){for(int i=0;i<pages.length();i++)targets.add(i);}else targets.addAll(indices);
                var mapping=new HashMap<String,String>();var layerMap=new HashMap<String,String>();
                var sourceLayers=origin.optJSONArray("layers");
                if(sourceLayers!=null)for(int i=0;i<sourceLayers.length();i++){
                    var l=Book.copy(sourceLayers.getJSONObject(i));String key=l.optString("id"),id=Book.uuid();
                    if(key.equals("default")&&l.optBoolean("visible",true)&&!l.optBoolean("locked",false)){layerMap.put(key,"default");continue;}
                    layerMap.put(key,id);l.put("id",id);model.getJSONArray("layers").put(l);
                }
                for(int index:targets)mapping.put(pages.getJSONObject(index).getString("id"),Book.uuid());
                int offset=pdf.getNumberOfPages();Map<Integer,Integer> selected=new HashMap<>();
                if(src.pdf().isFile())try(var original=PdfWords.open(src.pdf())){
                    if(indices==null)new PDFMergerUtility().appendDocument(pdf,original);
                    else{
                        var clone=new com.tom_roush.pdfbox.multipdf.PDFCloneUtility(pdf);
                        for(int index:targets){
                            int n=pages.getJSONObject(index).optInt("source",-1);if(n<0||selected.containsKey(n))continue;
                            var page=original.getPage(n);var dict=new com.tom_roush.pdfbox.cos.COSDictionary(page.getCOSObject());
                            dict.removeItem(com.tom_roush.pdfbox.cos.COSName.PARENT);dict.removeItem(com.tom_roush.pdfbox.cos.COSName.ANNOTS);
                            if(page.getResources()!=null)dict.setItem(com.tom_roush.pdfbox.cos.COSName.RESOURCES,page.getResources());
                            var p=new com.tom_roush.pdfbox.pdmodel.PDPage((com.tom_roush.pdfbox.cos.COSDictionary)clone.cloneForNewDocument(dict));
                            p.setMediaBox(page.getMediaBox());p.setCropBox(page.getCropBox());p.setRotation(page.getRotation());
                            selected.put(n,pdf.getNumberOfPages());pdf.addPage(p);
                        }
                    }
                }
                if(!targets.isEmpty())toc.put(new JSONObject().put("page",mapping.get(pages.getJSONObject(targets.get(0)).getString("id"))).put("label",src.title()).put("depth",0));
                File raw=new File(src.dir,"ink.db");
                try(var db=raw.isFile()?SQLiteDatabase.openDatabase(raw.getPath(),null,SQLiteDatabase.OPEN_READONLY):null){
                    store.db.beginTransaction();
                    try{for(int index:targets){
                        var p=Book.copy(pages.getJSONObject(index));String original=p.getString("id");p.put("id",mapping.get(original));
                        int n=p.optInt("source",-1);if(n>=0)p.put("source",indices==null?offset+n:selected.getOrDefault(n,-1));
                        if(p.has("image")&&media(p.optString("image")))copy(src.asset(p.getString("image")),dest.asset(p.getString("image")));
                        if(db!=null)for(InkMark old:InkStore.load(db,original)){
                            var m=old.copy(true);m.layer=layerMap.getOrDefault(m.layer,"default");
                            if(m.link.startsWith(src.id+"#")){String to=mapping.get(m.link.substring(src.id.length()+1));if(to!=null)m.link=dest.id+"#"+to;}
                            if(media(m.asset))copy(src.asset(m.asset),dest.asset(m.asset));InkStore.addDirect(store.db,p.getString("id"),m);
                        }all.put(p);
                    }store.db.setTransactionSuccessful();}finally{store.db.endTransaction();}
                }
                var ot=origin.optJSONArray("outline");
                if(ot!=null)for(int i=0;i<ot.length();i++){var t=Book.copy(ot.getJSONObject(i));String id=mapping.get(t.optString("page"));
                    if(id!=null)toc.put(t.put("page",id).put("depth",t.optInt("depth")+1));}
            }
            if(pdf.getNumberOfPages()>0){pdf.save(dest.pdf());dest.set("sha",hash(dest.pdf())).set("original","source.pdf");}
        }
        if(all.length()==0)throw new IOException("请选择页面");
        dest.savePages(model);Shelf.remember(dest);PageOutput.cover(dest);return dest;
    }
}
