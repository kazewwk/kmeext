package io.github.kazewwk.kmeext.manager.interop

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import io.github.kazewwk.kmeext.kmeer.CmoContainer
import io.github.kazewwk.kmeext.kmeer.KmeerDiyProject
import io.github.kazewwk.kmeext.kmeer.KmeerExportChecklist
import io.github.kazewwk.kmeext.kmeer.KmeerExportMapping
import io.github.kazewwk.kmeext.kmeer.KmeerExportOmission
import io.github.kazewwk.kmeext.kmeer.KmeerFormatException
import io.github.kazewwk.kmeext.kmeer.KmeerVideoParts
import io.github.kazewwk.kmeext.kmeer.KmeerTheme
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck.Status.FAILED
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck.Status.PASSED
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck.Status.WARNING
import io.github.kazewwk.kmeext.manager.api.KmeerExporter
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.LocalizedText
import io.github.kazewwk.kmeext.theme.SemVer
import io.github.kazewwk.kmeext.theme.ThemeKind
import io.github.kazewwk.kmeext.theme.ThemeManifest
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom

class DefaultKmeerExporter(context: Context, private val manager: KmeextManager) : KmeerExporter {
    private val app = context.applicationContext

    /** Writes a .cmo.png for an installed theme. The caller owns [output]. */
    suspend fun export(themeId: String, output: OutputStream): KmeerExportChecklist =
        inTemporaryDirectory { directory ->
            val mapping = prepareCmo(load(themeId, directory))
            writeCmo(mapping.theme, directory, output)
            mapping.checklist
        }

    /** Writes an editable .cmoera.png for an installed theme. The caller owns [output]. */
    suspend fun exportDiy(themeId: String, output: OutputStream): KmeerExportChecklist =
        inTemporaryDirectory { directory ->
            val mapping = load(themeId, directory)
            KmeerDiyProject.write(mapping.theme, output)
            mapping.checklist.copy(settingIds = mapping.checklist.settingIds - mapping.checklist.resourceIds)
        }

    override suspend fun check(scheme: Scheme): List<KmeerExportCheck> = interopResult {
        inTemporaryDirectory { directory ->
            val mapping = prepareCmo(load(scheme, directory))
            val omissions = mapping.checklist.omissions
            val hasContent = mapping.checklist.resourceIds.isNotEmpty() || mapping.checklist.settingIds.isNotEmpty()
            val bytes = mapping.theme.resources.values.sumOf { it.sizes.values.sum() }
            listOf(
                KmeerExportCheck("必要素材", if (hasContent) PASSED else WARNING,
                    if (hasContent) "${mapping.checklist.resourceIds.size} 项素材，${mapping.checklist.settingIds.size} 项设置" else "方案只有封面和主题信息"),
                KmeerExportCheck("资源大小", PASSED,
                    "$bytes 字节，Kmeext 单条目上限 64 MiB（Kmeer 构建器视频可至 160 MiB）"),
                hostModuleCheck(mapping),
                KmeerExportCheck("混搭资格", if (scheme.layers.size > 1) WARNING else PASSED,
                    "多层方案将按 QQ 浅色预览合并".takeIf { scheme.layers.size > 1 }),
                KmeerExportCheck("无法导出的 Kmeext 效果", if (omissions.isEmpty()) PASSED else WARNING,
                    omissions.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.path} · ${it.reason}" }),
            )
        }
    }.getOrElse { listOf(KmeerExportCheck("无法读取当前方案", FAILED, it.message)) }

    override suspend fun export(scheme: Scheme, target: Uri, onProgress: (Float) -> Unit): Result<Unit> = interopResult {
        inTemporaryDirectory { directory ->
            onProgress(0f)
            val mapping = prepareCmo(load(scheme, directory))
            onProgress(.2f)
            val staged = directory.resolve("theme.cmo.png")
            Files.newOutputStream(staged).use { writeCmo(mapping.theme, directory, it) }
            onProgress(.8f)
            val output = app.contentResolver.openOutputStream(target, "wt") ?: error("无法写入所选位置")
            output.use { to -> Files.newInputStream(staged).use { it.copyTo(to) } }
            onProgress(1f)
        }
    }

