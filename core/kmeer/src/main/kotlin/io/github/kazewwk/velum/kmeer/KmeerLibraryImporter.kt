package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.ThemeValidator
import java.io.DataInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class KmeerLibraryImporter(private val converter: KmeerConverter) {
    constructor() : this(KmeerConverter())

    private data class LibraryModule(val theme: KmeerTheme, val skipped: List<ConversionEntry>)

    fun read(input: Path): Map<String, KmeerTheme> = readModules(input).mapValues { it.value.theme }

    private fun readModules(input: Path): Map<String, LibraryModule> {
        val envelope = readEnvelope(input)
        val fingerprint = KmeerAssets.hash(envelope)
        val realm = MiniRealmReader(RealmPageCipher.decrypt(envelope, envelope.copyOf(64), 64))
        val schema = realm.schemaVersion
        checkFormat(schema == 4L || schema == 1L) { "Unsupported Kmeer library schema $schema" }
        val table = realm.table("AobaImage")
        val grouped = table.rows().mapNotNull { row ->
            val id = row.string("id", 1024)?.takeIf(NAMED::matches) ?: return@mapNotNull null
            val module = row.string("kmmod", 64)?.takeIf { it in KmeerSlots.modules.values } ?: return@mapNotNull null
            Triple(module, id, row)
        }.groupBy({ it.first }, { it.second to it.third })

        val budget = ResourceBudget()
        return KmeerSlots.modules.values.associateWith { module ->
            val rows = grouped[module] ?: throw KmeerFormatException("Kmeer library module $module is missing")
            val readable = mutableListOf<Pair<String, MiniRealmReader.Row>>()
            val skipped = linkedMapOf<String, ConversionEntry>()
            for ((id, row) in rows) {
                val accountLinked = "k2" in table.columnNames && row.hasBinary("k2")
                val access = KmeerLibraryAccess.forResource(fingerprint, module, id, accountLinked)
                when {
                    access == KmeerLibraryAccess.ACCOUNT_REQUIRED ->
                        skipped[id] = ConversionEntry(id, "resource", ConversionStatus.IGNORED, access.explanation,
                            reasonCode = access.reasonCode)
                    id == "tao_zi" ->
                        skipped.putIfAbsent(id, ConversionEntry(id, "resource", ConversionStatus.IGNORED,
                            "Kmeer lookup cache, not a theme media asset"))
                    access == KmeerLibraryAccess.UNVERIFIED ->
                        skipped.putIfAbsent(id, ConversionEntry(id, "resource", ConversionStatus.IGNORED,
                            access.explanation, reasonCode = access.reasonCode))
                    else -> readable += id to row
                }
            }
            // Decide from metadata first. Media columns of skipped rows are never read.
            val resources = readResources(table, readable.asSequence().filter { (id, _) -> id !in skipped }, budget)
            val theme = KmeerTheme(
                schemaVersion = schema,
                info = KmeerThemeInfo(
                    name = "Kmeer $module",
                    author = ORIGIN,
                    hostModule = module,
                    description = ORIGIN,
                ),
                resources = resources,
                settings = emptyMap(),
            )
            LibraryModule(theme, skipped.values.toList())
        }
    }

    fun import(input: Path, output: Path): Map<String, ConversionReport> {
        val themes = readModules(input)
        return withOutput(output, allowPack = false) { root ->
            themes.mapValues { (module, library) ->
                val directory = Files.createDirectory(root.resolve("kmeer.compat.$module"))
                val report = converter.writeBase(library.theme, directory, module, library.skipped)
                val result = ThemeValidator().validate(directory)
                checkFormat(result.isValid) { "Invalid compatibility base $module: ${result.errors.joinToString()}" }
                report
            }
        }
    }

    private fun readEnvelope(input: Path): ByteArray {
        // The original distribution includes a large APK and DEX entries. Bound the indexed
        // directory before opening ZipFile, then open only the selected resource envelope.
        checkZipDirectory(input)
        ZipFile(input.toFile(), Charset.forName("GB18030")).use { zip ->
            val entries = zip.stream().filter { entry ->
                val name = entry.name
                !entry.isDirectory && (name == "assets/lolita" || name.endsWith("/assets/lolita")) &&
                    name.split('/').none { it.isEmpty() || it == ".." || it == "." } && '\\' !in name
            }.collect(Collectors.toList())
            checkFormat(entries.size == 1) { "Expected exactly one assets/lolita member in the Kmeer adaptation ZIP" }
            return zip.readChecked(entries.single(), MAX_ASSET)
        }
    }

    companion object {
        const val MAX_ARCHIVE_BYTES = 0xffff_ffffL
        private const val ORIGIN = "由用户的 Kmeer 适配包生成"
        private val NAMED = Regex("[a-z][a-z0-9_./-]{1,99}")
    }
}

internal fun ZipFile.readChecked(entry: ZipEntry, limit: Int): ByteArray {
    checkFormat(entry.size in 0..limit.toLong() && entry.compressedSize in 0..limit.toLong()) {
        "ZIP member exceeds ${limit / MIB} MiB: ${entry.name}"
    }
    val data = ByteArray(entry.size.toInt())
    getInputStream(entry).use { input ->
        DataInputStream(input).readFully(data)
        checkFormat(input.read() == -1) { "ZIP member size mismatch: ${entry.name}" }
    }
    val crc = CRC32().apply { update(data) }
    checkFormat(data.size.toLong() == entry.size && crc.value == entry.crc) { "ZIP member size or CRC mismatch: ${entry.name}" }
    return data
}

internal fun checkZipDirectory(path: Path) {
    RandomAccessFile(path.toFile(), "r").use { file ->
        val size = file.length()
        checkFormat(size in 22L..KmeerLibraryImporter.MAX_ARCHIVE_BYTES) { "Unsupported ZIP size" }
        val tail = ByteArray(minOf(size, 65_557).toInt())
        file.seek(size - tail.size)
        file.readFully(tail)
        val bytes = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        for (at in tail.size - 22 downTo 0) {
            if (bytes.getInt(at) != 0x06054b50 || (bytes.getShort(at + 20).toInt() and 0xffff) != tail.size - at - 22) continue
            val count = bytes.getShort(at + 10).toInt() and 0xffff
            val directorySize = Integer.toUnsignedLong(bytes.getInt(at + 12))
            val start = Integer.toUnsignedLong(bytes.getInt(at + 16))
            checkFormat(bytes.getInt(at + 4) == 0 && bytes.getShort(at + 8) == bytes.getShort(at + 10) &&
                count in 1..4096 && directorySize in 46L..MIB.toLong() &&
                start + directorySize == size - tail.size + at) { "Unsupported or oversized ZIP directory" }
            return
        }
        throw KmeerFormatException("Missing ZIP end-of-central-directory record")
    }
}
