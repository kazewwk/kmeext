package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipEntryInfo
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import java.io.Closeable
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

class KmeerLooseMedia internal constructor(val member: String, internal val asset: KmeerAsset, val ordinal: Int? = null) {
    constructor(member: String, bytes: ByteArray, ordinal: Int? = null) : this(member, KmeerAsset(bytes), ordinal)
    val bytes: ByteArray get() = asset.bytes()
}

/** Reads selected members directly; nested archives and unused metadata stay unopened. */
internal class KmeerThemeArchive private constructor(
    private val zip: ZipArchive,
    private val budget: KmeerReadBudget,
) : Closeable {
    private val entries = zip.files.filter { safeMember(it.name) }.associateBy { it.name }
    val members: List<String> = entries.keys.filter(::isContainer).sorted()
    private val mediaByName = entries.keys.filter { isMediaFilename(it) && it !in members }
        .groupBy { it.substringAfterLast('/') }
    private val staging = lazy { Files.createTempDirectory("kmeer-zip-") }
    private val looseCache = mutableMapOf<Pair<Path, String>, KmeerLooseMedia>()
    private val accountedMembers = mutableSetOf<String>()
    private var decodedSize = 0L

    fun read(member: String, workspace: Path = staging.value): KmeerTheme {
        val entry = entries.getValue(member)
        Files.createDirectories(workspace)
        val theme = atStage(KmeerImportStage.CMO, entry.ordinal, entry.name) {
            val encrypted = stageMember(entry, MAX_INPUT, workspace)
            try {
                KmeerTheme.read(encrypted, workspace, budget)
            } finally {
                Files.deleteIfExists(encrypted)
            }
        }
        val parent = member.substringBeforeLast('/', "")
        val loose = buildMap {
            for ((id, value) in theme.settings) {
                val kind = KmeerSlots.rule(id)?.kind
                if (id in theme.resources || kind == null || kind in TEXT_KINDS || !isMediaFilename(value)) continue
                val matchingMember = resolve(parent, value) ?: continue
                val media = looseCache.getOrPut(workspace to matchingMember) {
                    val asset = this@KmeerThemeArchive.entries.getValue(matchingMember)
                    atStage(KmeerImportStage.MEDIA, asset.ordinal, asset.name) {
                        KmeerLooseMedia(asset.name, KmeerAsset(stageMember(asset, MAX_ASSET, workspace)), asset.ordinal)
                    }
                }
                put(id, media)
            }
        }
        return theme.copy(looseMedia = loose)
    }

    fun entryOrdinal(member: String): Int = entries.getValue(member).ordinal

    private fun resolve(parent: String, name: String): String? {
        val normalized = name.trim().replace('\\', '/')
        if (!safeMember(normalized)) return null
        val parentPath = if (parent.isEmpty()) normalized else "$parent/$normalized"
        val candidates = mediaByName[normalized.substringAfterLast('/')].orEmpty()
        if (parentPath in candidates) return parentPath
        if ('/' in normalized) return normalized.takeIf { it in candidates }
        val nearby = if (parent.isEmpty()) candidates else candidates.filter { it.startsWith("$parent/") }
        return if (nearby.isEmpty()) candidates.singleOrNull() else nearby.singleOrNull()
    }

    private fun stageMember(entry: ZipEntryInfo, limit: Int, workspace: Path): Path {
        if (entry.declaredSize > limit || entry.compressedSize > limit) throw KmeerSizeException()
        if (accountedMembers.add(entry.name)) {
            budget.checkBytes(decodedSize + entry.declaredSize)
            decodedSize += entry.declaredSize
        }
        val target = Files.createTempFile(workspace, "member-", ".tmp")
        Files.newOutputStream(target).use { output ->
            zip.stream(entry, null) { chunk, start, count ->
                budget.checkpoint()
                output.write(chunk, start, count)
            }
        }
        return target
    }

    fun spool(member: String, target: Path) {
        val entry = entries.getValue(member)
        Files.newOutputStream(target).use { output ->
            zip.stream(entry, ZipArchive.TotalBudget(budget.expandedBytes)) { chunk, start, count ->
                budget.checkpoint()
                output.write(chunk, start, count)
            }
        }
    }

    @OptIn(ExperimentalPathApi::class)
    override fun close() {
        try {
            zip.close()
        } finally {
            if (staging.isInitialized()) staging.value.deleteRecursively()
        }
    }

    companion object {
        private val TEXT_KINDS = setOf(KmeerSlots.Kind.TEXT, KmeerSlots.Kind.DP, KmeerSlots.Kind.COLOR, KmeerSlots.Kind.OMIT)
        private val MEDIA_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "webm", "mp3", "ogg", "wav", "m4a", "aac", "flac")

        fun openOrNull(path: Path, budget: KmeerReadBudget = KmeerReadBudget()): KmeerThemeArchive? {
            budget.checkBytes(Files.size(path))
            val zip = openKmeerZip(path)
            try {
                val archive = KmeerThemeArchive(zip, budget)
                if (zip.entry("manifest.json")?.isDirectory == false || archive.members.isEmpty()) {
                    zip.close()
                    return null
                }
                budget.checkBytes(zip.files.sumOf { it.declaredSize })
                return archive
            } catch (exception: Exception) {
                zip.close()
                throw exception
            }
        }

        fun open(path: Path, budget: KmeerReadBudget = KmeerReadBudget()): KmeerThemeArchive = openOrNull(path, budget)
            ?: throw KmeerFormatException("Theme ZIP contains no .cmo.png members", stage = KmeerImportStage.RECOGNITION)

        private fun isContainer(name: String): Boolean = name.endsWith(".cmo.png", ignoreCase = true)

        internal fun safeMember(name: String): Boolean =
            '\\' !in name && ':' !in name && '\u0000' !in name &&
                name.split('/').none { it.isEmpty() || it == "." || it == ".." }

        fun isMediaFilename(name: String): Boolean =
            name.trim().substringAfterLast('.', "").lowercase() in MEDIA_EXTENSIONS
    }
}

