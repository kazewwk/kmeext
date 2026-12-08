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

    /** Rewrites package-local asset references without treating literal editor text as a path. */
    fun mapLocalAssets(theme: JsonObject, replace: (String) -> String): JsonObject =
        theme.mapStrings { path, value ->
            if (AssetRefs.isLocal(value) && !AssetRefs.isLiteral(path)) JsonPrimitive(replace(value))
            else JsonPrimitive(value)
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
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            for (path in paths.sorted()) {
                PathRules.require(path)
                if (path.endsWith(".json", ignoreCase = true)) {
                    val raw = source.read(path)
                    val json = if (path == LoadedTheme.MANIFEST) {
                        ThemeManifest.canonicalizeIds(ThemeJson.parseObject(raw, path))
                    } else ThemeJson.parse(raw, path)
                    val bytes = exportJson(json, path)
                    totalBytes += bytes.size
                    if (totalBytes > limits.maxTotalBytes) throw ThemeFormatException("主题总大小超过 256 MiB", path)
                    zip.putStored(path, bytes)
                } else {
                    val length = source.size(path) ?: throw ThemeFormatException("文件不存在", path)
                    if (length > limits.maxEntryBytes) throw ThemeFormatException("文件超过 64 MiB 上限", path)
                    totalBytes += length
                    if (totalBytes > limits.maxTotalBytes) throw ThemeFormatException("主题总大小超过 256 MiB", path)
                    val crc = CRC32()
                    source.open(path).use { input ->
                        var remaining = length
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            remaining -= count
                            if (remaining < 0) throw ThemeFormatException("打包期间文件大小变化", path)
                            crc.update(buffer, 0, count)
                        }
                        if (remaining != 0L) throw ThemeFormatException("打包期间文件大小变化", path)
                    }
                    zip.putNextEntry(ZipEntry(path).apply { configureStored(length, crc.value) })
                    source.open(path).use { it.copyTo(zip) }
                    zip.closeEntry()
                }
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
