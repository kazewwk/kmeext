package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.render.asset.AssetFd
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import io.github.kazewwk.kmeext.render.bitmap.BitmapCache
import io.github.kazewwk.kmeext.render.bitmap.BitmapLoader
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderAssetsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun directoryRejectsAbsolutePathsAndEscapes() {
        val root = temp.newFolder("theme")
        val external = temp.newFile("private.png")
        File(root, "present.png").writeText("hello")
        val assets = DirectoryAssetSource(root)
        assertTrue(assets.exists("present.png"))
        assertFalse(assets.exists("../private.png"))
        assertFalse(assets.exists(external.absolutePath))
        assertNull(assets.openFd("missing.png"))
    }

    @Test fun rangeStreamsAreIndependentAndBounded() {
        val file = temp.newFile().apply { writeBytes(byteArrayOf(8, 9, 10, 11, 12, 13)) }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { bundle ->
            AssetFd(bundle, 1, 3, ownsFd = false).use { first ->
                AssetFd(bundle, 3, 2, ownsFd = false).use { second ->
                    first.openStream().use { a ->
                        second.openStream().use { b ->
                            assertEquals(9, a.read())
                            assertEquals(11, b.read())
                            assertEquals(10, a.read())
                            assertEquals(12, b.read())
                            assertEquals(-1, b.read())
                            assertEquals(11, a.read())
                            assertEquals(-1, a.read())
                        }
                    }
                }
            }
        }
    }

    @Test fun imageDecoderReadsBoundedFdAtNonZeroOffset() = verifyOffsetDecode()

    @Config(sdk = [27])
    @Test fun bitmapFactoryReadsBoundedFdAtNonZeroOffset() = verifyOffsetDecode()

    private fun verifyOffsetDecode() {
        val data = png(64, 32, Color.MAGENTA)
        val file = temp.newFile().apply { writeBytes(ByteArray(19) + data + ByteArray(24)) }
        val source = object : AssetSource {
            override fun open(path: String) = null
            override fun openFd(path: String) = AssetFd(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                19, data.size.toLong())
            override fun exists(path: String) = true
        }
        val loader = BitmapLoader(source, 64, 64)
        assertEquals(DecodeMath.pack(64, 32), loader.bounds("range")!!)
        val bitmap = loader.decode("range", 16, 16, FitMode.FIT)!!
        assertEquals(16, bitmap.width)
        assertEquals(8, bitmap.height)
        assertEquals(Color.MAGENTA, bitmap.getPixel(0, 0))
    }

    @Test fun lruEvictsByBytesWithoutRecyclingActiveImages() {
        val first = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val second = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val cache = BitmapCache(first.allocationByteCount)
        cache.put("first", first)
        cache.put("second", second)
        assertNull(cache["first"])
        assertFalse(first.isRecycled)
        assertSame(second, cache["second"])
        assertEquals(second.allocationByteCount, cache.sizeBytes())
    }

    @Test fun sourceGenerationKeepsCacheKeysIsolated() {
        val rootA = temp.newFolder()
        val rootB = temp.newFolder()
        File(rootA, "same.png").writeBytes(png(8, 8, Color.RED))
        File(rootB, "same.png").writeBytes(png(8, 8, Color.BLUE))
        val context = RuntimeEnvironment.getApplication()
        val assetsA = RenderAssets(context, DirectoryAssetSource(rootA))
        val assetsB = RenderAssets(context, DirectoryAssetSource(rootB))
        val ref = io.github.kazewwk.kmeext.render.asset.AssetRef("same.png")
        assertEquals(Color.RED, assetsA.bitmap(ref)!!.getPixel(1, 1))
        assertEquals(Color.BLUE, assetsB.bitmap(ref)!!.getPixel(1, 1))
    }

    @Test fun compiledPngRetainsItsOwnPaddingAndDraws() {
        val data = png(10, 8, Color.CYAN)
        val compiled = bytes {
            write(data, 0, 33) // PNG signature and IHDR.
            chunk("npTc", ByteBuffer.allocate(32 + 4 * 5).order(ByteOrder.BIG_ENDIAN).apply {
                put(0).put(2).put(2).put(1)
                putInt(0).putInt(0)
                putInt(2).putInt(3).putInt(1).putInt(4)
                putInt(0)
                putInt(0).putInt(10).putInt(0).putInt(8).putInt(1)
            }.array())
            write(data, 33, data.size - 33)
        }
        val file = temp.newFile("compiled.9.png").apply { writeBytes(compiled) }
        val loader = BitmapLoader(DirectoryAssetSource(file.parentFile!!), 100, 100)
        val bitmap = loader.decodePatch(file.name)!!
        assertNotNull(bitmap.ninePatchChunk)
        val drawable = NinePatchFactory.create(bitmap)!!
        val padding = Rect()
        assertTrue(drawable.getPadding(padding))
        assertEquals(Rect(2, 1, 3, 4), padding)
        val output = Bitmap.createBitmap(20, 16, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 20, 16)
        drawable.draw(Canvas(output))
        assertEquals(Color.CYAN, output.getPixel(19, 15))
    }

    @Test fun apngFollowsFrameTimingAndLoops() {
        val file = temp.newFile("motion.png").apply { writeBytes(apng()) }
        val loader = BitmapLoader(DirectoryAssetSource(file.parentFile!!), 100, 100)
        val layer = ApngLayer.open(loader, file.name, 4, 4, FitMode.FIT, 4096)!!
        val output = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, 4f, 4f)
        layer.draw(canvas, rect, 0)
        assertEquals(Color.RED, output.getPixel(2, 2))
        layer.draw(canvas, rect, 100)
        assertEquals(Color.BLUE, output.getPixel(2, 2))
        assertEquals(Color.RED, output.getPixel(0, 0))
        layer.draw(canvas, rect, 200)
        assertEquals(Color.RED, output.getPixel(2, 2))
    }

    private fun apng(): ByteArray = bytes {
        writeLong(-8552249625308161526L)
        chunk("IHDR", header(4, 4))
        chunk("acTL", bytes { writeInt(2); writeInt(0) })
        chunk("fcTL", control(0, 4, 4, 0, 0))
        chunk("IDAT", pixels(4, 4, Color.RED))
        chunk("fcTL", control(1, 2, 2, 1, 1))
        chunk("fdAT", bytes { writeInt(2); write(pixels(2, 2, Color.BLUE)) })
        chunk("IEND", ByteArray(0))
    }

    private fun control(sequence: Int, w: Int, h: Int, x: Int, y: Int): ByteArray = bytes {
        writeInt(sequence)
        writeInt(w)
        writeInt(h)
        writeInt(x)
        writeInt(y)
        writeShort(1)
        writeShort(10)
        writeByte(0)
        writeByte(0)
    }

    private fun png(w: Int, h: Int, color: Int): ByteArray = bytes {
        writeLong(-8552249625308161526L)
        chunk("IHDR", header(w, h))
        chunk("IDAT", pixels(w, h, color))
        chunk("IEND", ByteArray(0))
    }

    private fun header(w: Int, h: Int): ByteArray = bytes {
        writeInt(w)
        writeInt(h)
        write(byteArrayOf(8, 6, 0, 0, 0))
    }

    private fun pixels(w: Int, h: Int, color: Int): ByteArray {
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { deflater ->
            repeat(h) {
                deflater.write(0)
                repeat(w) {
                    deflater.write(Color.red(color))
                    deflater.write(Color.green(color))
                    deflater.write(Color.blue(color))
                    deflater.write(Color.alpha(color))
                }
            }
        }
        return compressed.toByteArray()
    }

    private fun DataOutputStream.chunk(name: String, data: ByteArray) {
        val type = name.toByteArray(Charsets.US_ASCII)
        writeInt(data.size)
        write(type)
        write(data)
        writeInt(CRC32().apply { update(type); update(data) }.value.toInt())
    }

    private inline fun bytes(action: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().let { buffer ->
            DataOutputStream(buffer).use(action)
            buffer.toByteArray()
        }

    @Test fun kmeerBlurSamplesTheEncodedAxesAndReusesCacheAcrossTargets() {
        val root = temp.newFolder()
        File(root, "blur.png").writeBytes(png(129, 81, Color.MAGENTA))
        val assets = RenderAssets(RuntimeEnvironment.getApplication(), DirectoryAssetSource(root))
        val small = assets.bitmap("blur.png", 20, 10, FitMode.FIT, 0f, BlurMode.KMEER)!!
        val large = assets.bitmap("blur.png", 400, 700, FitMode.FILL, 0f, BlurMode.KMEER)!!
        assertEquals(16, small.width)
        assertEquals(10, small.height)
        assertSame(small, large)
        assertNotSame(small, assets.bitmap("blur.png", 20, 10, FitMode.FIT, 0f))
    }

    @Test fun kmeerBlurKeepsRadius25OnSmallSamples() {
        val source = Bitmap.createBitmap(64, 8, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            Canvas(this).drawRect(32f, 0f, 64f, 8f, android.graphics.Paint().apply { color = Color.WHITE })
        }
        val root = temp.newFolder()
        File(root, "stripe.png").outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val assets = RenderAssets(RuntimeEnvironment.getApplication(), DirectoryAssetSource(root))
        val bitmap = assets.bitmap("stripe.png", 100, 100, FitMode.FIT, 0f, BlurMode.KMEER)!!
        assertEquals(8, bitmap.width)
        assertEquals(1, bitmap.height)
        // Three radius-25 passes over a clamped 4 black / 4 white pixel row.
        val expected = intArrayOf(126, 126, 126, 126, 127, 127, 127, 127)
        assertArrayEquals(expected, IntArray(8) { Color.red(bitmap.getPixel(it, 0)) })
    }

    @Test fun unavailablePreferredImageFallsThroughCorruptQhdToFhdAndHd() {
        val root = temp.newFolder()
        File(root, "qhd.png").writeText("broken")
        File(root, "fhd.png").writeBytes(png(16, 12, Color.CYAN))
        File(root, "hd.png").writeBytes(png(10, 8, Color.YELLOW))
        val assets = RenderAssets(RuntimeEnvironment.getApplication(), DirectoryAssetSource(root))
        val ref = io.github.kazewwk.kmeext.render.asset.AssetRef(
            hd = "hd.png", fhd = "fhd.png", qhd = "qhd.png",
            preferred = io.github.kazewwk.kmeext.render.asset.AssetTier.QHD,
        )
        assertEquals(Color.CYAN, assets.bitmap(ref)!!.getPixel(0, 0))
        File(root, "fhd.png").delete()
        assertEquals(Color.YELLOW, assets.bitmap(ref)!!.getPixel(0, 0))
    }
}