    private suspend fun <T> inTemporaryDirectory(action: suspend (Path) -> T): T = withContext(Dispatchers.IO) {
        val directory = Files.createTempDirectory(app.cacheDir.toPath(), "kmeer-export-")
        try {
            action(directory)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private suspend fun load(id: String, directory: Path): KmeerExportMapping {
        val archive = directory.resolve("theme.kxtheme")
        manager.themes.export(id, Uri.fromFile(archive.toFile())).getOrThrow()
        val theme = LoadedTheme.load(archive)
        return theme.source.use { prepare(KmeerExportMapping.from(theme, directory.resolve("source-media"))) }
    }

    private suspend fun load(scheme: Scheme, directory: Path): KmeerExportMapping {
        val layer = scheme.layers.singleOrNull()
        if (scheme.overrides.isEmpty() && scheme.perConversation.isEmpty()) {
            if (scheme.layers.isEmpty()) return load(scheme.baseId, directory)
            if (layer != null && layer.include.isEmpty() && layer.exclude.isEmpty() &&
                manager.themes.details(layer.themeId)?.chain?.firstOrNull()?.id == scheme.baseId) {
                return load(layer.themeId, directory)
            }
        }

        // The public preview API resolves the active scheme. Guard the snapshot before and after reading.
        fun isCurrent() = manager.scheme.active.value.copy(updatedAtMillis = scheme.updatedAtMillis) == scheme
        check(isCurrent()) { "当前方案已改变，请重新打开导出面板" }
        val preview = manager.scheme.preview(HostApp.QQ, false)
        check(isCurrent()) { "当前方案已改变，请重新打开导出面板" }
        check(preview.issues.none { it.severity == ValidationIssue.Severity.ERROR }) { "当前方案无法解析" }
        val source = object : ThemeSource {
            override val description = scheme.name
            override fun list() = emptyList<String>()
            override fun exists(path: String) = preview.assets.exists(path)
            override fun size(path: String): Long? = preview.assets.size(path)
            override fun open(path: String): InputStream = preview.assets.open(path) ?: error("找不到素材 $path")
            override fun copyTo(path: String, output: OutputStream): Long = preview.assets.copyTo(path, output)
            override fun read(path: String): ByteArray = error("方案素材必须按流读取")

        }
        val manifest = ThemeManifest(1, scheme.baseId, LocalizedText.of(scheme.name),
            requireNotNull(SemVer.parseOrNull("1.0.0")), null, ThemeKind.BASE, null, setOf(HostTarget.QQ))
        val mapping = KmeerExportMapping.from(LoadedTheme(manifest, preview.theme, null, source), directory.resolve("source-media"))
        val extras = buildList {
            if (scheme.perConversation.isNotEmpty()) add(KmeerExportOmission("perConversation", "Kmeer 主题没有会话专属外观"))
            if (scheme.layers.isNotEmpty()) add(KmeerExportOmission("layers", "混搭已按 QQ 浅色外观合并"))
        }
        return prepare(mapping.copy(checklist = mapping.checklist.copy(omissions = mapping.checklist.omissions + extras)))
    }

    private fun prepare(mapping: KmeerExportMapping): KmeerExportMapping {
        val theme = mapping.theme
        val cover = theme.cover?.let {
            if (it.size >= 8 && it[0] == 0x89.toByte() && it[1] == 0x50.toByte()) it
            else it.reencodePng("主题封面") { true }
        } ?: theme.preview ?: neutralPreview()
        val preview = theme.preview ?: cover
        val omissions = if (theme.cover == null && theme.preview == null) mapping.checklist.omissions +
            KmeerExportOmission("preview", "原主题未附封面，已生成纯色 PNG") else mapping.checklist.omissions
        return mapping.copy(theme = theme.copy(cover = cover, preview = preview),
            checklist = mapping.checklist.copy(omissions = omissions))
    }

    private fun writeCmo(theme: KmeerTheme, directory: Path, output: OutputStream) {
        val key = ByteArray(64).also(SecureRandom()::nextBytes)
        val realm = directory.resolve("theme.realm")
        KmeerRealmWriter.write(app, realm, key, theme)
        CmoContainer.write(requireNotNull(theme.preview), key, realm, output)
    }

    private fun prepareCmo(input: KmeerExportMapping): KmeerExportMapping {
        val mapping = input.forCmoVideos()
        val theme = mapping.theme
        val payload = theme.resources.values.sumOf { it.sizes.values.sum() }
        if (payload > 256L * 1024 * 1024) throw KmeerFormatException("导出素材总量超过 256 MiB")
        for ((id, resource) in theme.resources) {
            if (id.endsWith("_anim_bg")) resource.sizes.values.forEach { KmeerVideoParts.lengths(it) }
        }
        val preview = compatibleCmoPreview(requireNotNull(theme.preview))
        val originalCover = requireNotNull(theme.cover)
        val maxCover = KmeerRealmWriter.MAX_KMEER_COVER_BYTES
        val cover = when {
            originalCover.size <= maxCover -> originalCover
            originalCover.contentEquals(theme.preview) && preview.size <= maxCover -> preview
            else -> originalCover.reencodePng("主题封面") { it.size <= maxCover }
        }
        return mapping.copy(theme = theme.copy(preview = preview, cover = cover))
    }

    private fun neutralPreview(): ByteArray = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xff353b48.toInt())
    }.toPng()

    private fun Bitmap.toPng(): ByteArray = try {
        ByteArrayOutputStream().also { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
    } finally {
        recycle()
    }
}

internal fun hostModuleCheck(mapping: KmeerExportMapping): KmeerExportCheck {
    val info = mapping.theme.info
    val used = buildList {
        add("全局 ${info.hostModule}")
        for ((key, label) in listOf("main" to "主页", "chat" to "聊天", "drawer" to "侧栏")) {
            info.hostOverrides[key]?.let { add("$label $it") }
        }
    }.joinToString(" · ")
    return KmeerExportCheck("宿主模块", if (mapping.hostRepairs.isEmpty()) PASSED else WARNING,
        (listOf(used) + mapping.hostRepairs).joinToString("\n"))
}

internal inline fun <T> interopResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
