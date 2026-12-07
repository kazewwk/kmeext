// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import java.io.OutputStream
import java.nio.charset.Charset
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The builder appends its working directory as a ZIP after the preview PNG's IEND. */
object KmeerDiyProject {
    private const val INFO = "主题信息.ini"
    private const val INDEX = "索引.ini"
    private const val COVER = "封面.png"
    private const val ASSETS = "资源"
    private val folders = mapOf(KmeerDensity.HD to "hd", KmeerDensity.FHD to "fhd", KmeerDensity.QHD to "2k")

    fun read(path: Path): KmeerTheme {
        val bytes = path.readKmeerInput()
        val end = PngStructure.read(bytes).end
        checkFormat(end <= MAX_ASSET && bytes.size - end >= 4 &&
            bytes[end] == 80.toByte() && bytes[end + 1] == 75.toByte() &&
            bytes[end + 2] == 3.toByte() && bytes[end + 3] == 4.toByte()) { "DIY preview must be followed by a ZIP" }
        val payload = object : RandomAccessInput {
            override val size = (bytes.size - end).toLong()
            override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
                if (position < 0 || position > size - length) throw java.io.EOFException()
                System.arraycopy(bytes, end + position.toInt(), buffer, offset, length)
            }
            override fun close() = Unit
        }
        val zip = atStage(KmeerImportStage.DIRECTORY) {
            ZipArchive.open(payload, ZipLimits(maxRatio = 2000, maxDirectoryBytes = MIB.toLong()),
                legacyNameCharset = Charset.forName("GB18030"))
        }
        return zip.use {
            val files = zip.files.associateBy { it.name }
            checkFormat(files.size == zip.files.size && files.keys.all(KmeerThemeArchive::safeMember)) {
                "Invalid or duplicate DIY path"
            }
            val readCache = mutableMapOf<String, ByteArray>()
            fun readIfPresent(name: String): ByteArray? {
                val entry = files[name] ?: return null
                return readCache.getOrPut(name) { zip.read(entry) }
            }
            fun required(name: String): ByteArray =
                readIfPresent(name) ?: throw KmeerFormatException("Missing DIY file: $name")

            val info = required(INFO)
            val decodedInfo = info.kmeerText()
            val decodedIndex = required(INDEX).kmeerText()
            val notices = buildList {
                if (decodedInfo.damaged) add(DAMAGED_THEME_INFO)
                if (decodedIndex.damaged) add("索引.ini 含无效编码，已忽略无法解码的字符和损坏的键。")
            }
            val cover = required(COVER)
            checkFormat(PngStructure.read(cover).end == cover.size) { "Invalid DIY cover PNG" }
            val resources = linkedMapOf<String, KmeerResource>()
            val settings = linkedMapOf<String, String>()
            val budget = ResourceBudget()
            for ((id, value) in index(decodedIndex.text)) {
                val variants = buildMap {
                    if (KmeerThemeArchive.safeMember(value)) {
                        for ((density, folder) in folders) {
                            readIfPresent("$ASSETS/$folder/$value")?.let { put(density, it) }
                        }
                        if (isEmpty()) readIfPresent("$ASSETS/$value")?.let { put(KmeerDensity.QHD, it) }
                    }
                }
                if (variants.isEmpty()) settings[id] = value.replace("\uFFFD", "") else {
                    budget.charge(variants.values.sumOf { it.size.toLong() })
                    resources[id] = KmeerResource(variants)
                }
            }
            KmeerTheme(4, KmeerThemeInfo.parse(decodedInfo.text), resources, settings, cover,
                preview = bytes.copyOf(end), infoIni = info, notices = notices)
        }
    }

    /** Writes the same DIY directory shape, independently of Realm. Leaves [output] open. */
    fun write(theme: KmeerTheme, output: OutputStream) {
        val preview = theme.preview ?: throw KmeerFormatException("DIY requires a PNG preview")
        val cover = theme.cover ?: preview
        checkFormat(listOf(preview, cover).all { it.size <= MAX_ASSET && PngStructure.read(it).end == it.size }) {
            "DIY preview and cover must be standalone PNGs"
        }
        val index = theme.settings.toMutableMap()
        val files = linkedMapOf<String, ByteArray>()
        val usedNames = mutableSetOf<String>()
        files[INFO] = theme.exportInfoIni()
        files[COVER] = cover
        for ((id, resource) in theme.resources) {
            val media = Media.detect(resource.preferred(KmeerDensity.QHD) ?: continue)
            val reference = index[id]
            checkFormat(reference == null || KmeerThemeArchive.isMediaFilename(reference)) {
                "DIY index cannot store both a setting and a resource for $id"
            }
            val generated = KmeerAssets.hash(id.toByteArray(Charsets.UTF_8)) + "." + (media?.extension ?: "bin")
            val name = reference?.trim()?.replace('\\', '/')?.takeIf(KmeerThemeArchive::safeMember)
                ?.takeUnless { it in usedNames } ?: generated
            checkFormat(usedNames.add(name)) { "Duplicate DIY asset name: $name" }
            index[id] = name
            for ((density, bytes) in resource.variants) files["$ASSETS/${folders.getValue(density)}/$name"] = bytes
        }
        files[INDEX] = buildString {
            for ((id, value) in index) {
                checkFormat(id.isNotBlank() && '=' !in id && id.none { it == '\r' || it == '\n' } &&
                    value.none { it == '\r' || it == '\n' }) { "DIY index cannot represent $id" }
                appendLine("$id=$value")
            }
        }.toByteArray(Charsets.UTF_8)
        checkFormat(files.size < ZipLimits.THEME.maxEntries &&
            files.values.all { it.size <= MAX_ASSET } &&
            files.values.sumOf { it.size.toLong() } + preview.size < MAX_INPUT) { "DIY project exceeds size or entry limit" }
        output.write(preview)
        // Start ZIP offsets at zero and allow ZipOutputStream to release its deflater.
        ZipOutputStream(object : java.io.FilterOutputStream(output) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        }).use { zip ->
            zip.putNextEntry(ZipEntry("$ASSETS/"))
            zip.closeEntry()
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun index(text: String): Map<String, String> = buildMap {
        for (line in text.lineSequence()) {
            val delimiter = line.indexOf('=')
            if (delimiter <= 0) continue
            val id = line.substring(0, delimiter)
            if ('\uFFFD' in id) continue
            val value = line.substring(delimiter + 1)
            checkFormat(put(id, value) == null) { "Duplicate DIY index key: $id" }
        }
    }
}
