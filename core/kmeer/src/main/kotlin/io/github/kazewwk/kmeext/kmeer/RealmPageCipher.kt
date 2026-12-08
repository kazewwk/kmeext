package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object RealmPageCipher {
    const val PAGE_SIZE = 4096
    private const val GROUP_SIZE = 65
    private const val MAX_PAGES = MAX_INPUT / PAGE_SIZE

    internal fun pageCount(encryptedSize: Int): Int {
        checkFormat(encryptedSize in (2 * PAGE_SIZE)..MAX_INPUT && encryptedSize % PAGE_SIZE == 0) {
            "Invalid Realm encrypted length or 256 MiB limit exceeded"
        }
        val physical = encryptedSize / PAGE_SIZE
        checkFormat(physical <= MAX_PAGES && physical % GROUP_SIZE != 1) {
            "Invalid Realm page count or trailing metadata-only page"
        }
        return physical - (physical + GROUP_SIZE - 1) / GROUP_SIZE
    }

    fun decrypt(encrypted: ByteArray, key: ByteArray): ByteArray = decrypt(encrypted, key, 0)

    internal fun decrypt(
        file: RandomAccessInput, key: ByteArray, offset: Int, output: OutputStream, checkpoint: () -> Unit = {},
    ) {
        val reader = pages(file, key, offset.toLong(), checkpoint)
        val page = ByteArray(PAGE_SIZE)
        for (position in 0L until reader.size step PAGE_SIZE.toLong()) {
            reader.readFully(position, page)
            if (position == 0L) checkFormat(String(page, 16, 4, Charsets.US_ASCII) == "T-DB") {
                "Decrypted Realm lacks the T-DB header"
            }
            output.write(page)
        }
    }

    internal fun decrypt(bytes: ByteArray, key: ByteArray, offset: Int, checkpoint: () -> Unit = {}): ByteArray {
        val reader = pages(KmeerArrayInput(bytes), key, offset.toLong(), checkpoint)
        return reader.read(0, reader.size.toInt()).also {
            checkFormat(String(it, 16, 4, Charsets.US_ASCII) == "T-DB") { "Decrypted Realm lacks the T-DB header" }
        }
    }

    /** Authenticate and decrypt only the addressed pages. The enclosing input owns the file. */
    internal fun pages(input: RandomAccessInput, key: ByteArray, offset: Long, checkpoint: () -> Unit = {}): RandomAccessInput {
        checkFormat(key.size == 64 && input.size - offset <= MAX_INPUT) { "Invalid Realm encrypted length or key" }
        val count = pageCount((input.size - offset).toInt())
        return object : RandomAccessInput {
            override val size = count.toLong() * PAGE_SIZE
            private val aesKey = SecretKeySpec(key, 0, 32, "AES")
            private val mac = Mac.getInstance("HmacSHA224").apply {
                init(SecretKeySpec(key, 32, 32, "HmacSHA224"))
            }
            private val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            private val iv = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            private val cache = LinkedHashMap<Int, ByteArray>(8, .75f, true)

            private fun readPage(page: Int): ByteArray {
                checkpoint()
                val group = page / (GROUP_SIZE - 1)
                val entry = input.read(offset + group * GROUP_SIZE.toLong() * PAGE_SIZE + page % (GROUP_SIZE - 1) * 64L, 64)
                val metadata = ByteBuffer.wrap(entry).order(ByteOrder.LITTLE_ENDIAN)
                val current = metadata.getInt(0)
                if (current == 0) return ByteArray(PAGE_SIZE)
                val encrypted = input.read(offset + (page + group + 1L) * PAGE_SIZE, PAGE_SIZE)
                val digest = mac.doFinal(encrypted)
                val previous = metadata.getInt(32)
                val counter = when {
                    MessageDigest.isEqual(digest, entry.copyOfRange(4, 32)) -> current
                    previous != 0 && MessageDigest.isEqual(digest, entry.copyOfRange(36, 64)) -> previous
                    else -> throw KmeerFormatException("Realm HMAC authentication failed on logical page $page")
                }
                iv.putInt(0, counter).putLong(4, page.toLong() * PAGE_SIZE)
                cipher.init(Cipher.DECRYPT_MODE, aesKey, IvParameterSpec(iv.array()))
                return cipher.doFinal(encrypted)
            }

            override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
                checkFormat(position in 0L..size && length.toLong() <= size - position) { "Truncated Realm data" }
                var done = 0
                while (done < length) {
                    val at = (position + done).toInt()
                    val pageIndex = at / PAGE_SIZE
                    val start = at % PAGE_SIZE
                    val page = cache[pageIndex] ?: readPage(pageIndex).also {
                        if (cache.size == 8) cache.remove(cache.keys.first())
                        cache[pageIndex] = it
                    }
                    val count = minOf(length - done, PAGE_SIZE - start)
                    page.copyInto(buffer, offset + done, start, start + count)
                    done += count
                }
            }

            override fun close() = Unit
        }
    }
}
