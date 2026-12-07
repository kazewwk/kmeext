package io.github.kazewwk.kmeext.kmeer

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
        checkFormat(key.size == 64) { "Realm requires a 64-byte key" }
        val pageCount = pageCount(bytes.size - offset)
        val plain = ByteArray(pageCount * PAGE_SIZE)
        val source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val aesKey = SecretKeySpec(key, 0, 32, "AES")
        val mac = Mac.getInstance("HmacSHA224")
        mac.init(SecretKeySpec(key, 32, 32, "HmacSHA224"))
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        val iv = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)

        for (page in 0 until pageCount) {
            val group = page / (GROUP_SIZE - 1)
            val entry = offset + group * GROUP_SIZE * PAGE_SIZE + page % (GROUP_SIZE - 1) * 64
            val current = source.getInt(entry)
            if (current == 0) continue // Realm's uninitialized page marker
            val encryptedAt = offset + (page + group + 1) * PAGE_SIZE
            mac.update(bytes, encryptedAt, PAGE_SIZE)
            val digest = mac.doFinal()
            val previous = source.getInt(entry + 32)
            val counter = when {
                MessageDigest.isEqual(digest, bytes.copyOfRange(entry + 4, entry + 32)) -> current
                previous != 0 && MessageDigest.isEqual(digest, bytes.copyOfRange(entry + 36, entry + 64)) -> previous
                else -> throw KmeerFormatException("Realm HMAC authentication failed on logical page $page")
            }
            val plainAt = page * PAGE_SIZE
            iv.putInt(0, counter).putLong(4, plainAt.toLong())
            cipher.init(Cipher.DECRYPT_MODE, aesKey, IvParameterSpec(iv.array()))
            cipher.doFinal(bytes, encryptedAt, PAGE_SIZE, plain, plainAt)
        }
        checkFormat(String(plain, 16, 4, Charsets.US_ASCII) == "T-DB") { "Decrypted Realm lacks the T-DB header" }
        return plain
    }
}
