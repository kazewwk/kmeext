package io.github.kazewwk.velum.kmeer

import java.io.ByteArrayInputStream
import java.io.IOException
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

internal object DesktopKmeerPngReader : KmeerPngReader {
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
