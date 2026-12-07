package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import io.github.kazewwk.kmeext.render.bitmap.BitmapLoader
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.roundToInt

/** Android's static PNG decoder also decodes each reconstructed APNG frame. */
internal class ApngLayer private constructor(
    override val width: Int,
    override val height: Int,
    private val frames: Array<Bitmap>,
    private val ends: LongArray,
    private val plays: Long,
) : AnimatedLayer {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun setRunning(value: Boolean) = Unit

    override fun draw(canvas: Canvas, dest: RectF, elapsedMs: Long) {
        val duration = ends.last()
        val time = if (plays > 0 && elapsedMs / duration >= plays) duration - 1 else elapsedMs % duration
        val index = ends.binarySearch(time + 1)
        canvas.drawBitmap(frames[if (index >= 0) index else -index - 1], null, dest, paint)
    }

    companion object {
        private const val PNG_SIGNATURE = -8552249625308161526L
        private const val IHDR = 0x49484452
        private const val ACTL = 0x6163544c
        private const val FCTL = 0x6663544c
        private const val FDAT = 0x66644154
        private const val IDAT = 0x49444154
        private const val IEND = 0x49454e44
        private val ancillary = intArrayOf(
            0x504c5445, // PLTE
            0x74524e53, // tRNS
            0x67414d41, // gAMA
            0x73524742, // sRGB
            0x6348524d, // cHRM
            0x69434350, // iCCP
            0x73424954, // sBIT
        )

        fun open(loader: BitmapLoader, path: String, w: Int, h: Int, mode: FitMode, memoryBytes: Int): ApngLayer? =
            loader.openStream(path)?.use { stream ->
                val input = DataInputStream(BufferedInputStream(stream))
                if (input.readLong() != PNG_SIGNATURE || input.readInt() != 13 || input.readInt() != IHDR) return null
                val header = ByteArray(13).also { input.readFully(it) }
                input.readInt()
                val dimensions = ByteBuffer.wrap(header)
                val width = dimensions.int
                val height = dimensions.int
                if (width <= 0 || height <= 0) return null
                parse(input, header, width, height, loader.maxPixels, w, h, mode, memoryBytes)
            }

        private fun parse(input: DataInputStream, header: ByteArray, width: Int, height: Int, maxPixels: Long,
            targetWidth: Int, targetHeight: Int, mode: FitMode, memoryBytes: Int): ApngLayer? {
            val sharedChunks = ArrayList<Pair<Int, ByteArray>>()
            var compositor: Compositor? = null
            var frame: Frame? = null
            var count = 0
            var plays = 0L
            var seen = 0
            while (true) {
                val length = input.readInt()
                val type = input.readInt()
                if (length < 0 || length > 32 * 1024 * 1024) return null
                when (type) {
                    IDAT -> if (compositor == null) return null // A still PNG.
                    ACTL -> if (length != 8 || compositor != null) return null
                    FCTL -> if (length != 26 || compositor == null || seen >= count) return null
                    FDAT -> if (length < 4 || frame == null) return null
                }
                val relevant = type == ACTL || type == FCTL || type == FDAT || type == IDAT || type in ancillary
                if (!relevant && type != IEND) {
                    input.skipN(length + 4)
                    continue
                }
                val payload = ByteArray(length).also { input.readFully(it) }
                input.readInt() // Frame PNGs are written with their own CRCs.
                when (type) {
                    ACTL -> {
                        val info = ByteBuffer.wrap(payload)
                        count = info.int
                        plays = info.int.toLong() and 0xffffffffL
                        if (count !in 2..10_000) return null
                        // Keep the predecoded loop within the bitmap budget. Sample long sequences in time.
                        val stride = (count + 239) / 240
                        val kept = (count + stride - 1) / stride
                        val perFrame = minOf(maxPixels, (memoryBytes.toLong() / 4 / (kept + 2)).coerceAtLeast(1))
                        val size = DecodeMath.targetSize(width, height, targetWidth, targetHeight, mode, perFrame)
                        compositor = Compositor(width, height, DecodeMath.width(size), DecodeMath.height(size), stride)
                    }
                    FCTL -> {
                        val painter = compositor ?: return null
                        frame?.let { if (!painter.compose(it, seen++)) return null }
                        frame = Frame.create(payload, header, sharedChunks, width, height) ?: return null
                    }
                    IDAT -> frame?.add(payload, 0)
                    FDAT -> frame?.add(payload, 4)
                    IEND -> {
                        val painter = compositor ?: return null
                        val last = frame ?: return null
                        if (!painter.compose(last, seen++) || seen != count || painter.frames.isEmpty()) return null
                        return ApngLayer(width, height, painter.frames.toTypedArray(), painter.ends.toLongArray(), plays)
                    }
                    else -> if (frame == null) sharedChunks.add(type to payload)
                }
            }
        }

        private fun DataInputStream.skipN(count: Int) {
            var remaining = count
            while (remaining > 0) {
                val skipped = skipBytes(remaining)
                if (skipped == 0) { readByte(); remaining-- } else remaining -= skipped
            }
        }

        private class Frame(
            val width: Int, val height: Int, val x: Int, val y: Int,
            val duration: Long, val dispose: Int, val blend: Int,
            private val data: ByteArrayOutputStream,
            private val stream: DataOutputStream,
        ) {
            fun add(chunk: ByteArray, offset: Int) = stream.writeChunk(IDAT, chunk, offset)

            fun decode(sample: Int): Bitmap? {
                stream.writeChunk(IEND, EMPTY, 0)
                val png = data.toByteArray()
                val options = BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false }
                return BitmapFactory.decodeByteArray(png, 0, png.size, options)
            }

            companion object {
                private val EMPTY = ByteArray(0)

                fun create(control: ByteArray, header: ByteArray, shared: List<Pair<Int, ByteArray>>,
                    canvasWidth: Int, canvasHeight: Int): Frame? {
                    val info = ByteBuffer.wrap(control)
                    info.int // APNG sequence number.
                    val w = info.int
                    val h = info.int
                    val x = info.int
                    val y = info.int
                    val numerator = info.short.toInt() and 0xffff
                    val denominator = (info.short.toInt() and 0xffff).let { if (it == 0) 100 else it }
                    val dispose = info.get().toInt()
                    val blend = info.get().toInt()
                    if (w <= 0 || h <= 0 || x < 0 || y < 0 || x > canvasWidth - w || y > canvasHeight - h ||
                        dispose !in 0..2 || blend !in 0..1) return null
                    val data = ByteArrayOutputStream()
                    val stream = DataOutputStream(data)
                    stream.writeLong(PNG_SIGNATURE)
                    val frameHeader = header.clone()
                    ByteBuffer.wrap(frameHeader).putInt(w).putInt(h)
                    stream.writeChunk(IHDR, frameHeader, 0)
                    for ((type, value) in shared) stream.writeChunk(type, value, 0)
                    return Frame(w, h, x, y, (1000L * numerator / denominator).coerceAtLeast(10), dispose, blend, data, stream)
                }
            }
        }

        private fun DataOutputStream.writeChunk(type: Int, bytes: ByteArray, offset: Int) {
            writeInt(bytes.size - offset)
            writeInt(type)
            write(bytes, offset, bytes.size - offset)
            val crc = CRC32()
            crc.update(type ushr 24)
            crc.update(type ushr 16)
            crc.update(type ushr 8)
            crc.update(type)
            crc.update(bytes, offset, bytes.size - offset)
            writeInt(crc.value.toInt())
        }

        private class Compositor(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int, private val stride: Int) {
            val frames = ArrayList<Bitmap>()
            val ends = ArrayList<Long>()
            private val scaleX = width.toFloat() / sourceWidth
            private val scaleY = height.toFloat() / sourceHeight
            private val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            private val canvas = Canvas(output)
            private var saved: Bitmap? = null
            private val region = RectF()
            private val source = PorterDuffXfermode(PorterDuff.Mode.SRC)
            private val clear = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            private var duration = 0L

            fun compose(frame: Frame, index: Int): Boolean {
                val w = (frame.width * scaleX).roundToInt().coerceAtLeast(1)
                val h = (frame.height * scaleY).roundToInt().coerceAtLeast(1)
                val sample = DecodeMath.sampleSize(frame.width, frame.height, w, h, FitMode.FILL,
                    (w.toLong() * h * 4).coerceAtLeast(1))
                val bitmap = frame.decode(sample) ?: return false
                val dispose = if (index == 0 && frame.dispose == 2) 1 else frame.dispose
                if (dispose == 2) {
                    val backup = saved ?: Bitmap.createBitmap(output.width, output.height, Bitmap.Config.ARGB_8888).also { saved = it }
                    paint.xfermode = source
                    Canvas(backup).drawBitmap(output, 0f, 0f, paint)
                }
                region.set(frame.x * scaleX, frame.y * scaleY, (frame.x + frame.width) * scaleX, (frame.y + frame.height) * scaleY)
                paint.xfermode = if (frame.blend == 0) source else null
                canvas.drawBitmap(bitmap, null, region, paint)
                bitmap.recycle()
                duration += frame.duration
                if (index % stride == 0) {
                    frames.add(output.copy(Bitmap.Config.ARGB_8888, false) ?: return false)
                    ends.add(duration)
                } else {
                    ends[ends.lastIndex] = duration
                }
                when (dispose) {
                    1 -> {
                        paint.xfermode = clear
                        paint.color = Color.BLACK
                        canvas.drawRect(region, paint)
                    }
                    2 -> {
                        paint.xfermode = source
                        canvas.drawBitmap(checkNotNull(saved), 0f, 0f, paint)
                    }
                }
                return true
            }
        }
    }
}
