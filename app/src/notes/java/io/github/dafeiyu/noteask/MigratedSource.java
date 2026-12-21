package io.github.dafeiyu.noteask;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Exact Notein original lookup and a limited list of recent reading targets.
 * Neither chat bodies nor editable content, secrets or arbitrary filesystem paths are exposed. */
public final class MigratedSource extends ContentProvider {
    private static final class Lease {
        final Book book;
        final long end=SystemClock.elapsedRealtime()+300000;
        Lease(Book b){book=b;}
    }
    private final Map<String,Lease> leases=new ConcurrentHashMap<>();
    @Override public boolean onCreate(){return true;}
    private Context checked(){
        Context c=getContext();
        if(c!=null&&Binder.getCallingUid()==android.os.Process.myUid()&&c.getPackageName().equals(getCallingPackage()))return c;
        if(c==null||ProfileIntake.user()!=0||!ReadingBridge.COMPANION.equals(getCallingPackage())
            ||!ReadingBridge.installed(c,ReadingBridge.COMPANION))throw new SecurityException();
        try{
            if(Binder.getCallingUid()!=c.getPackageManager().getApplicationInfo(ReadingBridge.COMPANION,0).uid)throw new SecurityException();
        }catch(PackageManager.NameNotFoundException e){throw new SecurityException();}
        return c;
    }
    static boolean eligible(Book b){
        return !b.trashed()&&b.data.optString("source").startsWith("Notein")&&b.pdf().isFile()&&b.hash().matches("[a-f0-9]{64}");
    }
    private static String normalized(String title){return DocumentThreads.title(CurrentDocument.expectedName(title));}
    @Override public Bundle call(String method,String arg,Bundle extras){
        Context c=checked();
        if("file_jm".equals(method)){
            if(!JmQueue.valid(arg)||JmInbox.SAMPLE.equals(arg))return null;
            long identity=Binder.clearCallingIdentity();
            try{
                // Derive the one allowed read-only path. Never accept a caller-supplied URL.
                Uri source=new Uri.Builder().scheme("content").authority(ReadingBridge.COMPANION+".inbox")
                        .appendPath("resources").appendPath("JM"+arg+".pdf").build();
                Bundle reply=new Bundle();
                boolean ok=JmShelf.fromCompanion(c,arg,source);
                if(ok)c.getSharedPreferences(JmFiling.PREF,0).edit().putLong("paired",SystemClock.elapsedRealtime()).apply();
                reply.putBoolean("ok",ok);
                return reply;
            }finally{Binder.restoreCallingIdentity(identity);}
        }
        if("recent_reading".equals(method)){
            long id=Binder.clearCallingIdentity();
            try{return BookContinuity.describe(c);}finally{Binder.restoreCallingIdentity(id);}
        }
        if(!"match".equals(method)||arg==null||arg.trim().isEmpty()||arg.length()>280)return null;
        long identity=Binder.clearCallingIdentity();
        try{
            Book match=null;String desired=normalized(arg);
            for(Book candidate:Shelf.all(c)){
                if(!eligible(candidate)||!normalized(candidate.title()).equals(desired))continue;
                if(match!=null&&!match.hash().equals(candidate.hash()))return null;
                match=candidate;
            }
            if(match==null)return null;
            long now=SystemClock.elapsedRealtime();leases.entrySet().removeIf(e->e.getValue().end<now);
            if(leases.size()>64)leases.clear();
            String ticket=UUID.randomUUID().toString();leases.put(ticket,new Lease(match));
            Bundle result=new Bundle();result.putString("ticket",ticket);result.putString("hash",match.hash());
            result.putLong("length",match.pdf().length());result.putLong("modified",match.pdf().lastModified());
            return result;
        }finally{Binder.restoreCallingIdentity(identity);}
    }
    private Book resolve(Uri uri){
        checked();
        String key=uri.getLastPathSegment();
        if(key==null||uri.getPathSegments().size()!=1)throw new SecurityException();
        Lease lease=leases.get(key);
        if(lease==null||lease.end<SystemClock.elapsedRealtime()||!eligible(lease.book))throw new SecurityException();
        return lease.book;
    }
    @Override public Cursor query(Uri uri,String[] projection,String condition,String[] args,String order){
        Book b=resolve(uri);String[] keys=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        var result=new MatrixCursor(keys,1);var row=result.newRow();
        for(String key:keys){
            if(OpenableColumns.DISPLAY_NAME.equals(key))row.add(CurrentDocument.expectedName(b.title()));
            else if(OpenableColumns.SIZE.equals(key))row.add(b.pdf().length());
            else row.add(null);
        }
        return result;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException();
        return ParcelFileDescriptor.open(resolve(uri).pdf(),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri){return "application/pdf";}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
}
