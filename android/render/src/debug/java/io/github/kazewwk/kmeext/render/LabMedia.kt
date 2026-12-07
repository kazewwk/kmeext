package io.github.kazewwk.kmeext.render

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File

internal object LabMedia {
    fun writeGif(file: File) {
        val gif = ByteArrayOutputStream()
        fun bytes(vararg values: Int) { for (value in values) gif.write(value) }
        gif.write("GIF89a".toByteArray(Charsets.US_ASCII))
        val side = 32
        bytes(side, 0, side, 0, 0x81, 0, 0, 35, 58, 113, 245, 148, 173, 117, 188, 249, 255, 226, 170)
        bytes(0x21, 0xff, 11)
        gif.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        bytes(3, 1, 0, 0, 0)
        repeat(10) { frame ->
            bytes(0x21, 0xf9, 4, 0, 9, 0, 0, 0, 0x2c, 0, 0, 0, 0, side, 0, side, 0, 0, 2)
            val blocks = ByteArrayOutputStream()
            var bits = 0
            var count = 0
            fun code(code: Int) {
                bits = bits or (code shl count)
                count += 3
                if (count >= 8) {
                    blocks.write(bits)
                    bits = bits ushr 8
                    count -= 8
                }
            }
            for (y in 0 until side) for (x in 0 until side) {
                code(4) // Keep the code width constant by resetting the tiny dictionary.
                val dx = x - 5 - 2 * frame
                val dy = y - 16
                code(if (dx * dx + dy * dy < 34) 3 else (x / 8 + y / 8) % 3)
            }
            code(5)
            if (count > 0) blocks.write(bits)
            val data = blocks.toByteArray()
            var offset = 0
            while (offset < data.size) {
                val size = minOf(255, data.size - offset)
                gif.write(size)
                gif.write(data, offset, size)
                offset += size
            }
            gif.write(0)
        }
        gif.write(0x3b)
        file.writeBytes(gif.toByteArray())
    }

    /** A small generated AVC loop; devices without an AVC encoder keep the poster. */
    fun writeVideo(file: File): Boolean {
        if (file.isFile && file.length() > 0) return true
        val side = 128
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var track = -1
        val temp = File(file.parentFile, "${file.name}.tmp")
        return try {
            val encoder = MediaCodec.createEncoderByType(mime).also { codec = it }
            val writer = MediaMuxer(temp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val format = MediaFormat.createVideoFormat(mime, side, side).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 180_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 20)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val info = MediaCodec.BufferInfo()
            var frame = 0
            var finished = false
            val deadline = android.os.SystemClock.uptimeMillis() + 3500
            while (!finished && android.os.SystemClock.uptimeMillis() < deadline) {
                if (frame <= 40) {
                    val input = encoder.dequeueInputBuffer(3000)
                    if (input >= 0) {
                        val end = frame == 40
                        if (!end) {
                            val image = checkNotNull(encoder.getInputImage(input))
                            val planes = image.planes
                            for (p in planes.indices) {
                                val plane = planes[p]
                                val size = if (p == 0) side else side / 2
                                val buffer = plane.buffer
                                for (y in 0 until size) for (x in 0 until size) {
                                    val value = if (p == 0) 56 + (x + y + frame * 5) % 140 else if (p == 1) 85 else 169
                                    buffer.put(y * plane.rowStride + x * plane.pixelStride, value.toByte())
                                }
                            }
                        }
                        encoder.queueInputBuffer(input, 0, if (end) 0 else side * side * 3 / 2, frame * 50_000L,
                            if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        frame++
                    }
                }
                val result = encoder.dequeueOutputBuffer(info, 3000)
                if (result == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = writer.addTrack(encoder.outputFormat)
                    writer.start()
                } else if (result >= 0) {
                    if (track >= 0 && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        writer.writeSampleData(track, checkNotNull(encoder.getOutputBuffer(result)), info)
                    }
                    encoder.releaseOutputBuffer(result, false)
                    finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                }
            }
            if (track >= 0) writer.stop()
            finished && temp.renameTo(file)
        } catch (e: Exception) {
            RenderLog.w("Render Lab video encoder unavailable", e)
            false
        } finally {
            codec?.release()
            muxer?.release()
            temp.delete()
        }
    }
}
