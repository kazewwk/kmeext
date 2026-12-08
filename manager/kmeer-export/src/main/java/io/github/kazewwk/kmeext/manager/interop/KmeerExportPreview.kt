package io.github.kazewwk.kmeext.manager.interop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.kazewwk.kmeext.kmeer.CmoContainer
import io.github.kazewwk.kmeext.kmeer.KmeerFormatException
import java.io.ByteArrayOutputStream

internal fun compatibleCmoPreview(preview: ByteArray): ByteArray {
    fun compatible(bytes: ByteArray): Boolean = try {
        CmoContainer.validateExportPreview(bytes)
        true
    } catch (_: KmeerFormatException) {
        false
    }

    return if (compatible(preview)) preview else preview.reencodePng("预览 PNG", ::compatible)
}

internal fun ByteArray.reencodePng(label: String, accepts: (ByteArray) -> Boolean): ByteArray {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(this, 0, size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) throw KmeerFormatException("无法解码$label")

    val width = options.outWidth.toLong()
    val height = options.outHeight.toLong()
    var sample = 1
    while (((width + sample - 1) / sample) * ((height + sample - 1) / sample) > 2_000_000) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    var bitmap = BitmapFactory.decodeByteArray(this, 0, size, options) ?: throw KmeerFormatException("无法解码$label")
    try {
        repeat(5) {
            val png = ByteArrayOutputStream().also {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw KmeerFormatException("无法编码$label")
            }.toByteArray()
            if (accepts(png)) return png
            val smaller = Bitmap.createScaledBitmap(bitmap, maxOf(1, bitmap.width / 2), maxOf(1, bitmap.height / 2), true)
            if (smaller === bitmap) throw KmeerFormatException("${label}重编码后仍无法满足 Kmeer 格式限制")
            bitmap.recycle()
            bitmap = smaller
        }
        throw KmeerFormatException("${label}重编码后仍无法满足 Kmeer 格式限制")
    } finally {
        bitmap.recycle()
    }
}
