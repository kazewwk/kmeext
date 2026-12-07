package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.DirectoryThemeSource
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.GregorianCalendar
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ThemeExporter {
    fun pack(directory: Path, output: Path) = DirectoryThemeSource(directory).use { write(it, output) }

    /** Converts file references from private storage into self-contained theme references. */
    fun localizeUserAssets(theme: JsonObject, copy: (from: String, to: String) -> Unit): JsonObject =
        theme.mapStrings { path, value ->
            if (AssetRefs.isUser(value) && !AssetRefs.isLiteral(path)) {
                PathRules.require(value)
                val local = "assets/user/" + value.removePrefix(AssetRefs.USER_PREFIX)
                copy(value, local)
                JsonPrimitive(local)
            } else JsonPrimitive(value)
        } as JsonObject

    fun write(source: DirectoryThemeSource, output: Path) {
        val outputPath = output.toAbsolutePath().normalize()
        val previousOutput = if (outputPath.startsWith(source.root)) {
            if (!outputPath.fileName.toString().endsWith(".kxtheme")) {
                throw ThemeFormatException("主题目录内的输出文件须使用 .kxtheme 扩展名", output.toString())
            }
            source.root.relativize(outputPath).joinToString("/")
        } else null
        val paths = source.list().filter { it != previousOutput }
        val limits = ZipLimits.THEME
        if (paths.size > limits.maxEntries) throw ThemeFormatException("条目数超过 ${limits.maxEntries}", source.description)
        LoadedTheme.load(source)

        atomicZip(output) { zip ->
            var totalBytes = 0L
            for (path in paths.sorted()) {
                PathRules.require(path)
                val raw = source.read(path)
                val bytes = if (path.endsWith(".json", ignoreCase = true)) {
                    val json = if (path == LoadedTheme.MANIFEST) {
                        ThemeManifest.canonicalizeIds(ThemeJson.parseObject(raw, path))
                    } else ThemeJson.parse(raw, path)
                    exportJson(json, path)
                } else raw
                totalBytes += bytes.size
                if (totalBytes > limits.maxTotalBytes) throw ThemeFormatException("主题总大小超过 256 MiB", path)
                zip.putStored(path, bytes)
            }
        }
    }
}

internal fun exportJson(element: JsonElement, path: String): ByteArray {
    val formatted = ThemeJson.formatBytes(element)
    if (formatted.size <= ThemeJson.MAX_JSON_BYTES) return formatted
    val compact = ThemeJson.compact(element).toByteArray(Charsets.UTF_8)
    if (compact.size <= ThemeJson.MAX_JSON_BYTES) return compact
    throw ThemeFormatException("输出 JSON 超过 1 MiB 上限", path)
}

internal fun atomicZip(output: Path, write: (ZipOutputStream) -> Unit) {
    val destination = output.toAbsolutePath().normalize()
    val temporary = Files.createTempFile(destination.parent, ".kmeext-", ".tmp")
    try {
        ZipOutputStream(Files.newOutputStream(temporary)).use(write)
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(temporary)
    }
}

internal fun ZipOutputStream.putStored(name: String, bytes: ByteArray) {
    val entry = ZipEntry(name).apply {
        configureStored(bytes.size.toLong(), CRC32().apply { update(bytes) }.value)
    }
    putNextEntry(entry)
    write(bytes)
    closeEntry()
}

internal fun ZipEntry.configureStored(length: Long, checksum: Long) {
    time = GregorianCalendar(2000, 0, 1, 0, 0, 0).timeInMillis
    method = ZipEntry.STORED
    size = length
    compressedSize = length
    crc = checksum
}
