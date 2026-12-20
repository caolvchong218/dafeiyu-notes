package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Formats for an explicit share or picker selection, independent of old notification parsing. */
final class IntakeFormats {
    static final int LIMIT = 80;
    static final String[] MIME = {"application/pdf","application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-powerpoint","application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.ms-excel","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/epub+zip","application/caj","application/x-caj",
        "image/jpeg","image/png","image/webp","image/bmp","image/heic","image/heif",
        "text/plain","text/markdown","text/csv","application/octet-stream"};
    static String type(String name) {
        if(name==null||name.lastIndexOf('.')<=0)return null;
        String nativeType=InboxFiles.mime(name);
        if(nativeType!=null)return nativeType;
        return switch(name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)){
            case "xls" -> MIME[5];
            case "xlsx" -> MIME[6];
            case "epub" -> MIME[7];
            case "caj" -> MIME[8];
            case "bmp" -> "image/bmp";
            case "heic" -> "image/heic";
            case "heif" -> "image/heif";
            case "txt" -> "text/plain";
            case "md","markdown" -> "text/markdown";
            case "csv" -> "text/csv";
            default -> null;
        };
    }
    static String safeName(String raw,String mime)throws IOException {
        String name=raw==null?"":raw.trim().replaceAll("[\\\\/\\p{Cntrl}\\p{Cf}]","_");
        if(name.isEmpty())name="文件";
        if(name.lastIndexOf('.')<0 && mime!=null){
            String extension=switch(mime.toLowerCase(Locale.ROOT)){
                case "application/pdf","application/x-pdf" -> ".pdf";
                case "image/jpeg","image/jpg" -> ".jpg";
                case "image/png" -> ".png";
                case "image/webp" -> ".webp";
                case "text/plain" -> ".txt";
                default -> "";
            };
            name+=extension;
        }
        if(type(name)==null)throw new IOException("Notein 暂不支持这类文件");
        int dot=name.lastIndexOf('.');
        while(name.getBytes(StandardCharsets.UTF_8).length>228){
            int cut=name.offsetByCodePoints(dot,-1);
            name=name.substring(0,cut)+name.substring(dot);dot=cut;
        }
        return name;
    }
    static List<Uri> uris(Intent intent)throws IOException {
        LinkedHashSet<Uri> found=new LinkedHashSet<>();
        try {
            if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
                ArrayList<Uri> many=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(many!=null)for(Uri u:many)if(u!=null)found.add(u);
            }else if(Intent.ACTION_SEND.equals(intent.getAction())){
                Uri stream=intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if(stream!=null)found.add(stream);
            }
            var clip=intent.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
                Uri u=clip.getItemAt(i).getUri();if(u!=null)found.add(u);
            }
            if(found.isEmpty()&&intent.getData()!=null)found.add(intent.getData());
        }catch(RuntimeException e){throw new IOException("分享内容无法读取，请先下载文件再打开");}
        if(found.isEmpty())throw new IOException("没有读到文件，请先在 QQ 下载完成");
        if(found.size()>LIMIT)throw new IOException("一次最多选 "+LIMIT+" 份文件");
        return new ArrayList<>(found);
    }
    static String name(Context context,Uri uri)throws IOException {
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)
            throw new IOException("未获得文件授权，请先在 QQ 下载，再用其他应用打开");
        String authority=uri.getAuthority().substring(uri.getAuthority().lastIndexOf('@')+1);
        if(authority.equals(context.getPackageName()+".inbox")||authority.equals(context.getPackageName()+".resourcepicker"))
            throw new IOException("请从伴读的本地文件或历史记录中打开");
        var resolver=context.getContentResolver();String name=null,type=null;
        try(Cursor cur=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cur!=null&&cur.moveToFirst()){
                int title=cur.getColumnIndex(OpenableColumns.DISPLAY_NAME),length=cur.getColumnIndex(OpenableColumns.SIZE);
                if(title>=0)name=cur.getString(title);
                if(length>=0&&!cur.isNull(length)&&cur.getLong(length)>InboxFiles.MAX_BYTES)throw new IOException("单份文件最多 200 MiB");
            }
        }catch(RuntimeException ignored){/* A readable stream need not support metadata. */}
        try{type=resolver.getType(uri);}catch(RuntimeException ignored){}
        if(name==null||name.isBlank())name=uri.getLastPathSegment();
        return safeName(name,type);
    }
    static InputStream open(Context c,Uri uri)throws IOException{
        try {
            InputStream in=c.getContentResolver().openInputStream(uri);
            if(in!=null)return in;
        }catch(SecurityException|FileNotFoundException ignored){}
        throw new IOException("文件暂时无法读取，请在 QQ 中下载完成后再打开");
    }
    static String error(Exception e){
        if(e instanceof IOException && e.getMessage()!=null && e.getMessage().matches("[\\p{IsHan}].{0,96}"))return e.getMessage();
        return "文件读取失败，请检查下载和存储空间";
    }
}
