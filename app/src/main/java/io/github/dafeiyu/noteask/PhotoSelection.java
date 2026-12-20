package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.provider.MediaStore;

/** Pick photos from a photo UI, separately from the document browser. */
final class PhotoSelection {
    static void open(Activity activity,int request){
        if(Build.VERSION.SDK_INT>=33){
            Intent picker=new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                    .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(4,MediaStore.getPickImagesMaxLimit()));
            if(launch(activity,picker,request))return;
        }
        Intent gallery=new Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // This tablet's system gallery handles PICK; prefer it over browser file pickers.
        if("HUAWEI".equalsIgnoreCase(Build.MANUFACTURER)&&launch(activity,new Intent(gallery).setPackage("com.huawei.photos"),request))return;
        if(launch(activity,gallery,request))return;
        activity.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),request);
    }
    private static boolean launch(Activity activity,Intent intent,int request){
        try{activity.startActivityForResult(intent,request);return true;}
        catch(ActivityNotFoundException e){return false;}
    }
}
