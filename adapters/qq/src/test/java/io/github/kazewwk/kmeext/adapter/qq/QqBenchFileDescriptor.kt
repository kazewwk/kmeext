package io.github.kazewwk.kmeext.adapter.qq

import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowParcelFileDescriptor
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.io.FileDescriptor
import java.util.Collections
import java.util.WeakHashMap

/**
 * Robolectric implements dup by copying the whole file to a temp directory. Reopen the same
 * immutable fixture bundle instead, so each asset read keeps its own cursor without a disk copy.
 */
@Implements(ParcelFileDescriptor::class)
class QqBenchFileDescriptor : ShadowParcelFileDescriptor() {
    companion object {
        private val bundles = Collections.synchronizedMap(WeakHashMap<FileDescriptor, File>())

        fun open(file: File): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).also {
                bundles[it.fileDescriptor] = file
            }

        @JvmStatic
        @Implementation(methodName = "dup")
        fun reopen(fd: FileDescriptor): ParcelFileDescriptor {
            val file = bundles[fd]
            if (file != null) return open(file)
            return ReflectionHelpers.callStaticMethod(ShadowParcelFileDescriptor::class.java,
                "dup", ReflectionHelpers.ClassParameter.from(FileDescriptor::class.java, fd))
        }
    }
}
