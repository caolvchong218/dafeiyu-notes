package io.github.dafeiyu.noteask;

import android.content.*;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;

final class InboxFiles {
    static final long MAX_BYTES=200L*1024*1024;
    static String mime(String name) {
        if(name==null||name.isEmpty())return null;
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        return switch(ext) {
            case "pdf" -> "application/pdf";
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "ppt" -> "application/vnd.ms-powerpoint";
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "png" -> "image/png";
            case "jpg","jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            default -> null;
        };
    }
    static File copy(Context c,Uri uri)throws Exception {
        return copy(c,uri,null);
    }
    static String checkedImageName(String name,String providerMime)throws IOException {
        String expected=mime(name);
        if(!RootlessNotice.validFileName(name)||expected==null||!expected.startsWith("image/")
                ||providerMime==null||!expected.equalsIgnoreCase(providerMime.trim()))
            throw new IOException("图片原文件名与实际格式不符，请手动核对");
        return name;
    }
    static File copy(Context c,Uri uri,String originalImageName)throws Exception {
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("请通过分享或文件选择器提供文件");
        String name="";
        try(Cursor cur=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cur!=null&&cur.moveToFirst()){
                int title=cur.getColumnIndex(OpenableColumns.DISPLAY_NAME),length=cur.getColumnIndex(OpenableColumns.SIZE);
                if(title>=0)name=cur.getString(title);
                if(length>=0&&!cur.isNull(length)&&cur.getLong(length)>MAX_BYTES)throw new IOException("单个文件暂限 200 MiB");
            }
        }
        if(originalImageName!=null)name=checkedImageName(originalImageName,c.getContentResolver().getType(uri));
        if(name==null||mime(name)==null)throw new IOException("仅支持 PDF、Word、PPT、PNG、JPG、JPEG、WebP；Excel、文本及压缩包暂不支持");
        name=name.replaceAll("[\\\\/\\p{Cntrl}]","_");
        File dir=new File(c.getFilesDir(),"inbox/"+java.util.UUID.randomUUID());
        if(!dir.mkdirs())throw new IOException("无法创建接收目录");
        File dest=new File(dir,name);long size=0;
        try(InputStream in=c.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(dest)){
            if(in==null)throw new IOException("无法读取文件");
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1){size+=n;if(size>MAX_BYTES)throw new IOException("单个文件暂限 200 MiB");out.write(buf,0,n);}
        }
        if(size==0)throw new IOException("文件为空");
        return dest;
    }
    static String hash(File f)throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}
        StringBuilder s=new StringBuilder();for(byte b:digest.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    static void open(Context c,File file) throws Exception {
        if(android.os.Process.myUid()/100000!=0)throw new IOException("请先传回主空间");
        if(!file.isFile()||file.length()==0||file.length()>MAX_BYTES||IntakeFormats.type(file.getName())==null)throw new IOException("文件不可用，请重新选择");
        // Notein does not create a note for ACTION_VIEW image/*. Keep the original image
        // and its dedup hash, and hand off a local, proportional single-page PDF instead.
        file=prepared(file);
        launch(c,file);
    }
    static File prepared(File file)throws IOException {
        String type=IntakeFormats.type(file.getName());
        if(type==null)throw new IOException("当前文件格式暂不支持");
        if(type.startsWith("image/"))return imagePdf(file);
        if(type.startsWith("text/"))return TextPages.convert(file);
        return file;
    }
    static void launch(Context c,File file){
        Uri uri=FileProvider.getUriForFile(c,c.getPackageName()+".inbox",file);
        // Only Android's ordinary per-URI read grant; no helper, master switch or background service.
        Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,IntakeFormats.type(file.getName())).setPackage(NoteinLink.NOTEIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri(file.getName(),uri));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT|Intent.FLAG_ACTIVITY_MULTIPLE_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        c.startActivity(intent);
    }

    static File imagePdf(File image)throws IOException {
        String basename=image.getName().substring(0,image.getName().lastIndexOf('.'));
        File folder=new File(image.getParentFile(),"preview");
        if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("无法创建图片转换目录");
        File pdf=new File(folder,basename+".pdf");
        if(validSinglePagePdf(pdf))return pdf;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(image.getAbsolutePath(),bounds);
        if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("图片内容无法解码，请重新选择");
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=imageSample(bounds.outWidth,bounds.outHeight);
        options.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap decoded=null,oriented=null;
        try {
            decoded=BitmapFactory.decodeFile(image.getAbsolutePath(),options);
            if(decoded==null)throw new IOException("图片内容无法解码，请重新选择");
            oriented=orient(decoded,image);
            int width=oriented.getWidth(),height=oriented.getHeight();
            double scale=Math.min(1d,1440d/Math.max(width,height));
            int pageWidth=Math.max(1,(int)Math.round(width*scale)),pageHeight=Math.max(1,(int)Math.round(height*scale));
            PdfDocument document=new PdfDocument();
            try(OutputStream output=new FileOutputStream(pdf)){
                PdfDocument.Page page=document.startPage(new PdfDocument.PageInfo.Builder(pageWidth,pageHeight,1).create());
                page.getCanvas().drawColor(Color.WHITE);
                page.getCanvas().drawBitmap(oriented,null,new RectF(0,0,pageWidth,pageHeight),new Paint(Paint.FILTER_BITMAP_FLAG));
                document.finishPage(page);document.writeTo(output);
            }finally{document.close();}
        }catch(OutOfMemoryError exhausted){
            throw new IOException("图片过大，无法在当前内存中转换；原图已保留",exhausted);
        }finally{
            if(oriented!=null&&oriented!=decoded)oriented.recycle();
            if(decoded!=null)decoded.recycle();
        }
        if(!validSinglePagePdf(pdf))throw new IOException("图片转换未完成，原图已保留");
        return pdf;
    }

    /** Bound bitmap allocation to roughly 16 MiB before optional orientation correction. */
    static int imageSample(int width,int height){
        if(width<=0||height<=0)throw new IllegalArgumentException("Invalid image dimensions");
        int sample=1;
        while((((long)width+sample-1)/sample)*(((long)height+sample-1)/sample)>4_000_000L
                ||((long)Math.max(width,height)+sample-1)/sample>4096L){
            if(sample>Integer.MAX_VALUE/2)break;
            sample*=2;
        }
        return sample;
    }

    private static Bitmap orient(Bitmap bitmap,File source){
        int orientation=ExifInterface.ORIENTATION_NORMAL;
        try{orientation=new ExifInterface(source.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);}
        catch(IOException ignored){/* Images without EXIF have no orientation transform. */}
        Matrix matrix=new Matrix();
        switch(orientation){
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1,1);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1,-1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> {matrix.setRotate(90);matrix.postScale(-1,1);}
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90);
            case ExifInterface.ORIENTATION_TRANSVERSE -> {matrix.setRotate(-90);matrix.postScale(-1,1);}
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90);
            default -> {return bitmap;}
        }
        return Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
    }

    private static boolean validSinglePagePdf(File file){
        if(!file.isFile()||file.length()==0||file.length()>MAX_BYTES)return false;
        try(ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer document=new PdfRenderer(descriptor)){return document.getPageCount()==1;}
        catch(IOException|RuntimeException invalid){return false;}
    }
}