internal fun openKmeerZip(path: Path, maxBytes: Long = MAX_INPUT.toLong()): ZipArchive =
    atStage(KmeerImportStage.DIRECTORY) {
        checkFormat(Files.size(path) <= maxBytes) { "ZIP exceeds ${maxBytes / MIB} MiB" }
        ZipArchive.open(
            RandomAccessInput.of(path),
            ZipLimits(maxEntryBytes = maxBytes, maxRatio = 2000, maxDirectoryBytes = MIB.toLong()),
            legacyNameCharset = Charset.forName("GB18030"),
        )
    }


data class KmeerVariantMetadata(val id: String, val info: KmeerThemeInfo) {
    val parentIds: Set<String> get() =
        (info.hostOverrides.values.mapNotNull(KmeerConverter::compatibilityBase) +
            (info.hostModule?.let(KmeerConverter::compatibilityBase) ?: "kmeer.compat.usagi")).toSet()
}

/** Reads only the CMO envelope and theme information. A ZIP member is streamed to private scratch. */
fun probeKmeer(
    input: Path,
    budget: KmeerReadBudget,
    onPreview: (Path) -> Unit = {},
): List<KmeerVariantMetadata>? {
    fun read(path: Path) = CmoContainer.metadata(path, budget).second
    val header = RandomAccessInput.of(input).use { it.read(0, minOf(it.size, 8).toInt()) }
    if (PngStructure.matches(header)) {
        val info = atStage(KmeerImportStage.CMO) { read(input) }
        onPreview(input)
        return listOf(KmeerVariantMetadata(kmeerThemeId(info), info))
    }
    checkFormat(header.size >= 4 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) { "Expected ZIP or CMO PNG" }
    return KmeerThemeArchive.openOrNull(input, budget)?.use { archive ->
        val usedIds = mutableSetOf<String>()
        val memberFile = Files.createTempFile(input.toAbsolutePath().parent, ".probe-", ".png")
        try {
            archive.members.mapIndexed { index, member ->
                val info = atStage(KmeerImportStage.CMO, archive.entryOrdinal(member), member) {
                    archive.spool(member, memberFile)
                    read(memberFile)
                }
                if (index == 0) onPreview(memberFile)
                val defaultId = kmeerThemeId(info)
                val id = if (usedIds.add(defaultId)) defaultId
                    else "$defaultId.${KmeerAssets.hash(member.toByteArray()).take(12)}"
                KmeerVariantMetadata(id, info)
            }
        } finally {
            Files.deleteIfExists(memberFile)
        }
    }
}
