package io.github.dafeiyu.noteask;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class Attachment {
    String path,name,mime,remoteId="",remoteScope="";
    String sourceUri="";
    long sourceModified;
    long size,remoteUntil;
    boolean image;
    static Attachment importUri(Context c,Uri uri)throws Exception{
        if(!"content".equals(uri.getScheme()))throw new IllegalArgumentException("请通过系统选择器或分享按钮选择文件");
        Attachment a=new Attachment();a.mime=c.getContentResolver().getType(uri);a.name="附件";
        try(Cursor cursor=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){int n=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(n>=0&&!cursor.isNull(n))a.name=cursor.getString(n);}
        }
        a.image=a.mime!=null&&a.mime.startsWith("image/");
        String ext=a.name.contains(".")?a.name.substring(a.name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT):"";
        a.image=a.image||Arrays.asList("png","jpg","jpeg","webp","gif","heic","heif").contains(ext);
        if(!a.image&&!Arrays.asList("pdf","doc","docx","ppt","pptx","txt","md","csv","json").contains(ext))
            throw new IllegalArgumentException("目前支持图片、PDF、Word、PPT、TXT、Markdown、CSV、JSON");
        long max=a.image||a.purpose().equals("user_data")?32L*1024*1024:100L*1024*1024;
        File temporary=File.createTempFile("noteask-import-",".part",c.getCacheDir());
        try(InputStream input=c.getContentResolver().openInputStream(uri);OutputStream output=new FileOutputStream(temporary)){
            if(input==null)throw new IOException();byte[] buffer=new byte[32768];int n;
            while((n=input.read(buffer))!=-1){a.size+=n;if(a.size>max)throw new IllegalArgumentException(a.image?"单张图片不能超过 32 MiB":"单个文件不能超过 100 MiB");output.write(buffer,0,n);}
        }
        if(a.size==0)throw new IllegalArgumentException("文件为空，无法读取");
        File dir=new File(c.getFilesDir(),"attachments");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File dest=new File(dir,UUID.randomUUID()+"."+(ext.matches("[a-z0-9]{1,8}")?ext:"bin"));
        if(!temporary.renameTo(dest))throw new IOException("Cannot store attachment");a.path=dest.getAbsolutePath();return a;
    }
    JSONObject json()throws Exception{return new JSONObject().put("path",path).put("name",name).put("mime",mime).put("size",size).put("image",image)
        .put("remoteId",remoteId).put("remoteScope",remoteScope).put("remoteUntil",remoteUntil).put("sourceUri",sourceUri).put("sourceModified",sourceModified);}
    static Attachment from(JSONObject json)throws Exception{
        Attachment a=new Attachment();a.path=json.getString("path");a.name=json.getString("name");a.mime=json.optString("mime","application/octet-stream");
        a.size=json.optLong("size");a.image=json.optBoolean("image");a.remoteId=json.optString("remoteId");a.remoteScope=json.optString("remoteScope");a.remoteUntil=json.optLong("remoteUntil");a.sourceUri=json.optString("sourceUri");a.sourceModified=json.optLong("sourceModified");return a;
    }
    static JSONArray jsonList(List<Attachment> list)throws Exception{JSONArray result=new JSONArray();for(Attachment a:list)result.put(a.json());return result;}
    static ArrayList<Attachment> readList(JSONArray list)throws Exception{ArrayList<Attachment> out=new ArrayList<>();if(list!=null)for(int i=0;i<list.length();i++)out.add(from(list.getJSONObject(i)));return out;}
    static String names(JSONArray list){StringBuilder s=new StringBuilder();if(list!=null)for(int i=0;i<list.length();i++){if(i>0)s.append("、");s.append(list.optJSONObject(i).optString("name","附件"));}return s.toString();}
    String purpose(){return name.toLowerCase(Locale.ROOT).matches(".*\\.(pdf|docx?|pptx?)$")?"rich_layout_recognition":"user_data";}
    private String imageData()throws Exception{
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeFile(path,options);
        if(options.outWidth<=0||options.outHeight<=0)throw new IllegalArgumentException("无法解码图片，请选择 JPG、PNG 或系统支持的照片");
        int sample=1;while(Math.max(options.outWidth,options.outHeight)/sample>3072)sample*=2;
        options.inJustDecodeBounds=false;options.inSampleSize=sample;Bitmap bitmap=BitmapFactory.decodeFile(path,options);if(bitmap==null)throw new IOException();
        int orientation=1;try{android.media.ExifInterface exif=new android.media.ExifInterface(path);orientation=exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1);}catch(IOException ignored){}
        Matrix matrix=new Matrix();switch(orientation){case 2:matrix.setScale(-1,1);break;case 3:matrix.setRotate(180);break;case 4:matrix.setScale(1,-1);break;case 5:matrix.setRotate(90);matrix.postScale(-1,1);break;case 6:matrix.setRotate(90);break;case 7:matrix.setRotate(270);matrix.postScale(-1,1);break;case 8:matrix.setRotate(270);break;default:break;}
        if(!matrix.isIdentity()){Bitmap rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);if(rotated!=bitmap)bitmap.recycle();bitmap=rotated;}
        try(ByteArrayOutputStream output=new ByteArrayOutputStream()){bitmap.compress(Bitmap.CompressFormat.JPEG,90,output);byte[] bytes=output.toByteArray();if(bytes.length>8*1024*1024)throw new IllegalArgumentException("图片压缩后仍过大，请裁剪后重试");return "data:image/jpeg;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP);}finally{bitmap.recycle();}
    }
    JSONObject contentPart(ApiClient client,String endpoint,String token,java.util.function.Consumer<String> progress)throws Exception{
        if(client.cancelled())throw new InterruptedException();
        boolean openai=ApiPresets.provider(endpoint).equals("OpenAI"),responses=endpoint.endsWith("/responses");
        if(image)return responses?new JSONObject().put("type","input_image").put("image_url",imageData()).put("detail","high"):new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url",imageData()).put("detail","original"));
        String scope=endpoint+":"+Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(remoteId.isEmpty()||!scope.equals(remoteScope)||System.currentTimeMillis()>=remoteUntil){
            progress.accept("正在上传并解析："+name+"…");remoteId=client.upload(ApiProtocol.filesEndpoint(endpoint),token,new File(path),openai?"user_data":purpose());
            remoteScope=scope;remoteUntil=System.currentTimeMillis()+23L*60*60*1000;
        }
        return ApiProtocol.filePart(remoteId,endpoint);
    }
    static Object content(String text,List<Attachment> list,ApiClient client,String endpoint,String token,java.util.function.Consumer<String> progress)throws Exception{
        if(list.isEmpty())return text;
        JSONArray parts=new JSONArray().put(new JSONObject().put("type",endpoint.endsWith("/responses")?"input_text":"text").put("text",text));
        for(Attachment a:list)parts.put(a.contentPart(client,endpoint,token,progress));return parts;
    }
}
