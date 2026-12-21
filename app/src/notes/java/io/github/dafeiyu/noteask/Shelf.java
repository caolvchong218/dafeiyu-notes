package io.github.dafeiyu.noteask;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/** Private originals and page metadata. Only folders with a committed book.json are visible. */
final class Shelf {
    static final ExecutorService IO=Executors.newSingleThreadExecutor(r->new Thread(r,"book-shelf"));
    static final ExecutorService PREVIEWS=Executors.newFixedThreadPool(2,r->new Thread(r,"book-thumbnails"));
    static final long MAX=1536L*1024*1024;
    static final String[] TYPES={"application/pdf","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-powerpoint","application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.ms-excel","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","application/epub+zip",
        "text/plain","text/csv","text/markdown","image/*","application/octet-stream","application/zip","application/vnd.dafeiyu.whalenote"};
    private static final Map<String,Book> index=new LinkedHashMap<>();
    static File root(Context c){return new File(c.getFilesDir(),"books");}
    static synchronized List<Book> scan(Context c){
        File dir=root(c);if(!dir.isDirectory())dir.mkdirs();
        File[] entries=dir.listFiles();
        if(entries==null)return new ArrayList<>(index.values());
        index.clear();
        for(File file:entries)if(file.isDirectory()&&Book.validId(file.getName())){
            try{Book b=Book.read(file);index.put(b.id,b);}catch(Exception ignored){}
        }
        return new ArrayList<>(index.values());
    }
    static synchronized List<Book> all(Context c){
        if(index.isEmpty())scan(c);return new ArrayList<>(index.values());
    }
    static synchronized void remember(Book book){index.put(book.id,book);}
    // A late save from another window must not undo a library move, rename or trash operation.
    static synchronized void saveReaderMetadata(Book book,JSONObject meta)throws IOException{
        File dest=new File(book.dir,"book.json");
        synchronized(Book.fileLock(dest)){
            JSONObject current=Book.json(dest);
            for(String key:List.of("folder","title","favorite","trash","tags")){
                if(current.has(key))Book.put(meta,key,current.opt(key));else meta.remove(key);
            }
            for(String key:List.of("opened","modified"))
                Book.put(meta,key,Math.max(meta.optLong(key),current.optLong(key)));
            Book.write(dest,meta);
        }
    }
    static File foldersFile(Context c){return new File(c.getFilesDir(),"folders.json");}
    static boolean under(String value,String parent){return parent.isEmpty()||value.equals(parent)||value.startsWith(parent+"/");}
    static String parent(String folder){int p=folder.lastIndexOf('/');return p<0?"":folder.substring(0,p);}
    static String basename(String folder){return folder.substring(folder.lastIndexOf('/')+1);}
    static String join(String base,String name){return base.isEmpty()?name:base+"/"+name;}
    static String validFolder(String name){
        String s=Book.safeTitle(name);if(s.isEmpty()||s.contains(".."))throw new IllegalArgumentException("请输入文件夹名");return s;
    }
    static synchronized FolderIndex folderInfo(Context c){
        var details=new FolderIndex();
        try{
            var f=foldersFile(c);
            if(f.isFile()){
                String raw=new String(Book.readBytes(f),java.nio.charset.StandardCharsets.UTF_8);
                details=FolderIndex.read(raw);
            }
        }catch(Exception ignored){}
        for(Book b:index.values()){
            if(b.trashed())continue;
            String path=b.folder();while(!path.isEmpty()){details.names.add(path);path=parent(path);}
        }
        return details;
    }
    static synchronized LinkedHashSet<String> folders(Context c){return folderInfo(c).names;}
    static synchronized void saveFolderInfo(Context c,FolderIndex info)throws IOException{
        try{Book.write(foldersFile(c),info.encode());}
        catch(JSONException e){throw new IOException("无法保存文件夹信息",e);}
    }
    static synchronized void storeFolders(Context c,Collection<String> folders)throws IOException{
        FolderIndex info=folderInfo(c);info.names.clear();info.names.addAll(folders);saveFolderInfo(c,info);
    }
    static synchronized void starFolder(Context c,String path,boolean value)throws IOException{
        FolderIndex info=folderInfo(c);
        if(!info.names.contains(path))throw new IOException("文件夹已移动");
        if(value)info.stars.add(path);else info.stars.remove(path);
        saveFolderInfo(c,info);
    }
    static void addFolder(Context c,String name)throws IOException{
        var folders=folders(c);if(!folders.add(name))throw new IOException("已有同名文件夹");storeFolders(c,folders);
    }
    static synchronized void renameFolder(Context c,String path,String to)throws IOException{
        if(path.isEmpty()||to.isEmpty()||under(to,path))throw new IOException("不能移入自己的子目录");
        var info=folderInfo(c);if(info.names.contains(to))throw new IOException("已有同名文件夹");
        var edited=info.remap(path,to);
        for(Book b:all(c))if(under(b.folder(),path))b.set("folder",to+b.folder().substring(path.length())).save();
        saveFolderInfo(c,edited);
    }
    static synchronized Book relocate(Context c,String id,String from,String to,String suggestedName)throws IOException{
        if(from.equals(to))return null;
        Book live=Book.open(c,id);
        if(live.trashed()||!live.folder().equals(from))throw new IOException("这份文档已移动，请重新选择");
        var folders=folderInfo(c);
        if(!to.isEmpty()&&!folders.names.contains(to))throw new IOException("没有找到目标文件夹");
        // Imported folders can initially exist only via a book path. Preserve one even when moving its last file.
        if(!from.isEmpty())saveFolderInfo(c,folders);
        String name=unique(c,suggestedName,to);
        live.set("title",name).set("folder",to).save();
        remember(live);
        return live;
    }
    static synchronized String unique(Context c,String title,String folder){
        Set<String> existing=new HashSet<>();for(Book b:all(c))if(!b.trashed()&&b.folder().equals(folder))existing.add(b.title().toLowerCase(Locale.ROOT));
        String prefix=Book.safeTitle(title);if(prefix.isEmpty())prefix="新笔记";
        String name=prefix;int i=1;
        while(existing.contains(name.toLowerCase(Locale.ROOT)))name=prefix+" ("+(++i)+")";
        return name;
    }
    static File folder(Context c)throws IOException{
        File f=new File(root(c),Book.uuid());if(!f.mkdirs())throw new IOException("无法新建笔记，请检查存储空间");return f;
    }
    static Book blank(Context c,String title,String parent,String template,int color,boolean horizontal,boolean infinite)throws Exception{
        File dir=folder(c);var b=Book.create(dir,unique(c,title,parent),"笔记",parent);
        var pg=Book.paper(template,horizontal?1754:1240,horizontal?1240:1754);pg.put("color",color);
        b.set("layout",infinite?"infinite":"fixed");b.savePages(Book.structure(new JSONArray().put(pg)));remember(b);return b;
    }
    static String description(Uri uri,Context c){
        String name=null;
        try(Cursor cur=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cur!=null&&cur.moveToFirst())name=cur.getString(0);
        }catch(Exception ignored){}
        if(name==null||name.trim().isEmpty())name=uri.getLastPathSegment();
        if(name==null)name="文档";
        if(!name.contains("."))try{
            String ext=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(c.getContentResolver().getType(uri));
            if(ext!=null)name+="."+ext;
        }catch(Exception ignored){}
        return Book.safeTitle(name);
    }
    static String extension(String raw){int k=raw.lastIndexOf('.');return k<0?"":raw.substring(k+1).toLowerCase(Locale.ROOT);}
    static final class Result{
        final Book book;final boolean duplicate;
        Result(Book b,boolean d){book=b;duplicate=d;}
    }
    static Result receive(Context c,Uri uri,String where,Consumer<String> progress)throws Exception{
        return receive(c,uri,where,progress,null);
    }
    static Result receive(Context c,Uri uri,String where,Consumer<String> progress,String verifiedJmId)throws Exception{
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)throw new IOException("未获得读取权限，请从文件管理或分享中重新选择");
        String authority=uri.getAuthority().substring(uri.getAuthority().lastIndexOf('@')+1);
        if(authority.startsWith(c.getPackageName()+"."))throw new IOException("这份文件已经在资料库中，可使用复制功能");
        String name=verifiedJmId==null?description(uri,c):"JM"+verifiedJmId+".pdf",ext=extension(name);
        if(!ext.matches("pdf|doc|docx|ppt|pptx|xls|xlsx|txt|md|markdown|csv|json|html|htm|epub|caj|png|jpg|jpeg|gif|webp|bmp|heic|heif|whale|in"))
            throw new IOException("暂时无法识别这种格式，请保留原件或转为 PDF");
        return stage(c,dir->receiveInto(c,uri,where,progress,name,ext,dir));
    }
    interface StagedImport { Result run(File dir)throws Exception; }
    // A failed transfer or conversion never publishes a partial shelf item.
    static Result stage(Context c,StagedImport job)throws Exception{
        File incoming=new File(c.getCacheDir(),"incoming");
        if(!incoming.isDirectory()&&!incoming.mkdirs()&&!incoming.isDirectory())throw new IOException("无法创建收件目录");
        File dir=new File(incoming,Book.uuid());
        if(!dir.mkdir())throw new IOException("无法暂存文件，请检查存储空间");
        try{return job.run(dir);}
        finally{
            // Only this unique, uncommitted cache directory belongs to this transfer.
            File[] files=dir.listFiles();
            if(files!=null)for(File f:files)if(f.isFile())f.delete();
            if(dir.isDirectory())dir.delete();
        }
    }
    private static Result receiveInto(Context c,Uri uri,String where,Consumer<String> progress,
                                      String name,String ext,File dir)throws Exception{
        File tmp=new File(dir,"receive.part");
        boolean archive=ext.equals("whale");
        long limit=RestoreIndex.readLimit(archive,dir.getUsableSpace(),MAX);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream stream=c.getContentResolver().openInputStream(uri);OutputStream out=new DigestOutputStream(new FileOutputStream(tmp),sha)){
            if(stream==null)throw new IOException("文件尚未下载完成");
            byte[] bytes=new byte[131072];long done=0;int n;
            while((n=stream.read(bytes))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(done+n>limit)throw new IOException(archive?"剩余空间不足以暂存并恢复备份":"单份文件超过 1.5 GiB");
                out.write(bytes,0,n);done+=n;
                if((done%(16L*1024*1024))<n)progress.accept("正在接收 "+(done>>20)+" MB");
            }
            if(done==0)throw new IOException("文件为空，请先下载文件");
        }
        String hash=ImportDraft.hex(sha.digest());
        String requested=JmIdentity.number(name);
        for(Book b:all(c))if(!b.trashed()){
            String stored=b.data.optString("jmId","");
            if(stored.isEmpty()&&!requested.isEmpty())stored=JmIdentity.number(b.data.optString("filename",""));
            if(JmIdentity.same(requested,stored,hash.equals(b.hash())||hash.equals(b.data.optString("archiveSha"))))
                return new Result(b,true);
        }
        if(archive)return PortableBook.receive(c,tmp,where,hash);
        if(ext.equals("in"))return new Result(PortableBook.notein(c,tmp,where,hash),false);
        File pdf=new File(dir,"source.pdf");
        byte[] header=new byte[8];try(InputStream in=new FileInputStream(tmp)){int n=in.read(header);if(n<1)throw new IOException("文件为空");}
        boolean realPdf=new String(header,java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF-");
        if((ext.equals("pdf")||ext.equals("caj"))&&!realPdf)throw new IOException("当前只支持以 PDF 为内核的文档，请先转换为 PDF");
        File original=realPdf?pdf:new File(dir,"original."+ext);
        if(!tmp.renameTo(original))throw new IOException("保存失败，请检查存储空间");
        if(!realPdf){
            progress.accept("正在建立可批注页面");
            if(ext.matches("(?i)png|jpg|jpeg|gif|webp|bmp|heic|heif")){
                File converted=InboxFiles.imagePdf(original);
                if(!converted.renameTo(pdf))throw new IOException("未能保存图片页");
            }else OfficePages.render(original,pdf,ext);
        }
        return commitDocument(c,dir,where,name,original,hash,realPdf,progress);
    }
    static Result commitDocument(Context c,File dir,String where,String name,File original,String hash,
                                 boolean readOutline,Consumer<String> progress)throws Exception{
        File pdf=new File(dir,"source.pdf");
        String requested=JmIdentity.number(name);
        String kind=original.equals(pdf)?"PDF":extension(name).toUpperCase(Locale.ROOT);
        Book b=Book.create(dir,unique(c,Book.nameOf(name),where),kind,where);
        b.set("sha",hash).set("original",original.getName()).set("filename",name);
        if(!requested.isEmpty())b.set("jmId",requested);
        progress.accept("正在整理页面");JSONObject content=pdfStructure(pdf,b.cover());
        if(readOutline)PdfWords.outline(pdf,content);
        b.savePages(content);
        File parent=root(c),dest=new File(parent,b.id);
        if(!parent.isDirectory()&&!parent.mkdirs()&&!parent.isDirectory())throw new IOException("无法创建笔记目录");
        // Both paths are on the same app-private volume. A single rename commits the book.
        if(dest.exists()||!dir.renameTo(dest))throw new IOException("无法完成保存，请检查存储空间");
        var committed=Book.read(dest);remember(committed);return new Result(committed,false);
    }
    static JSONObject pdfStructure(File pdf,File cover)throws Exception{
        JSONArray pages=new JSONArray();
        try(ParcelFileDescriptor pfd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer reader=new PdfRenderer(pfd)){
            int count=reader.getPageCount();if(count<1||count>50000)throw new IOException("PDF 页数异常");
            for(int i=0;i<count;i++){
                try(PdfRenderer.Page p=reader.openPage(i)){
                    int w=p.getWidth(),h=p.getHeight();float ratio=1754f/Math.max(w,h);
                    var page=Book.paper("blank",w*ratio,h*ratio);page.put("source",i);pages.put(page);
                    if(i==0)cover(p,cover);
                }
            }
        }catch(SecurityException e){throw new IOException("PDF 受密码保护，请选择已解锁的副本");}
        return Book.structure(pages);
    }
    private static void cover(PdfRenderer.Page p,File file)throws Exception{
        float sc=320f/Math.max(p.getWidth(),p.getHeight());
        Bitmap bmp=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*sc)),Math.max(1,Math.round(p.getHeight()*sc)),Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.WHITE);p.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        try(OutputStream out=new FileOutputStream(file)){bmp.compress(Bitmap.CompressFormat.JPEG,91,out);}finally{bmp.recycle();}
    }
    static String error(Exception e){
        String s=e.getMessage();
        if(s!=null&&s.matches("[\\p{IsHan}A-Za-z0-9 ，。·「」/]{1,74}")&&s.matches(".*[\\p{IsHan}].*"))return s;
        if(e instanceof SecurityException)return "文件授权已失效，请重新选择";
        return "文件暂时无法读取，请确认已下载完成且格式正确";
    }
}
