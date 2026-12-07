package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.SemVer
import io.github.kazewwk.kmeext.theme.ThemeValidator
import java.nio.file.Files
import java.nio.file.Path

class KmeerLibraryImporter(private val converter: KmeerConverter) {
    constructor() : this(KmeerConverter())

    private data class LibraryModule(
        val theme: KmeerTheme,
        val original: Map<String, KmeerResource>,
        val skipped: List<ConversionEntry>,
    )

    fun read(input: Path): Map<String, KmeerTheme> = readModules(readEnvelope(input)).mapValues { it.value.theme }

    private fun readModules(envelope: ByteArray): Map<String, LibraryModule> = atStage(KmeerImportStage.MEDIA) {
        val realm = MiniRealmReader(RealmPageCipher.decrypt(envelope, envelope.copyOf(64), 64))
        val schema = realm.schemaVersion
        checkFormat(schema == 4L || schema == 1L) { "Unsupported Kmeer library schema $schema" }
        val table = realm.table("AobaImage")
        val grouped = table.rows().mapNotNull { row ->
            val id = row.string("id", 1024)?.takeIf { NAMED.matches(it) && PathRules.isValid(it) }
                ?: return@mapNotNull null
            val module = row.string("kmmod", 64)?.takeIf { it in KmeerSlots.modules.values } ?: return@mapNotNull null
            Triple(module, id, row)
        }.groupBy({ it.first }, { it.second to it.third })

        val budget = ResourceBudget()
        KmeerSlots.modules.values.associateWith { module ->
            val rows = grouped[module] ?: throw KmeerFormatException("Kmeer library module $module is missing")
            val skipped = mutableListOf<ConversionEntry>()
            val readable = rows.asSequence().filter { (id, row) ->
                val exclusion = KmeerLibraryAccess.exclusion(id, "k2" in table.columnNames && row.hasBinary("k2"))
                if (exclusion != null) {
                    skipped += ConversionEntry(id, "resource", ConversionStatus.IGNORED, exclusion.explanation,
                        reasonCode = exclusion.reasonCode)
                }
                exclusion == null
            }
            // Only AobaImage is traversed. Decide from metadata before reading any media columns.
            val original = linkedMapOf<String, KmeerResource>()
            val resources = readResources(table, readable, budget, original)
            checkFormat(original.isNotEmpty()) { "Kmeer library module $module contains no named media" }
            val theme = KmeerTheme(schema, KmeerThemeInfo("Kmeer $module", author = "Kmeer", hostModule = module),
                resources, emptyMap())
            LibraryModule(theme, original, skipped)
        }
    }

    fun import(input: Path, output: Path, sourceName: String = input.fileName.toString()): Map<String, ConversionReport> {
        val envelope = readEnvelope(input)
        val source = KmeerLibrarySource.from(sourceName, KmeerAssets.hash(envelope))
        val themes = readModules(envelope)
        val shared = themes.getValue(KmeerSlots.modules.getValue("rabbit")).original
        return withOutput(output, allowPack = false) { root ->
            KmeerSlots.modules.entries.associate { (host, module) ->
                val library = themes.getValue(module)
                val theme = library.theme.copy(cover = selectLibraryCover(host, library.original, shared))
                val directory = Files.createDirectory(root.resolve("kmeer.compat.$module"))
                val report = converter.writeBase(theme, directory, module, source, library.original, library.skipped)
                val result = ThemeValidator().validate(directory)
                checkFormat(result.isValid) { "Invalid compatibility base $module: ${result.errors.joinToString()}" }
                module to report
            }
        }
    }

    private fun readEnvelope(input: Path): ByteArray = openKmeerZip(input, MAX_ARCHIVE_BYTES).use { zip ->
        val entries = zip.files.filter { entry ->
            val name = entry.name
            (name == "assets/lolita" || name.endsWith("/assets/lolita")) && KmeerThemeArchive.safeMember(name)
        }
        if (entries.size != 1) throw KmeerFormatException(
            "Expected exactly one assets/lolita member in the Kmeer adaptation ZIP", stage = KmeerImportStage.RECOGNITION,
        )
        val entry = entries.single()
        atStage(KmeerImportStage.MEDIA, entry.ordinal, entry.name) {
            checkFormat(entry.declaredSize <= MAX_ASSET && entry.compressedSize <= MAX_ASSET) {
                "ZIP member exceeds 64 MiB"
            }
            zip.read(entry)
        }
    }

    companion object {
        const val MAX_ARCHIVE_BYTES = 0xffff_ffffL
        private val NAMED = Regex("[a-z][a-z0-9_./-]{1,99}")
    }
}

internal fun selectLibraryCover(
    host: String, resources: Map<String, KmeerResource>, shared: Map<String, KmeerResource>,
): ByteArray? {
    fun image(resource: KmeerResource?): ByteArray? = listOf(KmeerDensity.QHD, KmeerDensity.FHD, KmeerDensity.HD)
        .firstNotNullOfOrNull { resource?.variants?.get(it)?.takeIf { bytes -> Media.detect(bytes)?.kind == MediaKind.IMAGE } }

    return listOf("theme_card_bg", "theme_top_bg", "mod_card_ico").firstNotNullOfOrNull { slot ->
        val id = "${slot}_$host"
        image(resources[id]) ?: image(shared[id])
    }
}

internal data class KmeerLibrarySource(val version: String, val qq: String?, val fingerprint: String) {
    companion object {
        private const val ORIGINAL_FINGERPRINT = "ebe0cb904d77c5ffa87a92cb0a318f0532e1d9ad02f018bbe2fb1827dbf50f35"
        private val VERSION = Regex("""(?<![\d.])\d+\.\d+\.\d+(?![\d.])""")

        fun from(name: String, fingerprint: String): KmeerLibrarySource {
            // The known fingerprint supplies provenance when the original source was renamed.
            if (fingerprint == ORIGINAL_FINGERPRINT) return KmeerLibrarySource("3.14.4", "9.3.70", fingerprint)
            val versions = VERSION.findAll(name.removeSuffix(".zip")).map { it.value }
                .filter { SemVer.parseOrNull(it) != null }.take(2).toList()
            return KmeerLibrarySource(versions.firstOrNull() ?: "0.0.0", versions.getOrNull(1), fingerprint)
        }
    }
}
