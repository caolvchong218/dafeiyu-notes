package io.github.dafeiyu.noteask;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.widget.ImageView;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.concurrent.Executors;

/** Bounded decoding off the UI thread; ImageDecoder honors camera orientation. */
final class ImagePreview {
    private static final java.util.concurrent.ExecutorService worker=Executors.newFixedThreadPool(2);
    private static final android.util.LruCache<String,Bitmap> cache=new android.util.LruCache<>(8*1024*1024){
        @Override protected int sizeOf(String key,Bitmap image){return image.getAllocationByteCount();}
    };
    static void load(ImageView view,String path,int edge){
        String key=path+":"+edge;view.setTag(key);Bitmap existing=cache.get(key);
        if(existing!=null){view.setImageBitmap(existing);return;}
        WeakReference<ImageView> target=new WeakReference<>(view);
        worker.execute(()->{try{
            Bitmap bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(new File(path)),(decoder,info,source)->{
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();float ratio=Math.min(1f,edge/(float)Math.max(w,h));
                decoder.setTargetSize(Math.max(1,Math.round(w*ratio)),Math.max(1,Math.round(h*ratio)));decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            cache.put(key,bitmap);ImageView image=target.get();if(image!=null)image.post(()->{if(key.equals(image.getTag()))image.setImageBitmap(bitmap);});
        }catch(Exception e){ImageView image=target.get();if(image!=null)image.post(()->{if(key.equals(image.getTag()))image.setContentDescription("图片预览不可用，仍可移除附件");});}});
    }
}
