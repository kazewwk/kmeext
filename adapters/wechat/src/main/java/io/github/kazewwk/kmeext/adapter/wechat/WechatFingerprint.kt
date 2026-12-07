package io.github.kazewwk.kmeext.adapter.wechat

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.io.File
import java.util.Properties
import java.util.zip.ZipFile

internal object WechatFingerprint {
    private val loadedPatch = Regex("""(?:^|/)patch-([a-fA-F0-9]{8,64})(?:[/."\s]|$)""")

    @Suppress("DEPRECATION")
    fun fromHost(app: Application, loader: ClassLoader): String {
        val info = app.packageManager.getApplicationInfo(WECHAT, PackageManager.GET_META_DATA)
        val files = (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).distinct().map(::File)
        val tinker = File(info.dataDir, "tinker")
        val patchInfo = runCatching {
            File(tinker, "patch.info").inputStream().use { Properties().apply { load(it) } }
        }.getOrNull()
        val loaded = loadedPatch.find(loader.toString())?.groupValues?.get(1)
        val recorded = patchInfo?.getProperty("old")?.takeIf { it.matches(Regex("[a-fA-F0-9]{32}")) }
        val patch = recorded?.takeIf { loaded == null || it.startsWith(loaded, ignoreCase = true) } ?: loaded
        val patchTinkerId = patch?.let { readPatchTinkerId(tinker, it) }
        return format(patchTinkerId ?: tinkerId(info), patch.orEmpty(), files)
    }

    fun fromApk(info: ApplicationInfo, files: List<File>): String = format(tinkerId(info), "", files)

    private fun tinkerId(info: ApplicationInfo) = info.metaData?.getString("TINKER_ID").orEmpty()

    internal fun format(tinkerId: String, patchId: String, files: List<File>): String =
        "${tinkerId.length}:$tinkerId:${patchId.length}:$patchId:${files.sumOf(File::length)}:${files.maxOfOrNull(File::lastModified) ?: 0}"

    private fun readPatchTinkerId(tinker: File, patch: String): String? = runCatching {
        val name = "patch-${patch.take(8)}"
        ZipFile(File(tinker, "$name/$name.apk")).use { zip ->
            val metadata = zip.getEntry("assets/package_meta.txt") ?: return@use null
            if (metadata.size !in 1..65536) return@use null
            zip.getInputStream(metadata).use { input ->
                Properties().apply { load(input) }.getProperty("NEW_TINKER_ID")?.takeIf(String::isNotBlank)
            }
        }
    }.getOrNull()
}
