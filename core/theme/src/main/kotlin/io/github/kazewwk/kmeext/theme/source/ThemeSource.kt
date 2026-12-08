package io.github.kazewwk.kmeext.theme.source

import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.ThemeFormatException
import io.github.kazewwk.kmeext.theme.ThemeJson
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * 主题包内容的抽象：目录或 `.kxtheme` ZIP。路径一律使用 `/` 分隔的包内相对路径。
 */
interface ThemeSource : Closeable {
    /** 用于提示信息的来源描述（路径等）。 */
    val description: String

    /** 所有文件条目（不含目录），按路径排序。 */
    fun list(): List<String>

    fun exists(path: String): Boolean

    /** 读出文件内容；不存在或越界抛 [ThemeFormatException]。 */
    fun read(path: String): ByteArray

    /** 素材的可关闭输入流。 */
    fun open(path: String): InputStream = read(path).inputStream()

    /** Copies the complete entry to a sink without requiring an in-memory asset. */
    fun copyTo(path: String, output: OutputStream): Long = open(path).use { it.copyTo(output) }


    /** 文件解压后的大小；不存在返回 null。 */
    fun size(path: String): Long?

    override fun close() {}

    companion object {
        /** 按路径类型打开：目录 → [DirectoryThemeSource]，文件 → [ZipThemeSource]。 */
        fun open(path: Path): ThemeSource = when {
            Files.isDirectory(path) -> DirectoryThemeSource(path)
            Files.isRegularFile(path) -> ZipThemeSource.open(path)
            else -> throw ThemeFormatException("找不到主题：$path")
        }
    }
}

/** 以目录为源的主题（主题作者的工作格式）。 */
class DirectoryThemeSource(root: Path) : ThemeSource {
    val root: Path = root.toAbsolutePath().normalize()

    init {
        if (!Files.isDirectory(this.root)) throw ThemeFormatException("主题目录不存在：$root")
    }

    override val description: String get() = root.toString()

    override fun list(): List<String> {
        val out = ArrayList<String>()
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.forEach { p ->
                out += root.relativize(p).joinToString("/") { it.toString() }
            }
        }
        out.sort()
        return out
    }

    private fun resolve(path: String): Path {
        PathRules.check(path)?.let { throw ThemeFormatException(it, path) }
        var resolved = root
        for (segment in path.split('/')) {
            resolved = resolved.resolve(segment)
            if (Files.isSymbolicLink(resolved)) throw ThemeFormatException("素材路径不得经过符号链接", path)
        }
        return resolved
    }

    override fun exists(path: String): Boolean {
        if (!PathRules.isValid(path)) return false
        return try {
            Files.isRegularFile(resolve(path), LinkOption.NOFOLLOW_LINKS)
        } catch (_: ThemeFormatException) {
            false
        }
    }

    override fun read(path: String): ByteArray {
        val isJson = path.endsWith(".json", ignoreCase = true)
        val limit = if (isJson) ThemeJson.MAX_JSON_BYTES else ZipLimits.THEME.maxEntryBytes.toInt()
        return open(path).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val output = ByteArrayOutputStream()
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > limit) {
                    val label = if (isJson) "JSON 文件超过 1 MiB 上限" else "文件超过 64 MiB 上限"
                    throw ThemeFormatException(label, path)
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }

    override fun open(path: String): InputStream {
        val p = resolve(path)
        if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) throw ThemeFormatException("文件不存在", path)
        return Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)
    }

    override fun size(path: String): Long? {
        if (!PathRules.isValid(path)) return null
        val p = resolve(path)
        return if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) Files.size(p) else null
    }

    override fun toString(): String = "DirectoryThemeSource($root)"
}

/**
 * 以 `.kxtheme`（ZIP）为源的主题。打开时即流式解压一遍全部条目，检查第 1 节全部安全约束：
 * 路径字符集与形式、zip-slip、单条目 ≤ 64 MiB、总量 ≤ 256 MiB、条目数 ≤ 4096、压缩比 ≤ 100。
 * 计数基于实际解压出的字节，不信任 ZIP 头里的大小字段。
 */
class ZipThemeSource private constructor(
    private val archive: ZipArchive,
    override val description: String,
) : ThemeSource {

    private val fileEntries = archive.files.associateBy { it.name }

    override fun list(): List<String> = fileEntries.keys.sorted()

    override fun exists(path: String): Boolean = path in fileEntries

    override fun read(path: String): ByteArray {
        val e = fileEntries[path] ?: throw ThemeFormatException("条目不存在", path)
        return archive.read(e)
    }

    override fun copyTo(path: String, output: OutputStream): Long {
        val entry = fileEntries[path] ?: throw ThemeFormatException("条目不存在", path)
        return archive.stream(entry, null, output::write)
    }

    override fun size(path: String): Long? = fileEntries[path]?.declaredSize

    override fun close() = archive.close()

    override fun toString(): String = "ZipThemeSource($description)"

    companion object {
        fun open(path: Path, limits: ZipLimits = ZipLimits.THEME): ZipThemeSource =
            open(RandomAccessInput.of(path), path.toString(), limits)

        fun open(bytes: ByteArray, description: String = "<内存>", limits: ZipLimits = ZipLimits.THEME): ZipThemeSource =
            open(RandomAccessInput.of(bytes), description, limits)

        private fun open(input: RandomAccessInput, description: String, limits: ZipLimits): ZipThemeSource {
            try {
                val archive = ZipArchive.open(input, limits)
                try {
                    archive.verifyAll(verifyJson = true)
                } catch (e: Throwable) {
                    archive.close()
                    throw e
                }
                return ZipThemeSource(archive, description)
            } catch (e: ThemeFormatException) {
                if (e.entry != null) throw e
                throw ThemeFormatException(e.reason, description, e)
            } catch (e: IOException) {
                throw ThemeFormatException("读取 ZIP 失败：${e.message}", description, e)
            }
        }
    }
}

/** 内存中的主题源，便于测试和编辑器。 */
class MemoryThemeSource(
    files: Map<String, ByteArray>,
    override val description: String = "<内存主题>",
) : ThemeSource {
    private val files: Map<String, ByteArray> = files.toSortedMap()

    override fun list(): List<String> = files.keys.toList()
    override fun exists(path: String): Boolean = path in files
    override fun read(path: String): ByteArray =
        files[path]?.copyOf() ?: throw ThemeFormatException("文件不存在", path)

    override fun size(path: String): Long? = files[path]?.size?.toLong()
}
