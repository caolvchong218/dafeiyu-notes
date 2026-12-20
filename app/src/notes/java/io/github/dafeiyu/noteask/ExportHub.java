package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.util.function.Consumer;

/** Storage Access Framework for user-selected locations, read-only per-file grants for shares. */
final class ExportHub {
    final WhaleUi ui;
    static final int SAVE=601,RESTORE=602;
    ExportHub(WhaleUi activity){ui=activity;}
    interface Writer {void write(OutputStream out)throws Exception;}
    Writer waiting;
    String name,mime;
    void choose(List<Book> selection){
        if(selection==null||selection.isEmpty()){ui.info("请先选择笔记");return;}
        final List<Book> books=new ArrayList<>(selection);
        if(books.size()>1){
            ui.menu("导出 "+books.size()+" 份笔记")
                .option("files","批量分享 PDF",()->shareMany(books))
                .option("file-archive","保存为多份 PDF 的压缩包",()->save("笔记 PDF.zip","application/zip",out->{
                    try(var zip=new ZipOutputStream(new BufferedOutputStream(out))){
                        int i=0;
                        for(var b:books){
                            zip.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"%03d ",++i)+Book.fileName(b.title())+".pdf"));
                            PageOutput.pdf(ui,b,null,new FilterOutputStream(zip){@Override public void close()throws IOException{flush();}});zip.closeEntry();
                        }
                    }
                })).option("book-copy","可编辑笔记包",()->save("笔记合集.whale","application/octet-stream",out->PortableBook.archive(ui,books,out,true))).show();
            return;
        }
        var b=books.get(0);String stem=Book.fileName(b.title());
        var m=ui.menu("导出与分享")
            .option("file-text","带批注的 PDF",()->sendOrSave(stem+".pdf","application/pdf",out->PageOutput.pdf(ui,b,null,out)))
            .option("files","选择页码导出",()->ui.ask("导出页面","1-3, 5, 8-12",String.valueOf(b.current()+1),s->ui.guarded(()->{
                var pages=PageOutput.range(s,b.count());sendOrSave(stem+" 选页.pdf","application/pdf",out->PageOutput.pdf(ui,b,pages,out));
            }))).option("image","当前页图片",()->{
                int current=b.current();sendOrSave(stem+" 第"+(current+1)+"页.png","image/png",out->{
                    InkStore.barrier();Bitmap bmp=PageOutput.snapshot(b,current,2580);try{bmp.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bmp.recycle();}
                });
            }).option("notebook-pen","可编辑笔记包",()->sendOrSave(stem+".whale","application/octet-stream",out->PortableBook.archive(ui,books,out,false)));
        if(b.original().isFile()){
            String ext=Shelf.extension(b.original().getName());
            m.option("file-down","保留原件格式  ·  "+ext.toUpperCase(Locale.ROOT),()->sendOrSave(stem+"."+ext,IntakeFormats.type(b.original().getName()),out->{
                try(var input=new BufferedInputStream(new FileInputStream(b.original()))){PortableBook.transfer(input,out,Long.MAX_VALUE);}
            }));
        }
        m.divider().option("book-open","在 Notein 中打开副本",()->toNotein(b)).show();
    }
    void backup(List<Book> selection){
        List<Book> items=new ArrayList<>();for(var b:selection)if(!b.trashed())items.add(b);
        if(items.isEmpty()){ui.info("资料库为空");return;}
        String stamp=new java.text.SimpleDateFormat("yyyyMMdd-HHmm",Locale.ROOT).format(new Date());
        save("大肥鱼笔记 "+stamp+".whale","application/octet-stream",out->PortableBook.archive(ui,items,out,true));
    }
    void chooseRestore(){
        try{ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),RESTORE);}
        catch(Exception e){ui.info("无法打开文件选择器");}
    }
    void sendOrSave(String title,String type,Writer writer){
        ui.menu(title).option("folder-down","保存到文件夹",()->save(title,type,writer))
            .option("share-2","分享",()->{ui.info("正在准备分享");ui.work(()->cached(title,writer),file->share(List.of(file),type,false));}).show();
    }
    void save(String title,String type,Writer writer){
        waiting=writer;name=title;mime=type==null?"application/octet-stream":type;
        try{ui.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);}
        catch(Exception e){ui.info("无法选择保存位置");}
    }
    File cached(String title,Writer writer)throws Exception{
        File folder=new File(ui.getCacheDir(),"shared/"+Book.uuid());if(!folder.mkdirs())throw new IOException("临时目录不可用");
        File f=new File(folder,title);try(var out=new BufferedOutputStream(new FileOutputStream(f))){writer.write(out);}return f;
    }
    void toNotein(Book b){
        ui.info("正在准备 PDF 副本");
        ui.work(()->cached(Book.fileName(b.title())+".pdf",out->PageOutput.pdf(ui,b,null,out)),f->share(List.of(f),"application/pdf",true));
    }
    void shareMany(List<Book> books){
        ui.info("正在准备 "+books.size()+" 份 PDF");
        ui.work(()->{var made=new ArrayList<File>();for(Book b:books)made.add(cached(Book.fileName(b.title())+".pdf",out->PageOutput.pdf(ui,b,null,out)));return made;},
            files->share(files,"application/pdf",false));
    }
    void share(List<File> files,String type,boolean notein){
        try{
            ArrayList<Uri> uris=new ArrayList<>();for(File f:files)uris.add(FileProvider.getUriForFile(ui,ui.getPackageName()+".files",f));
            Uri first=uris.get(0);var clip=ClipData.newRawUri("笔记",first);for(int i=1;i<uris.size();i++)clip.addItem(new ClipData.Item(uris.get(i)));
            Intent intent=new Intent().setType(type==null?"application/octet-stream":type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);intent.setClipData(clip);
            if(notein)intent.setAction(Intent.ACTION_VIEW).setDataAndType(first,type).setPackage(NoteinLink.NOTEIN);
            else if(uris.size()==1)intent.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,first);
            else intent.setAction(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
            ui.startActivity(notein?intent:Intent.createChooser(intent,"分享笔记"));
        }catch(Exception e){ui.info(notein?"无法打开 Notein":"未能打开分享菜单");}
    }
    boolean result(int req,Intent data){
        if(req!=SAVE&&req!=RESTORE)return false;
        Uri uri=data==null?null:data.getData();if(uri==null)return true;
        if(req==RESTORE){
            ui.info("正在核对备份");
            ui.work(()->{
                File f=File.createTempFile("recover-",".part",ui.getCacheDir());
                try{
                    try(var in=ui.getContentResolver().openInputStream(uri);var out=new BufferedOutputStream(new FileOutputStream(f))){
                        if(in==null)throw new IOException("未获得文件权限");
                        PortableBook.transfer(in,out,RestoreIndex.readLimit(true,ui.getCacheDir().getUsableSpace(),Shelf.MAX));
                    }
                    try(var z=new ZipFile(f)){
                        if(z.getEntry("library")!=null)return PortableBook.restoreLibrary(ui,z).size();
                    }
                    String hash=PortableBook.hash(f);
                    for(Book b:Shelf.scan(ui))if(!b.trashed()&&hash.equals(b.data.optString("archiveSha")))return 0;
                    PortableBook.restore(ui,f,"",hash);return 1;
                }finally{f.delete();}
            },count->{ui.info(count==0?"资料库已包含这些文档":"恢复 "+count+" 份笔记");ui.recreate();});
        }else{
            final Writer writer=waiting;waiting=null;if(writer==null){ui.info("请重新选择导出内容");return true;}
            ui.info("正在导出");ui.work(()->{
                try(var file=ui.getContentResolver().openOutputStream(uri,"wt")){
                    if(file==null)throw new IOException("无法写入所选文件夹");writer.write(file);
                }return true;
            },ok->ui.info("已保存"));
        }
        return true;
    }
}
