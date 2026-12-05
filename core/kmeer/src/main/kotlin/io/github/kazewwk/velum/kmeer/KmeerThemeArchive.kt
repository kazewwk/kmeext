package io.github.kazewwk.velum.kmeer

import java.io.Closeable
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

data class KmeerLooseMedia(val member: String, val bytes: ByteArray)

/** Reads CMO files and the media they name directly from a theme distribution ZIP. */
internal class KmeerThemeArchive private constructor(
    private val zip: ZipFile,
    private val entries: Map<String, ZipEntry>,
) : Closeable {
    val members: List<String> = entries.keys.filter(::isContainer).sorted()
    private val mediaByName = entries.keys.filter { isMediaFilename(it) && it !in members }
        .groupBy { it.substringAfterLast('/') }
    private val looseCache = mutableMapOf<String, KmeerLooseMedia>()
    private val accountedMembers = mutableSetOf<String>()
    private var decodedSize = 0L

    fun read(member: String): KmeerTheme {
        checkFormat(member in members) { "Not a Kmeer container in the ZIP: $member" }
        val theme = KmeerTheme.read(CmoContainer.parse(readMember(member, MAX_INPUT)))
        val parent = member.substringBeforeLast('/', "")
        val loose = buildMap {
            for ((id, value) in theme.settings) {
                val kind = KmeerSlots.rule(id)?.kind
                if (id in theme.resources || kind == null || kind in TEXT_KINDS || !isMediaFilename(value)) continue
                val matchingMember = resolve(parent, value) ?: continue
                val media = looseCache.getOrPut(matchingMember) {
                    KmeerLooseMedia(matchingMember, readMember(matchingMember, MAX_ASSET))
                }
                put(id, media)
            }
        }
        return theme.copy(looseMedia = loose)
    }

    private fun resolve(parent: String, name: String): String? {
        if (!safeMember(name)) return null
        val parentPath = if (parent.isEmpty()) name else "$parent/$name"
        val candidates = mediaByName[name.substringAfterLast('/')].orEmpty()
        if (parentPath in candidates) return parentPath
        if ('/' in name) return name.takeIf { it in candidates }
        val nearby = if (parent.isEmpty()) candidates else candidates.filter { it.startsWith("$parent/") }
        return if (nearby.isEmpty()) candidates.singleOrNull() else nearby.singleOrNull()
    }

    private fun readMember(member: String, limit: Int): ByteArray {
        val entry = entries.getValue(member)
        if (accountedMembers.add(member)) {
            checkFormat(entry.size in 0..(MAX_INPUT - decodedSize)) { "Selected theme ZIP members exceed 256 MiB" }
            decodedSize += entry.size
        }
        return zip.readChecked(entry, limit)
    }

    override fun close() = zip.close()

    companion object {
        private val TEXT_KINDS = setOf(KmeerSlots.Kind.TEXT, KmeerSlots.Kind.DP, KmeerSlots.Kind.COLOR, KmeerSlots.Kind.OMIT)
        private val MEDIA_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "webm")

        fun recognizes(path: Path): Boolean = try {
            openZip(path).use { zip ->
                zip.getEntry("manifest.json")?.isDirectory != false &&
                    zip.entries().asSequence().any { !it.isDirectory && safeMember(it.name) && isContainer(it.name) }
            }
        } catch (_: KmeerFormatException) {
            false
        } catch (_: ZipException) {
            false
        }

        fun open(path: Path): KmeerThemeArchive {
            checkFormat(Files.size(path) <= MAX_INPUT) { "Theme ZIP exceeds 256 MiB" }
            val zip = openZip(path)
            try {
                val entries = linkedMapOf<String, ZipEntry>()
                for (entry in zip.entries()) {
                    val name = entry.name
                    if (entry.isDirectory || !safeMember(name)) continue
                    checkFormat(entries.put(name, entry) == null) { "Duplicate theme ZIP member: $name" }
                }
                return KmeerThemeArchive(zip, entries).also {
                    checkFormat(it.members.isNotEmpty()) { "Theme ZIP contains no .cmo.png members" }
                }
            } catch (e: Exception) {
                zip.close()
                throw e
            }
        }

        private fun openZip(path: Path): ZipFile {
            checkZipDirectory(path)
            return ZipFile(path.toFile(), Charset.forName("GB18030"))
        }

        private fun isContainer(name: String): Boolean = name.endsWith(".cmo.png", ignoreCase = true)

        private fun safeMember(name: String): Boolean =
            '\\' !in name && ':' !in name && '\u0000' !in name &&
                name.split('/').none { it.isEmpty() || it == "." || it == ".." }

        fun isMediaFilename(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in MEDIA_EXTENSIONS
    }
}
