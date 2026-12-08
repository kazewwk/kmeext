package io.github.kazewwk.kmeext.render.asset

import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Where render components read theme assets from.
 *
 * In the host process the engine implements this over the bundle's file descriptor (assets are STORED
 * entries, so each one is a byte range of the bundle). The manager's preview uses [DirectoryAssetSource].
 * Paths are whatever the engine hands over (normally `assets/...` already resolved by the bundle).
 */
interface AssetSource {
    /** A fresh stream over the asset, or null when it does not exist. The caller closes it. */
    fun open(path: String): InputStream?

    /** The asset as a byte range of a file, or null when it is not available that way. The caller closes it. */
    fun openFd(path: String): AssetFd?

    fun exists(path: String): Boolean

    /** Source provenance survives content-addressing when an asset is written to a bundle. */
    fun isKmeerArtwork(path: String): Boolean = path.startsWith("assets/kmeer/")
}

/**
 * A byte range of a file: an asset stored uncompressed inside the bundle, or a whole file.
 *
 * [close] releases [pfd] only when this object owns it ([ownsFd]); the bundle's descriptor is shared and
 * owned by the engine.
 */
class AssetFd(
    val pfd: ParcelFileDescriptor,
    val offset: Long,
    length: Long,
    private val ownsFd: Boolean = true,
) : Closeable {

    init { require(offset >= 0) }

    /** Length of the range; a negative input means "to the end of the file". */
    val length: Long = if (length >= 0) length else maxOf(0L, pfd.statSize - offset)

    val fileDescriptor: FileDescriptor get() = pfd.fileDescriptor

    /** A duplicate descriptor the caller owns (for APIs that close what they are given). */
    fun dup(): ParcelFileDescriptor = ParcelFileDescriptor.dup(pfd.fileDescriptor)

    /**
     * A stream over the range. Uses positional reads on a duplicated descriptor, so concurrent streams over
     * the same bundle never disturb each other's (shared) file offset.
     */
    fun openStream(): InputStream = RangeInputStream(dup(), offset, this.length)

    /** Map exactly this range without changing the shared descriptor position. */
    internal fun mapReadOnly(): ByteBuffer =
        ParcelFileDescriptor.AutoCloseInputStream(dup()).use {
            it.channel.map(FileChannel.MapMode.READ_ONLY, offset, length)
        }

    /** Reads the whole range. For decoders that need a buffer; assets are size-limited by the manager. */
    fun readBytes(): ByteArray {
        require(length <= Int.MAX_VALUE) { "asset too large: $length" }
        val out = ByteArray(length.toInt())
        openStream().use { s ->
            var read = 0
            while (read < out.size) {
                val n = s.read(out, read, out.size - read)
                if (n < 0) throw IOException("short asset: $read of ${out.size}")
                read += n
            }
        }
        return out
    }

    override fun close() {
        if (ownsFd) {
            try {
                pfd.close()
            } catch (_: IOException) {
            }
        }
    }
}

/** Positional, bounded reads over a descriptor it owns. */
internal class RangeInputStream(
    private val owned: ParcelFileDescriptor,
    private val start: Long,
    private val length: Long,
) : InputStream() {
    private val stream = ParcelFileDescriptor.AutoCloseInputStream(owned)
    private val channel: FileChannel = stream.channel
    private var pos = 0L
    private var mark = 0L
    private val one = ByteArray(1)

    override fun read(): Int {
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val remaining = length - pos
        if (remaining <= 0) return -1
        val want = minOf(len.toLong(), remaining).toInt()
        val n = channel.read(ByteBuffer.wrap(b, off, want), start + pos)
        if (n <= 0) return -1
        pos += n
        return n
    }

    override fun skip(n: Long): Long {
        if (n <= 0) return 0
        val step = minOf(n, length - pos)
        pos += step
        return step
    }

    override fun available(): Int = minOf(Int.MAX_VALUE.toLong(), length - pos).toInt()

    override fun markSupported(): Boolean = true

    override fun mark(readlimit: Int) {
        mark = pos
    }

    override fun reset() {
        pos = mark
    }

    override fun close() {
        stream.close()
    }
}

/**
 * Assets read from a directory: the manager's preview, the debug lab and tests.
 * Paths are relative to [root]; anything resolving outside it is treated as missing.
 */
class DirectoryAssetSource(root: File) : AssetSource {
    private val root: File = root.canonicalFile

    fun resolve(path: String): File? {
        val clean = path
        if (clean.isEmpty() || File(clean).isAbsolute) return null
        val f = try {
            File(root, clean).canonicalFile
        } catch (_: IOException) {
            return null
        }
        val rootPath = root.path.trimEnd(File.separatorChar) + File.separator
        return if (f.path.startsWith(rootPath) && f.isFile) f else null
    }

    override fun open(path: String): InputStream? = resolve(path)?.let {
        try {
            FileInputStream(it)
        } catch (_: IOException) {
            null
        }
    }

    override fun openFd(path: String): AssetFd? {
        val f = resolve(path) ?: return null
        return try {
            AssetFd(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY), 0L, f.length(), ownsFd = true)
        } catch (_: IOException) {
            null
        }
    }

    override fun exists(path: String): Boolean = resolve(path) != null
}
