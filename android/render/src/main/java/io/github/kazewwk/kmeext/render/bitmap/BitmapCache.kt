package io.github.kazewwk.kmeext.render.bitmap

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache

/**
 * Byte-bounded LRU of decoded theme bitmaps, shared by every render component of one process.
 *
 * The budget is 1/8 of the heap class ([DecodeMath.cacheBudgetBytes]). Evicted bitmaps are not recycled:
 * a view may still be drawing them, and the GC reclaims them once it lets go.
 */
class BitmapCache(val maxBytes: Int) {

    private val lru = object : LruCache<String, Bitmap>(maxOf(1, maxBytes)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    operator fun get(key: String): Bitmap? = lru.get(key)

    fun put(key: String, bitmap: Bitmap) {
        // A single bitmap larger than the whole budget would evict everything and then itself.
        if (bitmap.allocationByteCount > maxBytes) return
        lru.put(key, bitmap)
    }

    fun remove(key: String): Bitmap? = lru.remove(key)

    inline fun getOrPut(key: String, load: () -> Bitmap?): Bitmap? {
        get(key)?.let { return it }
        val bmp = load() ?: return null
        put(key, bmp)
        return bmp
    }

    fun sizeBytes(): Int = lru.size()

    fun clear() = lru.evictAll()

    /** Reacts to `onTrimMemory`: halve on moderate pressure, drop everything when backgrounded or critical. */
    fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> clear()
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> lru.trimToSize(lru.size() / 2)
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> lru.trimToSize(lru.size() / 2)
        }
    }

    companion object {
        fun key(path: String, w: Int, h: Int, variant: String = ""): String = "$path@${w}x$h$variant"

        @Volatile
        private var shared: BitmapCache? = null

        /** One cache per process. */
        fun shared(context: Context): BitmapCache {
            shared?.let { return it }
            synchronized(this) {
                shared?.let { return it }
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val created = BitmapCache(DecodeMath.cacheBudgetBytes(am?.memoryClass ?: 64))
                shared = created
                return created
            }
        }
    }
}
