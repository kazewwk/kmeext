package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.ThemeSource
import java.io.Closeable
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(ThemeCli.run(args.toList(), System.out, System.err))
}

object ThemeCli {
    fun run(args: List<String>, out: PrintStream, err: PrintStream): Int = try {
        when (args.firstOrNull()) {
            "validate" -> {
                require(args.size == 2) { "validate 需要一个主题路径" }
                validate(Path.of(args[1]), out)
            }
            "pack" -> {
                require(args.size == 3) { "pack 需要源目录与输出文件" }
                val path = Path.of(args[1])
                val status = validate(path, out)
                if (status == 0) {
                    ThemeExporter.pack(path, Path.of(args[2]))
                    out.println("已打包 ${args[2]}")
                }
                status
            }
            "bundle" -> {
                bundle(args.drop(1), out)
                0
            }
            else -> throw IllegalArgumentException("未知命令")
        }
    } catch (e: ThemeFormatException) {
        err.println("[错误] ${e.message}")
        1
    } catch (e: IOException) {
        err.println("[错误] ${e.message}")
        1
    } catch (e: IllegalArgumentException) {
        err.println(e.message)
        err.println("用法：validate <路径> | pack <目录> <out.kxtheme> | bundle --theme <路径>... --out <file> [--app qq|wechat]")
        2
    }

    private fun validate(path: Path, out: PrintStream): Int {
        CliRepository(listOf(path)).use { repository ->
            ThemeSource.open(path).use { source ->
                val result = ThemeValidator(repository, ReservedIdPolicy.WARN).validate(source)
                result.issues.forEach(out::println)
                out.println("${result.manifest?.ref ?: path}  ${result.errors.size} 错误 / ${result.warnings.size} 警告")
                return if (result.isValid) 0 else 1
            }
        }
    }

    private fun bundle(args: List<String>, out: PrintStream) {
        val inputs = mutableListOf<Path>()
        var output: Path? = null
        var app: HostTarget? = null
        val values = args.iterator()
        var pending: String? = if (values.hasNext()) values.next() else null
        while (pending != null) {
            val option = pending
            pending = null
            when (option) {
                "--theme" -> {
                    require(values.hasNext()) { "--theme 需要至少一个路径" }
                    var value: String? = values.next()
                    require(value?.startsWith("--") == false) { "--theme 需要至少一个路径" }
                    while (value != null && !value.startsWith("--")) {
                        inputs.add(Path.of(value))
                        value = if (values.hasNext()) values.next() else null
                    }
                    pending = value
                }
                "--out" -> {
                    require(output == null && values.hasNext()) { "--out 需要一个输出文件" }
                    output = Path.of(values.next())
                }
                "--app" -> {
                    require(app == null && values.hasNext()) { "--app 需要 qq 或 wechat" }
                    app = HostTarget.fromKey(values.next()) ?: throw IllegalArgumentException("--app 需要 qq 或 wechat")
                }
                else -> throw IllegalArgumentException("未知参数 $option")
            }
            if (pending == null && values.hasNext()) pending = values.next()
        }
        require(inputs.isNotEmpty() && output != null) { "bundle 需要 --theme 与 --out" }
        CliRepository(inputs).use { repository ->
            val themes = inputs.map(repository::load)
            val resolver = ThemeResolver(repository)
            val last = themes.last()
            val chain = resolver.chain(last).map { it.ref.toString() }.toSet()
            val resolved = if (themes.all { it.ref.toString() in chain }) resolver.resolve(last)
            else resolver.resolve(MixProfile("CLI", themes.first().id, themes.drop(1).map { MixLayer(it.id) }))
            BundleWriter.write(resolved, output, app)
        }
        BundleReader.open(output, verify = true).use { bundle ->
            out.println("已生成 $output  ${bundle.assets.size} 素材  ${bundle.targets.joinToString { it.key }}")
            out.println("路径\t偏移\t长度\t媒体类型\t宽×高")
            for (asset in bundle.assets.values) {
                val entry = asset.entry
                val dimensions = entry.width?.let { "$it×${entry.height}" } ?: "-"
                out.println("${asset.path}\t${asset.offset}\t${asset.length}\t${entry.mediaType}\t$dimensions")
            }
        }
    }
}

/** The CLI looks for missing parents alongside the supplied themes using their IDs as filenames. */
private class CliRepository(inputs: List<Path>) : ThemeRepository, Closeable {
    private val roots = inputs.map { it.toAbsolutePath().normalize().parent }.distinct()
    private val loaded = linkedMapOf<Path, LoadedTheme>()

    fun load(path: Path): LoadedTheme =
        loaded.getOrPut(path.toAbsolutePath().normalize()) { LoadedTheme.load(path) }

    override fun all() = loaded.values.toList()

    override fun versions(id: String): List<LoadedTheme> {
        val explicit = super.versions(id)
        if (explicit.isNotEmpty()) return explicit
        if (!ThemeManifest.isValidId(id)) return emptyList()
        val names = mutableListOf(id, "$id.kxtheme", "$id.vtheme")
        if (id.startsWith(ThemeManifest.RESERVED_PREFIX)) {
            val legacy = ThemeManifest.LEGACY_PREFIX + id.removePrefix(ThemeManifest.RESERVED_PREFIX)
            names += listOf(legacy, "$legacy.vtheme")
        }
        for (root in roots) {
            for (name in names) {
                val path = root.resolve(name)
                if (Files.exists(path)) load(path)
            }
        }
        return super.versions(id)
    }

    override fun close() {
        for (theme in loaded.values) theme.source.close()
    }
}
