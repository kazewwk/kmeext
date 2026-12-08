package io.github.kazewwk.kmeext.kmeer

import java.io.DataInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** A Realm resource is already in memory; a DIY resource is owned by the import staging directory. */
internal class KmeerAsset private constructor(private val data: ByteArray?, private val file: Path?) {
    constructor(data: ByteArray) : this(data, null)
    constructor(file: Path) : this(null, file)

    val size: Long = data?.size?.toLong() ?: Files.size(requireNotNull(file))

    fun open(): InputStream = data?.inputStream() ?: Files.newInputStream(requireNotNull(file))

    internal val filePath: Path? get() = file

    fun bytes(): ByteArray = data ?: Files.readAllBytes(requireNotNull(file))

    fun media(): Media? = Media.detect(data ?: open().use { input ->
        ByteArray(minOf(size, 16).toInt()).also { DataInputStream(input).readFully(it) }
    })

    fun digest(): String {
        if (data != null) return KmeerAssets.hash(data)
        val hash = MessageDigest.getInstance("SHA-256")
        open().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return hash.digest().toHexString()
    }
}
