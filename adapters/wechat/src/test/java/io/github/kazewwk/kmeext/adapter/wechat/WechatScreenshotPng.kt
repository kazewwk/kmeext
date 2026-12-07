package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt

internal object WechatScreenshotPng {
    private const val WIDTH = 1080
    private const val SIZE_LIMIT = 2 * 1024 * 1024

    fun write(source: Bitmap, path: Path) {
        val height = (source.height.toDouble() * WIDTH / source.width).roundToInt()
        val scaled = Bitmap.createScaledBitmap(source, WIDTH, height, true)
        val pixels = IntArray(WIDTH * height)
        try {
            scaled.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, height)
        } finally {
            if (scaled !== source) scaled.recycle()
        }
        val image = BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB)
        for (discard in 0..4) {
            if (discard > 0) {
                val channel = (0xff shl discard) and 0xff
                val mask = (channel shl 16) or (channel shl 8) or channel
                for (index in pixels.indices) pixels[index] = pixels[index] and mask
            }
            image.setRGB(0, 0, WIDTH, height, pixels, 0, WIDTH)
            val data = encode(image)
            if (data.size < SIZE_LIMIT) {
                Files.write(path, data)
                return
            }
        }
        error("Screenshot still exceeds 2 MiB at 1080 px: $path")
    }

    private fun encode(image: BufferedImage): ByteArray {
        val output = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        try {
            ImageIO.createImageOutputStream(output).use { stream ->
                writer.output = stream
                val options = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionType = compressionTypes.single()
                    // The JDK PNG writer maps quality 0 to Deflate level 9.
                    compressionQuality = 0f
                }
                writer.write(null, IIOImage(image, null, null), options)
            }
        } finally {
            writer.dispose()
        }
        return output.toByteArray()
    }
}
