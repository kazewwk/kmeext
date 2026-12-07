package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Typeface
import android.util.LruCache
import io.github.kazewwk.kmeext.render.asset.AssetRef
import java.io.File

/** Load on a worker thread when used from a host binding callback. */
class FontRegistry(context: Context, private val assets: RenderAssets) {
    private val directory = context.cacheDir
    private val fonts = LruCache<String, Typeface>(24)

    @Synchronized
    fun load(ref: AssetRef): Typeface? {
        val path = assets.path(ref) ?: return null
        fonts.get(path)?.let { return it }
        return try {
            val fd = assets.source.openFd(path)
            val font = if (fd == null) {
                assets.source.open(path)?.use { input -> fromFile { input.copyTo(it) } }
            } else {
                fd.use {
                    if (it.offset == 0L && it.length == it.pfd.statSize) {
                        Typeface.Builder(it.fileDescriptor).build()
                    } else {
                        it.openStream().use { input -> fromFile { input.copyTo(it) } }
                    }
                }
            }
            font?.also { fonts.put(path, it) }
        } catch (e: Exception) {
            RenderLog.w("Could not load font $path", e)
            null
        }
    }

    private inline fun fromFile(write: (java.io.OutputStream) -> Unit): Typeface? {
        val temp = File.createTempFile("kmeext-font-", ".font", directory)
        return try {
            temp.outputStream().use(write)
            Typeface.Builder(temp).build()
        } finally {
            temp.delete()
        }
    }
}
