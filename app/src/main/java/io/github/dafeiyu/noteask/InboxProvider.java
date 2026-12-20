package io.github.dafeiyu.noteask;

import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;
import java.io.FileNotFoundException;

/** Only a successful file open by Notein counts, never the chooser or our own reader. */
public final class InboxProvider extends FileProvider {
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Read only");
        var fd=super.openFile(uri,mode);
        try{
            int notein=getContext().getPackageManager().getApplicationInfo(NoteinLink.NOTEIN,0).uid;
            if(Binder.getCallingUid()==notein)NoteinBatch.readByNotein(uri);
        }catch(Exception ignored){}
        return fd;
    }
}
