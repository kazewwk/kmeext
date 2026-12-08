package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.imageio.ImageIO
import kotlin.test.*

class ContainerTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun exactPreviewBoundary() {
        val png = samplePng()
        val input = container(png)
        val parsed = CmoContainer.parse(input)
        assertEquals(png.size, parsed.pngLength)
        assertEquals(png.size + 76, parsed.realmOffset)
        assertContentEquals(png, parsed.preview)
        assertContentEquals(testKey, parsed.key)
        assertContentEquals(input.copyOfRange(parsed.realmOffset, input.size), parsed.encryptedRealm)
    }

    @Test
    fun exportKeyMustFitInsideKmeerScanWindow() {
        val maximumPreview = 12 * MIB - 12 - 64
        val png = samplePng()
        fun padded(size: Int) = png.copyOf(png.size - 12) +
            chunk("raNd", ByteArray(size - png.size - 12)) + chunk("IEND")

        val realm = Files.write(temporary.resolve("data.realm"), ByteArray(8192))
        val output = temporary.resolve("theme.cmo.png")
        Files.newOutputStream(output).use { CmoContainer.write(padded(maximumPreview), testKey, realm, it) }
        val container = CmoContainer.read(output)
        assertEquals(12 * MIB, container.realmOffset)
        assertContentEquals(testKey, container.key)

        val tooLarge = padded(maximumPreview + 1)
        val preflight = assertFailsWith<KmeerFormatException> { CmoContainer.validateExportPreview(tooLarge) }
        val failedOutput = ByteArrayOutputStream()
        val write = assertFailsWith<KmeerFormatException> { CmoContainer.write(tooLarge, testKey, realm, failedOutput) }
        assertEquals(preflight.message, write.message)
        assertContains(write.message.orEmpty(), "12 MiB")
        assertEquals(0, failedOutput.size())
    }

    @Test
    fun exportRejectsMarkerInPngBeforeWritingAnything() {
        val png = samplePng()
        val marker = container(png).copyOfRange(png.size, png.size + 12)
        val ambiguous = png.copyOf(png.size - 12) + chunk("raNd", marker) + chunk("IEND")
        val realm = Files.write(temporary.resolve("data.realm"), ByteArray(8192))
        val output = ByteArrayOutputStream()
        assertContains(assertFailsWith<KmeerFormatException> {
            CmoContainer.validateExportPreview(ambiguous)
        }.message.orEmpty(), "内含 Kmeer 标记")
        assertFailsWith<KmeerFormatException> { CmoContainer.write(ambiguous, testKey, realm, output) }
        assertEquals(0, output.size())
    }

    @Test
    fun iendInsideAncillaryDataDoesNotEndPreview() {
        val png = samplePng()
        val falseEnd = chunk("tEXt", chunk("IEND"))
        val built = png.copyOfRange(0, png.size - 12) + falseEnd + chunk("IEND")
        assertEquals(built.size, CmoContainer.parse(container(built)).pngLength)
    }

    @Test
    fun rejectsBadSignature() {
        val bytes = container().also { it[0] = 0 }
        assertContains(assertFailsWith<KmeerFormatException> { CmoContainer.parse(bytes) }.message!!, "signature")
    }

    @Test
    fun rejectsCrcMismatch() {
        val bytes = container().also { it[25] = (it[25].toInt() xor 1).toByte() }
        assertContains(assertFailsWith<KmeerFormatException> { CmoContainer.parse(bytes) }.message!!, "CRC")
    }

    @Test
    fun rejectsTruncatedChunk() {
        assertFailsWith<KmeerFormatException> { CmoContainer.parse(samplePng().copyOf(28)) }
    }

    @Test
    fun rejectsMissingIend() {
        val png = samplePng()
        assertFailsWith<KmeerFormatException> { PngStructure.read(png.copyOf(png.size - 12)) }
    }

    @Test
    fun rejectsDuplicateIhdr() {
        val png = samplePng()
        assertFailsWith<KmeerFormatException> { PngStructure.read(png.copyOf(33) + png.drop(8).toByteArray()) }
    }

    @Test
    fun rejectsMissingImageData() {
        assertFailsWith<KmeerFormatException> { PngStructure.read(samplePng().copyOf(33) + chunk("IEND")) }
    }

    @Test
    fun rejectsNonzeroIendLength() {
        val png = samplePng()
        assertFailsWith<KmeerFormatException> { PngStructure.read(png.copyOf(png.size - 12) + chunk("IEND", byteArrayOf(1))) }
    }

    @Test
    fun rejectsUnknownCriticalChunk() {
        val png = samplePng()
        assertFailsWith<KmeerFormatException> { PngStructure.read(png.copyOf(33) + chunk("ABCD") + png.drop(33).toByteArray()) }
    }

    @Test
    fun rejectsOutOfBoundsChunkLength() {
        val bytes = samplePng().also { it[8] = 0x7f }
        assertContains(assertFailsWith<KmeerFormatException> { PngStructure.read(bytes) }.message!!, "length")
    }

    @Test
    fun rejectsWrongCmoPrefix() {
        val png = samplePng()
        val bytes = container(png).also { it[png.size + 4] = 0 }
        assertContains(assertFailsWith<KmeerFormatException> { CmoContainer.parse(bytes) }.message!!, "prefix")
    }

    @Test
    fun rejectsTruncatedKeyAndRealm() {
        val png = samplePng()
        val input = container(png)
        assertFailsWith<KmeerFormatException> { CmoContainer.parse(input.copyOf(png.size + 60)) }
        assertFailsWith<KmeerFormatException> { CmoContainer.parse(input.copyOf(input.size - 1)) }
    }

    @Test
    fun rejectsOversizedFileBeforeReading() {
        val file = temporary.resolve("large.cmo.png")
        RandomAccessFile(file.toFile(), "rw").use { it.setLength(MAX_INPUT + 1L) }
        assertContains(assertFailsWith<KmeerFormatException> { CmoContainer.read(file) }.message!!, "256 MiB")
    }

    @Test
    fun decryptsAuthenticatedRealmThroughCmo() {
        val page = realmPage()
        val encrypted = encryptPages(listOf(page))
        val sealed = container(encrypted = encrypted)
        val inMemory = CmoContainer.parse(sealed)
        assertContentEquals(page, inMemory.decryptRealm())
        val file = Files.write(temporary.resolve("streamed.cmo.png"), sealed)
        val realm = temporary.resolve("plaintext.realm")
        val preview = Files.newOutputStream(realm).use { CmoContainer.readPayload(file, it) }
        assertContentEquals(inMemory.preview, preview)
        assertContentEquals(page, Files.readAllBytes(realm))
    }

    @Test
    fun fallsBackToPreviousAuthenticatedCounter() {
        val page = realmPage()
        assertContentEquals(page, RealmPageCipher.decrypt(encryptPages(listOf(page), previous = true), testKey))
    }

    @Test
    fun authenticatesACrossGroupOffset() {
        val first = realmPage()
        val last = ByteArray(4096) { it.toByte() }
        val encrypted = encryptPages(listOf(first) + List(63) { null } + last)
        assertContentEquals(first + ByteArray(63 * 4096) + last, RealmPageCipher.decrypt(encrypted, testKey))
    }

    @Test
    fun rejectsTamperedPageBeforeReturningPlaintext() {
        val bytes = encryptPages(listOf(realmPage(), ByteArray(4096)))
        bytes[2 * 4096] = (bytes[2 * 4096].toInt() xor 1).toByte()
        assertContains(assertFailsWith<KmeerFormatException> { RealmPageCipher.decrypt(bytes, testKey) }.message!!, "logical page 1")
    }

    @Test
    fun rejectsWrongKey() {
        val bytes = encryptPages(listOf(realmPage()))
        assertContains(assertFailsWith<KmeerFormatException> { RealmPageCipher.decrypt(bytes, ByteArray(64)) }.message!!, "HMAC")
    }

    @Test
    fun requiresDecryptedRealmHeader() {
        val bytes = encryptPages(listOf(ByteArray(4096)))
        assertContains(assertFailsWith<KmeerFormatException> { RealmPageCipher.decrypt(bytes, testKey) }.message!!, "T-DB")
    }

    @ParameterizedTest
    @CsvSource("0", "4096", "8193", "270336", "268439552")
    fun rejectsInvalidEncryptedPageCounts(bytes: Int) {
        assertFailsWith<KmeerFormatException> { RealmPageCipher.pageCount(bytes) }
    }

    @Test
    fun acceptsMaximumPageBudget() {
        assertEquals(64_527, RealmPageCipher.pageCount(MAX_INPUT))
    }
}

