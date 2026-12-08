package io.github.kazewwk.kmeext.adapter.wechat;

import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowParcelFileDescriptor;

/** Reopen fixture bundle descriptors used for positional reads without copying the whole archive per icon. */
@Implements(ParcelFileDescriptor.class)
public class WechatWallpaperFdShadow extends ShadowParcelFileDescriptor {
    private static final Map<FileDescriptor, File> READ_ONLY = Collections.synchronizedMap(new WeakHashMap<>());

    @Implementation
    protected static ParcelFileDescriptor open(File file, int mode) throws FileNotFoundException {
        ParcelFileDescriptor descriptor = ShadowParcelFileDescriptor.open(file, mode);
        if (mode == ParcelFileDescriptor.MODE_READ_ONLY) {
            READ_ONLY.put(descriptor.getFileDescriptor(), file);
        }
        return descriptor;
    }

    @Implementation
    protected static ParcelFileDescriptor dup(FileDescriptor descriptor) throws IOException {
        File file = READ_ONLY.get(descriptor);
        return file == null ? ShadowParcelFileDescriptor.dup(descriptor) : open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
