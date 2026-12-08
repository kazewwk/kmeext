package io.github.kazewwk.kmeext.kmeer

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.imageio.stream.FileImageInputStream
import javax.imageio.stream.MemoryCacheImageInputStream

internal object DesktopKmeerPngReader : KmeerPngReader {
    fun bounds(file: Path): Pair<Int, Int>? = try {
        FileImageInputStream(file.toFile()).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return@use null
            try {
                reader.setInput(input, true, true)
                reader.getWidth(0) to reader.getHeight(0)
            } finally {
                reader.dispose()
            }
        }
    } catch (_: IOException) {
        null
    }

    override fun sample(bytes: ByteArray): KmeerImageSample? = runCatching {
        MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return@use null
            try {
                reader.setInput(input, true, true)
                val step = (maxOf(reader.getWidth(0), reader.getHeight(0)) / 48).coerceAtLeast(1)
                val spec = reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
                val thumbnail = reader.read(0, spec)
                sampleKmeerImage(thumbnail.width, thumbnail.height, thumbnail::getRGB)
            } finally {
                reader.dispose()
            }
        }
    }.getOrNull()

    override fun read(bytes: ByteArray, inspect: ((Int, Int) -> Int) -> Boolean): Boolean {
        val reader = ImageIO.getImageReadersByFormatName("png").next()
        try {
            MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                reader.setInput(input, true, true)
                return inspect(reader.read(0)::getRGB)
            }
        } catch (e: IOException) {
            throw KmeerFormatException("Invalid NinePatch source PNG", e)
        } finally {
            reader.dispose()
        }
    }
}