internal val testKey = ByteArray(64) { it.toByte() }

internal fun samplePng(sourceNinePatch: Boolean = false): ByteArray {
    val image = BufferedImage(5, 5, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(2, 2, 0xff00ffff.toInt())
    if (sourceNinePatch) {
        image.setRGB(2, 0, 0xff000000.toInt())
        image.setRGB(0, 2, 0xff000000.toInt())
    }
    return ByteArrayOutputStream().use {
        ImageIO.write(image, "png", it)
        it.toByteArray()
    }
}

internal fun chunk(type: String, payload: ByteArray = ByteArray(0)): ByteArray {
    val content = type.toByteArray() + payload
    val crc = CRC32().apply { update(content) }
    return ByteBuffer.allocate(12 + payload.size).putInt(payload.size).put(content).putInt(crc.value.toInt()).array()
}

internal fun container(png: ByteArray = samplePng(), encrypted: ByteArray = ByteArray(8192)): ByteArray =
    png + byteArrayOf(0x10, 0x3e, 3, 3, 0x1e, 0, 0, 0x31, 0x55, 0x58, 0x30, 2) + testKey + encrypted

private fun realmPage(): ByteArray = ByteArray(4096).also { "T-DB".toByteArray().copyInto(it, 16) }

internal fun encryptPages(pages: List<ByteArray?>, previous: Boolean = false): ByteArray {
    val pageSize = 4096
    val encrypted = ByteArray((pages.size + (pages.size + 63) / 64) * pageSize)
    val file = ByteBuffer.wrap(encrypted).order(ByteOrder.LITTLE_ENDIAN)
    pages.forEachIndexed { page, plaintext ->
        if (plaintext == null) return@forEachIndexed
        val iv = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(7).putLong(page.toLong() * pageSize).array()
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(testKey.copyOf(32), "AES"), IvParameterSpec(iv))
        val ciphertext = cipher.doFinal(plaintext)
        val hmac = Mac.getInstance("HmacSHA224").apply {
            init(SecretKeySpec(testKey.copyOfRange(32, 64), "HmacSHA224"))
        }.doFinal(ciphertext)
        val entry = (page / 64) * 65 * pageSize + (page % 64) * 64
        file.putInt(entry, if (previous) 8 else 7)
        if (previous) file.putInt(entry + 32, 7)
        hmac.copyInto(encrypted, entry + if (previous) 36 else 4)
        ciphertext.copyInto(encrypted, (page + page / 64 + 1) * pageSize)
    }
    return encrypted
}
