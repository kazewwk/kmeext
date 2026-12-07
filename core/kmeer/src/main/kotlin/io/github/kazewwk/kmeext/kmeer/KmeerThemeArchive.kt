package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipEntryInfo
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import java.io.Closeable
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

data class KmeerLooseMedia(val member: String, val bytes: ByteArray, val ordinal: Int? = null)

/** Reads selected members directly; nested archives and unused metadata stay unopened. */
internal class KmeerThemeArchive private constructor(private val zip: ZipArchive) : Closeable {
    private val entries = zip.files.filter { safeMember(it.name) }.associateBy { it.name }
    val members: List<String> = entries.keys.filter(::isContainer).sorted()
    private val mediaByName = entries.keys.filter { isMediaFilename(it) && it !in members }
        .groupBy { it.substringAfterLast('/') }
    private val looseCache = mutableMapOf<String, KmeerLooseMedia>()
    private val accountedMembers = mutableSetOf<String>()
    private var decodedSize = 0L

    fun read(member: String): KmeerTheme {
        val entry = entries.getValue(member)
        val theme = atStage(KmeerImportStage.CMO, entry.ordinal, entry.name) {
            val (preview, realm) = decryptMember(entry)
            KmeerTheme.readRealm(MiniRealmReader(realm), preview)
        }
        val parent = member.substringBeforeLast('/', "")
        val loose = buildMap {
            for ((id, value) in theme.settings) {
                val kind = KmeerSlots.rule(id)?.kind
                if (id in theme.resources || kind == null || kind in TEXT_KINDS || !isMediaFilename(value)) continue
                val matchingMember = resolve(parent, value) ?: continue
                val media = looseCache.getOrPut(matchingMember) {
                    val asset = this@KmeerThemeArchive.entries.getValue(matchingMember)
                    atStage(KmeerImportStage.MEDIA, asset.ordinal, asset.name) {
                        KmeerLooseMedia(asset.name, readMember(asset, MAX_ASSET), asset.ordinal)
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

    private fun decryptMember(entry: ZipEntryInfo): Pair<ByteArray, ByteArray> {
        // Keep the encrypted member buffer out of the frame that decodes Realm resources.
        val container = CmoContainer.parse(readMember(entry, MAX_INPUT))
        return container.preview to container.decryptRealm()
    }

    private fun readMember(entry: ZipEntryInfo, limit: Int): ByteArray {
        checkFormat(entry.declaredSize <= limit && entry.compressedSize <= limit) {
            "ZIP member exceeds ${limit / MIB} MiB"
        }
        if (accountedMembers.add(entry.name)) {
            checkFormat(entry.declaredSize <= MAX_INPUT - decodedSize) { "Selected theme ZIP members exceed 256 MiB" }
            decodedSize += entry.declaredSize
        }
        return zip.read(entry)
    }

    override fun close() = zip.close()

    companion object {
        private val TEXT_KINDS = setOf(KmeerSlots.Kind.TEXT, KmeerSlots.Kind.DP, KmeerSlots.Kind.COLOR, KmeerSlots.Kind.OMIT)
        private val MEDIA_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "webm", "mp3", "ogg", "wav", "m4a", "aac", "flac")

        fun openOrNull(path: Path): KmeerThemeArchive? {
            val zip = openKmeerZip(path)
            val archive = KmeerThemeArchive(zip)
            if (zip.entry("manifest.json")?.isDirectory == false || archive.members.isEmpty()) {
                archive.close()
                return null
            }
            return archive
        }

        fun open(path: Path): KmeerThemeArchive = openOrNull(path)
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
