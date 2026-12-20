package io.github.dafeiyu.noteask;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.security.MessageDigest;

/** Public, user-owned PDF. Existing items are never overwritten or removed. */
final class JmDownloads {
    static final String FOLDER=Environment.DIRECTORY_DOWNLOADS+"/大肥鱼伴读/JM/";
    static final String DISPLAY="下载 / 大肥鱼伴读 / JM";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("jm_downloads_v1",0);}
    static String state(Context c,String id){return prefs(c).getString("status_"+id,"");}
    static Uri location(Context c,String id){
        String value=prefs(c).getString("uri_"+id,"");
        if(value.isEmpty())return null;
        Uri uri=Uri.parse(value);
        try(var info=c.getContentResolver().query(uri,new String[]{MediaStore.Downloads.SIZE,MediaStore.Downloads.IS_PENDING},null,null,null)){
            if(info!=null&&info.moveToFirst()&&info.getLong(0)>0&&info.getInt(1)==0)return uri;
        }catch(Exception ignored){}
        return null;
    }
    static synchronized boolean publish(Context c,String id){
        if(!JmQueue.valid(id))return false;
        var prefs=prefs(c);var resolver=c.getContentResolver();File source=JmQueue.pdf(c,id);
        String key="status_"+id;
        prefs.edit().putString(key,"正在保存到下载目录").apply();
        try{
            if(!source.isFile()||source.length()<64)throw new IOException();
            Uri existing=location(c,id);
            String digest=InboxFiles.hash(source);
            if(existing!=null&&(sameNumber(c,existing,id)
                    ||JmInbox.SAMPLE.equals(id)&&digest.equals(prefs.getString("sha_"+id,""))&&digest.equals(hash(c,existing,source.length())))){
                prefs.edit().putString(key,"已保存到下载目录").commit();return true;
            }
            var meta=new ContentValues();
            meta.put(MediaStore.Downloads.DISPLAY_NAME,source.getName());
            meta.put(MediaStore.Downloads.MIME_TYPE,"application/pdf");
            meta.put(MediaStore.Downloads.RELATIVE_PATH,FOLDER);
            meta.put(MediaStore.Downloads.IS_PENDING,1);
            Uri file=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
            if(file==null)throw new IOException();
            try(InputStream in=new BufferedInputStream(new FileInputStream(source));
                OutputStream out=resolver.openOutputStream(file,"w")){
                if(out==null)throw new IOException();
                ImportDraft.copy(in,out,source.length());
            }
            if(!digest.equals(hash(c,file,source.length())))throw new IOException();
            meta.clear();meta.put(MediaStore.Downloads.IS_PENDING,0);
            if(resolver.update(file,meta,null,null)!=1)throw new IOException();
            return prefs.edit().putString("uri_"+id,file.toString()).putString("sha_"+id,digest)
                .putString(key,"已保存到下载目录").commit();
        }catch(Exception e){
            prefs.edit().putString(key,"已保留在伴读，点「保存到下载」重试").commit();
            return false;
        }
    }
    private static boolean sameNumber(Context c,Uri uri,String requested){
        try(var row=c.getContentResolver().query(uri,new String[]{MediaStore.Downloads.DISPLAY_NAME},null,null,null)){
            return row!=null&&row.moveToFirst()&&requested.equals(JmIdentity.number(row.getString(0)));
        }catch(Exception unavailable){return false;}
    }
    private static String hash(Context c,Uri uri,long length)throws Exception{
        var sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            if(in==null)return "";
            byte[] buffer=new byte[65536];int count;long total=0;
            while((count=in.read(buffer))!=-1){total+=count;if(total>length)return "";sha.update(buffer,0,count);}
            return total==length?ImportDraft.hex(sha.digest()):"";
        }
    }
}
