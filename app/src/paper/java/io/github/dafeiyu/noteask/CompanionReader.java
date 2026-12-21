package io.github.dafeiyu.noteask;

import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Keeps one active, explicitly matched Notein original ready for local selection lookup. */
final class CompanionReader {
    private static final ExecutorService BUILD=Executors.newSingleThreadExecutor(r->new Thread(r,"notein-original"));
    private static final Object lock=new Object();
    private static String active="";
    private static long updated;
    private static CompletableFuture<ReadIndex> prepared;
    private static boolean eligible(Session s){
        if(ProfileIntake.user()!=0||!HomeThreads.visible(s.documentTitle)||HomeThreads.standalone(s.documentTitle))return false;
        var cfg=new Config(s.context).p;
        return cfg.getBoolean("autoDocument",true)&&!DocumentCatalog.hidden(s.context,s.documentTitle)
            &&s.documentTitle.equals(cfg.getString("noteinTitle",""));
    }
    static void warm(Session s){if(eligible(s))prepare(s);}
    static void release(){
        synchronized(lock){
            var task=prepared;active="";updated=0;prepared=null;
            if(task!=null)task.thenAccept(index->{if(index!=null)index.close();});
        }
    }
    private static CompletableFuture<ReadIndex> prepare(Session s){
        synchronized(lock){
            long now=android.os.SystemClock.elapsedRealtime();
            if(prepared!=null&&active.equals(s.documentTitle)&&now-updated<120000)return prepared;
            release();active=s.documentTitle;updated=now;
            String name=active;Context app=s.context.getApplicationContext();
            prepared=CompletableFuture.supplyAsync(()->{
                try{return open(app,name);}
                catch(Exception|OutOfMemoryError ex){return null;}
            },BUILD);
            return prepared;
        }
    }
    private static File local(Context app,CurrentDocument.Candidate candidate)throws Exception{
        if(candidate.local!=null)return candidate.local;
        // The file URI is a short-lived capability. Cache under a content fingerprint, not the ticket.
        String code=candidate.digest.isEmpty()?DocumentThreads.key(candidate.uri+":"+candidate.size+":"+candidate.modified):candidate.digest;
        File cache=new File(app.getCacheDir(),"linked_pdf");
        if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException();
        File out=new File(cache,code+".pdf");
        if(candidate.modified>0&&candidate.size>0&&out.isFile()&&out.length()==candidate.size)return out;
        if(candidate.size>1536L*1024*1024||candidate.size>cache.getUsableSpace()-96L*1024*1024)throw new IOException();
        var file=new android.util.AtomicFile(out);
        try(var in=app.getContentResolver().openInputStream(candidate.uri)){
            if(in==null)throw new IOException();
            FileOutputStream dst=file.startWrite();long count=0;
            try{
                byte[] bytes=new byte[131072];int n;
                var digest=java.security.MessageDigest.getInstance("SHA-256");
                while((n=in.read(bytes))!=-1){
                    count+=n;if(count>1536L*1024*1024)throw new IOException();
                    dst.write(bytes,0,n);if(!candidate.digest.isEmpty())digest.update(bytes,0,n);
                }
                if(count==0||candidate.size>0&&candidate.size!=count)throw new IOException();
                if(!candidate.digest.isEmpty()){
                    var actual=new StringBuilder();
                    for(byte b:digest.digest())actual.append(String.format(Locale.ROOT,"%02x",b&255));
                    if(!candidate.digest.contentEquals(actual))throw new IOException("原件校验失败");
                }
                file.finishWrite(dst);
            }catch(Exception e){file.failWrite(dst);throw e;}
        }
        // Only evict obsolete copies from this dedicated cache, never the user's original or manual attachments.
        File[] local=cache.listFiles(f->f.isFile()&&f.getName().endsWith(".pdf"));
        if(local!=null){
            Arrays.sort(local,Comparator.comparingLong(File::lastModified).reversed());long bytes=0;
            for(int i=0;i<local.length;i++){
                File f=local[i];bytes+=f.length();
                if(!f.equals(out)&&(i>=4||bytes>480L*1024*1024)&&System.currentTimeMillis()-f.lastModified()>3600000)f.delete();
            }
        }
        return out;
    }
    private static ReadIndex open(Context app,String title)throws Exception{
        PDFBoxResourceLoader.init(app);
        var candidate=CurrentDocument.find(app,title);File f=local(app,candidate);
        int count;
        try(var input=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);var pdf=new PdfRenderer(input)){count=pdf.getPageCount();}
        if(count<1||count>90000)return null;
        String[] ids=new String[count];int[] source=new int[count];var pages=new JSONArray();
        for(int i=0;i<count;i++){source[i]=i;ids[i]="p"+i;pages.put(new JSONObject().put("id",ids[i]));}
        var structure=new JSONObject().put("pages",pages).put("outline",new JSONArray());
        PdfWords.outline(f,structure);
        var index=new ReadIndex(app,title,f,f.getName(),source,ids,structure.getJSONArray("outline"));
        index.warm(1,false);return index;
    }
    static ReadingPlan.Factory factory(Session s,String selection){
        if(!eligible(s))return null;
        for(Attachment a:s.attachments)if(CurrentDocument.expectedName(s.documentTitle).equals(a.name))return null;
        var task=prepare(s);
        String text=selection.replaceAll("【选文 [0-9]+】|\\[第[0-9]+页\\]","").trim();
        return ()->{
            ReadIndex index;
            try{index=task.get(3200,TimeUnit.MILLISECONDS);}catch(TimeoutException|ExecutionException e){return null;}
            if(index==null||index.closing)return null;
            int current=1;
            if(!text.isEmpty()){
                var token=ReadingPlan.cut(text,90).replace("…","");
                var hits=index.search(token,3,1,index.count(),1,true);
                if(!hits.isEmpty())current=hits.get(0);
            }
            if(index.closing)return null;
            return index.source(current,"auto",null);
        };
    }
}
