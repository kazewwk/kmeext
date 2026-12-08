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

    internal fun decrypt(bytes: ByteArray, key: ByteArray, offset: Int): ByteArray {
        val count = pageCount(bytes.size - offset)
        val plain = ByteArray(count * PAGE_SIZE)
        decrypt(count, key, { start, page ->
            bytes.copyInto(page, startIndex = offset + start, endIndex = offset + start + PAGE_SIZE)
        }) { index, page -> page.copyInto(plain, index * PAGE_SIZE) }
        return plain
    }

    internal fun decrypt(file: RandomAccessInput, key: ByteArray, offset: Int, output: OutputStream) {
        val count = pageCount((file.size - offset).toInt())
        decrypt(count, key, { start, page -> file.readFully(offset.toLong() + start, page) }) { _, page ->
            output.write(page)
        }
    }

    private fun decrypt(
        pageCount: Int,
        key: ByteArray,
        readPage: (Int, ByteArray) -> Unit,
        writePage: (Int, ByteArray) -> Unit,
    ) {
        checkFormat(key.size == 64) { "Realm requires a 64-byte key" }
        val plain = ByteArray(PAGE_SIZE)
        val empty = ByteArray(PAGE_SIZE)
        val metadata = ByteArray(PAGE_SIZE)
        val source = ByteBuffer.wrap(metadata).order(ByteOrder.LITTLE_ENDIAN)
        val encrypted = ByteArray(PAGE_SIZE)
        val aesKey = SecretKeySpec(key, 0, 32, "AES")
        val mac = Mac.getInstance("HmacSHA224")
        mac.init(SecretKeySpec(key, 32, 32, "HmacSHA224"))
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        val iv = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)

        for (page in 0 until pageCount) {
            val group = page / (GROUP_SIZE - 1)
            val withinGroup = page % (GROUP_SIZE - 1)
            if (withinGroup == 0) readPage(group * GROUP_SIZE * PAGE_SIZE, metadata)
            val entry = withinGroup * 64
            val current = source.getInt(entry)
            if (current == 0) {
                checkFormat(page != 0) { "Decrypted Realm lacks the T-DB header" }
                writePage(page, empty)
                continue
            }
            readPage((page + group + 1) * PAGE_SIZE, encrypted)
            val digest = mac.doFinal(encrypted)
            val previous = source.getInt(entry + 32)
            val counter = when {
                MessageDigest.isEqual(digest, metadata.copyOfRange(entry + 4, entry + 32)) -> current
                previous != 0 && MessageDigest.isEqual(digest, metadata.copyOfRange(entry + 36, entry + 64)) -> previous
                else -> throw KmeerFormatException("Realm HMAC authentication failed on logical page $page")
            }
            val plainAt = page * PAGE_SIZE
            iv.putInt(0, counter).putLong(4, plainAt.toLong())
            cipher.init(Cipher.DECRYPT_MODE, aesKey, IvParameterSpec(iv.array()))
            cipher.doFinal(encrypted, 0, PAGE_SIZE, plain, 0)
            if (page == 0) {
                checkFormat(String(plain, 16, 4, Charsets.US_ASCII) == "T-DB") { "Decrypted Realm lacks the T-DB header" }
            }
            writePage(page, plain)
        }
    }
}
