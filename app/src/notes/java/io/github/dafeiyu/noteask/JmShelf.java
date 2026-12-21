package io.github.dafeiyu.noteask;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.concurrent.ExecutionException;

/** File locally completed PDFs on the same serial worker used by normal library imports. */
final class JmShelf {
    private static final String FOLDER="本子";
    private JmShelf(){}

    // JmFiling calls this from its download/recovery worker, outside the shelf executor.
    static boolean file(Context c,String id){
        return enqueue(c,id,null);
    }

    // Only the authenticated companion handoff in MigratedSource enters this path.
    static boolean fromCompanion(Context app,String id,Uri uri){
        return uri!=null&&enqueue(app,id,uri);
    }

    private static boolean enqueue(Context c,String id,Uri uri){
        if(!JmQueue.valid(id)||JmInbox.SAMPLE.equals(id))return false;
        try{return Shelf.IO.submit(()->fileOnShelf(c,id,uri)).get();}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}
        catch(ExecutionException failed){return false;}
    }

    private static boolean fileOnShelf(Context c,String id,Uri uri)throws Exception{
        File source=uri==null?JmQueue.pdf(c,id):null;
        long size=source==null?0:source.length();
        if(source!=null&&(size<64||size>Shelf.MAX||!Files.isRegularFile(source.toPath(),LinkOption.NOFOLLOW_LINKS)))return false;

        Book atRoot=null;
        boolean trashed=false;
        for(Book item:Shelf.all(c)){
            String known=item.data.optString("jmId","");
            if(known.isEmpty())known=JmIdentity.number(item.data.optString("filename",""));
            if(!id.equals(known))continue;
            // Recheck the latest placement before moving an old root import. Never resurrect
            // a deleted copy or undo a folder the user already chose.
            Book live=Book.open(c,item.id);
            if(live.trashed()){trashed=true;continue;}
            if(!live.folder().isEmpty())return true;
            if(atRoot==null)atRoot=live;
        }
        if(atRoot==null&&trashed)return true;
        String folder=destination(c);
        if(atRoot!=null){
            Shelf.relocate(c,atRoot.id,"",folder,atRoot.title());
            return true;
        }
        if(uri!=null){
            Shelf.receive(c,uri,folder,s->{},id);
            return true;
        }
        Shelf.stage(c,dir->{
            File pdf=new File(dir,"source.pdf");
            // The queue publishes by rename. The original PDF stays immutable and either
            // entry can later be removed without losing the other.
            try{Files.createLink(pdf.toPath(),source.toPath());}
            catch(IOException|UnsupportedOperationException|SecurityException unavailable){
                Files.copy(source.toPath(),pdf.toPath());
            }
            if(pdf.length()!=size)throw new IOException("未能完整保存 PDF");
            // JmPdf produces image-only pages with no outline. Still validate every page
            // and render the cover through the normal private import path.
            return Shelf.commitDocument(c,dir,folder,source.getName(),pdf,InboxFiles.hash(pdf),false,s->{});
        });
        return true;
    }

    private static String destination(Context c)throws IOException{
        synchronized(Shelf.class){
            var info=Shelf.folderInfo(c);
            if(info.names.contains(FOLDER))return FOLDER;
            String nested=null;
            for(String path:info.names)if(FOLDER.equals(Shelf.basename(path))){
                if(nested!=null){nested=null;break;}
                nested=path;
            }
            if(nested!=null)return nested;
            info.names.add(FOLDER);
            Shelf.saveFolderInfo(c,info);
            return FOLDER;
        }
    }
}
