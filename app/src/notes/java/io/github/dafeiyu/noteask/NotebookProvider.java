package io.github.dafeiyu.noteask;

import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;
import java.io.FileNotFoundException;

public final class NotebookProvider extends FileProvider {
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException {
        if(!"r".equals(mode)&&!"/share/photo.jpg".equals(uri.getPath()))throw new FileNotFoundException("Read only");
        return super.openFile(uri,mode);
    }
}
