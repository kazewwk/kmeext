package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.kmeer.KmeerStringCodec
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.imageio.ImageIO

internal val kmeerModules = listOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine")
internal val kmeerPreview = kmeerPng(0)

internal fun kmeerPng(rgb: Int): ByteArray = ByteArrayOutputStream().use { output ->
    val image = BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, rgb) }
    ImageIO.write(image, "png", output)
    output.toByteArray()
}

internal fun cmoFixture(looseIcon: String? = null, host: String = "flan"): ByteArray {
    val realm = KmeerRealmFixture()
    val themeInfo = "主题名称=测试主题\n宿主模块=$host\n主页宿主=flower\n聊天宿主=rabbit\n侧栏宿主=ccon"
    val settings = linkedMapOf("style_info" to KmeerStringCodec.encode(themeInfo.toByteArray()), "test_unknown" to "1")
    if (looseIcon != null) settings["home_top_ico_logo"] = looseIcon
    val strings = realm.table(settings.size, listOf("id", "content"), longArrayOf(2, 2),
        realm.blobs(settings.keys.map { it.toByteArray() + 0 }),
        realm.blobs(settings.values.map { it.toByteArray() + 0 }))
    val images = realm.table(0, listOf("id"), longArrayOf(2))
    val envelope = realm.envelope(mapOf("AobaString" to strings, "AobaImage" to images))
    val prefix = byteArrayOf(0x10, 0x3e, 3, 3, 0x1e, 0, 0, 0x31, 0x55, 0x58, 0x30, 2)
    return kmeerPreview + prefix + envelope
}

internal fun adaptationFixture(file: File, rgb: Int = 0) {
    val realm = KmeerRealmFixture()
    val ids = kmeerModules.map { "home_main_bg_1" } + listOf("home_main_bg_1", "account_only", "tao_zi")
    val modules = kmeerModules + List(3) { "usagi" }
    val pngs = kmeerModules.mapIndexed { i, _ -> kmeerPng(rgb + i) } + List(3) { byteArrayOf(0x7f) }
    val images = realm.table(ids.size, listOf("id", "kmmod", "hdData", "k2"), longArrayOf(2, 2, 4, 4),
        realm.strings(ids), realm.strings(modules), realm.blobs(pngs),
        realm.blobs(kmeerModules.map { null } + listOf(byteArrayOf(1), byteArrayOf(2), null)))
    val accounts = realm.table(1, listOf("k0"), longArrayOf(4), realm.blobs(listOf(byteArrayOf(0x7f))))
    val strings = realm.table(1, listOf("k1"), longArrayOf(4), realm.blobs(listOf(byteArrayOf(0x7f))))
    ZipOutputStream(file.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("assets/lolita"))
        zip.write(realm.envelope(mapOf("AobaImage" to images, "AobaData" to accounts, "AobaString" to strings)))
        zip.closeEntry()
    }
}

/** Writes fixture rows into one Realm data page with an authenticated envelope. */
private class KmeerRealmFixture {
    private val page = ByteBuffer.allocate(4096).order(LITTLE_ENDIAN).apply { position(24) }

    private fun node(flags: Int, count: Int, body: ByteArray): Long {
        val offset = page.position()
        page.putInt(0x41414141).put(flags.toByte()).put((count ushr 16).toByte())
            .put((count ushr 8).toByte()).put(count.toByte()).put(body)
        while (page.position() % 8 != 0) page.put(0)
        return offset.toLong()
    }

    private fun longs(flags: Int, vararg values: Long): Long {
        val body = ByteBuffer.allocate(values.size * Long.SIZE_BYTES).order(LITTLE_ENDIAN)
        values.forEach(body::putLong)
        return node(flags or 7, values.size, body.array())
    }

    fun strings(values: List<String>): Long {
        val width = 16
        val body = ByteArray(values.size * width)
        values.forEachIndexed { index, value ->
            val bytes = value.toByteArray()
            require(bytes.size < width)
            bytes.copyInto(body, index * width)
            body[(index + 1) * width - 1] = (width - 1 - bytes.size).toByte()
        }
        return node(0x0d, values.size, body)
    }

    fun blobs(values: List<ByteArray?>): Long =
        longs(0x60, *values.map { bytes -> bytes?.let { node(0x10, it.size, it) } ?: 0L }.toLongArray())

    fun table(rows: Int, columns: List<String>, types: LongArray, vararg fields: Long): Long {
        val spec = longs(0x40, longs(0, *types), strings(columns), longs(0, *LongArray(columns.size)),
            0, 0, longs(0, *LongArray(columns.size) { it.toLong() }))
        val cluster = longs(0x40, (rows.toLong() shl 1) or 1, *fields)
        return longs(0x40, spec, 0, cluster)
    }

    fun envelope(tables: Map<String, Long>): ByteArray {
        val metadata = table(1, listOf("version"), longArrayOf(0), longs(0, 1))
        val names = strings(listOf("metadata") + tables.keys)
        val refs = longs(0x40, metadata, *tables.values.toLongArray())
        val root = longs(0x40, names, refs, ((page.position() + 32L) shl 1) or 1)
        page.putLong(0, root).put(20, 23)
        "T-DB".toByteArray().copyInto(page.array(), 16)

        val key = ByteArray(64) { it.toByte() }
        val counter = 7
        val iv = ByteBuffer.allocate(16).order(LITTLE_ENDIAN).putInt(counter).array()
        val encrypted = Cipher.getInstance("AES/CBC/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.copyOf(32), "AES"), IvParameterSpec(iv))
            doFinal(page.array())
        }
        val digest = Mac.getInstance("HmacSHA224").run {
            init(SecretKeySpec(key.copyOfRange(32, 64), "HmacSHA224"))
            doFinal(encrypted)
        }
        val authentication = ByteBuffer.allocate(page.capacity()).order(LITTLE_ENDIAN).putInt(counter).put(digest).array()
        return key + authentication + encrypted
    }
}
