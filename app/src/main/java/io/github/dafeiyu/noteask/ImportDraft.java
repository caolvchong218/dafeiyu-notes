package io.github.dafeiyu.noteask;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.security.*;
import java.util.*;
import org.json.JSONObject;

/** Reading a temporary grant and preparing a batch always precede leaving the sender. */
final class ImportDraft {
    static final class Entry {
        final File source,document;
        final String hash;
        final boolean repeat;
        Entry(File f, File pdf, String digest, boolean again){source=f;document=pdf;hash=digest;repeat=again;}
    }
    final ArrayList<Entry> items=new ArrayList<>();
    final ArrayList<String> errors=new ArrayList<>();
    final HashSet<String> hashes=new HashSet<>();
    int skipped;
    boolean toNotes;
    File last;
    void collect(Context c,List<Uri> uris,java.util.function.IntConsumer progress){
        int index=0;
        for(Uri u:uris){
            progress.accept(++index);
            try{
                String name=IntakeFormats.name(c,u);
                try(InputStream stream=IntakeFormats.open(c,u)){read(c,name,stream);}
            }catch(Exception e){errors.add("第 "+index+" 份 · "+IntakeFormats.error(e));}
        }
    }
    static String numbered(String name,int n){
        int i=name.lastIndexOf('.');return name.substring(0,i)+" ("+n+")"+name.substring(i);
    }
    static long copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] buf=new byte[65536];int count;long size=0;
        while((count=in.read(buf))!=-1){
            size+=count;
            if(size>limit)throw new IOException("单份文件最多 200 MiB");
            if(count!=0)out.write(buf,0,count);
        }
        if(size==0)throw new IOException("文件为空，请在 QQ 下载完成后再打开");
        return size;
    }
    static String hex(byte[] digest){
        StringBuilder s=new StringBuilder();for(byte b:digest)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    void read(Context c,String name,InputStream stream)throws Exception{
        name=IntakeFormats.safeName(name,null);
        File file;String hash;
        synchronized(ImportDraft.class){
            File stage=new File(c.getCacheDir(),"incoming.part");
            var sha=MessageDigest.getInstance("SHA-256");
            try(OutputStream out=new DigestOutputStream(new FileOutputStream(stage),sha)){
                copy(stream,out,InboxFiles.MAX_BYTES);
            }
            hash=hex(sha.digest());
            var jobs=ManualInboxStore.jobs(c);
            Set<String> taken=new HashSet<>();
            File prior=null;
            for(int i=jobs.length()-1;i>=0;i--){
                JSONObject row=jobs.optJSONObject(i);if(row==null)continue;
                if(hash.equals(row.optString("hash"))){
                    File earlier=stored(c,row);if(prior==null&&earlier!=null)prior=earlier;
                }else taken.add(row.optString("name").toLowerCase(Locale.ROOT));
            }
            if(!hashes.add(hash)||!toNotes&&ManualInboxStore.wasHanded(c,hash)){
                skipped++;if(prior!=null)last=prior;
                // Only transient bytes from this invocation. No extra persistent copy on duplicates.
                try(OutputStream ignored=new FileOutputStream(stage)){ignored.flush();}
                return;
            }
            if(toNotes&&prior!=null){
                try(OutputStream ignored=new FileOutputStream(stage)){ignored.flush();}
                last=prior;items.add(new Entry(prior,prior,hash,false));return;
            }
            String original=name;int n=1;while(taken.contains(name.toLowerCase(Locale.ROOT)))name=numbered(original,++n);
            File folder=new File(c.getFilesDir(),"inbox/"+UUID.randomUUID());
            if(!folder.mkdirs())throw new IOException("无法创建文件夹，请检查存储空间");
            file=new File(folder,name);
            if(!stage.renameTo(file))throw new IOException("无法保存文件，请检查存储空间");
            ManualInboxStore.record(c,file,hash,toNotes?"to_notes":"ready");last=file;
        }
        prepare(c,file,hash,false);
    }
    static File stored(Context c,JSONObject row)throws IOException{
        File file=new File(row.optString("path","")).getCanonicalFile();
        File base=new File(c.getFilesDir(),"inbox").getCanonicalFile();
        return file.isFile()&&file.getParentFile()!=null&&base.equals(file.getParentFile().getParentFile())
            &&file.getName().equals(row.optString("name"))?file:null;
    }
    void prepare(Context c,File file,String hash,boolean force)throws Exception{
        last=file;
        if(toNotes){items.add(new Entry(file,file,hash,force));return;}
        try{
            File prepared=InboxFiles.prepared(file);
            if(!prepared.isFile()||prepared.length()==0||prepared.length()>InboxFiles.MAX_BYTES)
                throw new IOException("文件或转换结果为空或过大");
            items.add(new Entry(file,prepared,hash,force));
        }catch(Exception e){ManualInboxStore.record(c,file,hash,"failed");throw e;}
    }
    String summary(){
        StringJoiner s=new StringJoiner("，");
        if(!items.isEmpty())s.add("待导入 "+items.size()+" 份");
        if(skipped!=0)s.add("跳过 "+skipped+" 份重复文件");
        if(!errors.isEmpty())s.add(errors.size()+" 份未完成\n"+String.join("\n",errors.subList(0,Math.min(3,errors.size()))));
        return s.toString();
    }
}
