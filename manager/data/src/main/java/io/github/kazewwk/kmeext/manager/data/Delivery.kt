package io.github.kazewwk.kmeext.manager.data

import android.util.Log
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.ZipFile

internal class Delivery(
    root: File,
    private val remote: () -> FrameworkService?,
    val legacy: Boolean,
) {
    private val lock = Any()
    private val bundleLock = Any()
    private val directory = File(root, "delivery").ensureDirectory()
    private val pointers = File(directory, "pointers.json")
    private val sequence = File(directory, "generation.json")
    private var local = pointers.readJson() ?: emptyJson
    private var reserved = sequence.readJson()?.number("generation") ?: 0

    fun currentFile(key: String): File? = synchronized(lock) {
        local.text(key)?.let { File(directory, it).takeIf(File::isFile) }
    }

    fun openCurrent(key: String): ParcelFileDescriptor? = synchronized(lock) {
        currentFile(key)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    fun preferences(): JsonObject = synchronized(lock) { local }

    fun bundleWasCleared(): Boolean = synchronized(lock) {
        local.number("cleanupSeq") != null && local.text("bundle") == null
    }

    private fun requireModern() = remote() ?: error("框架远程配置服务未连接")

    fun publishedKmeerLab(): String = synchronized(lock) {
        local.text(PUBLISHED_KMEER_LAB) ?: "{}"
    }

    data class BundleThemes(val ids: Set<String>, val hosts: Set<HostTarget>)

    private var bundleThemes: Pair<String, BundleThemes?>? = null

    fun publishedThemes(): BundleThemes? = synchronized(lock) {
        val current = currentFile("bundle") ?: return@synchronized null
        bundleThemes?.takeIf { it.first == current.name }?.let { return@synchronized it.second }
        resultOf {
            BundleReader.open(current.toPath()).use { bundle ->
                BundleThemes(bundle.sources.mapTo(linkedSetOf()) { it.id }, bundle.targets)
            }
        }.getOrNull().also { bundleThemes = current.name to it }
    }

    fun publishBundle(
        kmeerLab: KmeerLab = KmeerLab(), validate: () -> Unit = {}, build: (Long, File) -> Unit,
    ): PublishedBundle = synchronized(bundleLock) {
        val service = if (legacy) null else requireModern()
        val version = synchronized(lock) {
            val remoteVersion = (service?.preferences()?.get("bundleVersion") as? Number)?.toLong() ?: 0
            val fileVersions = service?.listFiles().orEmpty().mapNotNull {
                BUNDLE_NAME.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull()
            }
            nextGeneration(maxOf(remoteVersion, fileVersions.maxOrNull() ?: 0))
        }
        val name = "kmeext-b-$version.kxbundle"
        val pending = File.createTempFile(".bundle-", ".tmp", directory)
        try {
            validate()
            build(version, pending)
            val contentHash = pending.bundleContentHash()
            synchronized(lock) {
                validate()
                if (service != null) check(service === remote()) { "发布期间框架连接已变更，请重试" }
                val prefs = service?.preferences()
                val remoteFiles = service?.listFiles().orEmpty()
                val current = currentFile("bundle")
                val currentVersion = local.number("bundleVersion")
                val remoteCurrent = prefs?.get("bundle") as? String
                val at = System.currentTimeMillis()
                val present = service == null || (remoteCurrent == current?.name && remoteCurrent in remoteFiles &&
                    (prefs?.get("bundleVersion") as? Number)?.toLong() == currentVersion &&
                    prefs?.get("bundleSha256") == local.text("bundleSha256"))
                if (current != null && currentVersion != null && present &&
                    contentHash != null && current.bundleContentHash() == contentHash
                ) {
                    val previous = local.text("previousBundle") ?: remoteFiles
                        .filter { (bundleGeneration(it) ?: Long.MAX_VALUE) < currentVersion }.maxByOrNull(::bundleGenerationOrZero)
                    pruneRemote(service, BUNDLE_NAME, setOfNotNull(current.name, previous))
                    return@synchronized PublishedBundle(currentVersion, local.number("bundlePublishedAt") ?: current.lastModified(), current.length())
                }
                val previous = local.text("bundle")?.takeIf { it in remoteFiles } ?: remoteCurrent
                val values = mapOf("bundle" to name, "bundleVersion" to version, "bundleSha256" to pending.sha256())
                deliver(service, "bundle", name, pending, values, BUNDLE_NAME, remoteCurrent,
                    mapOf("previousBundle" to previous, "bundlePublishedAt" to at,
                        PUBLISHED_KMEER_LAB to kmeerLab.toHostJson().toString()), validate)
                PublishedBundle(version, at, File(directory, name).length())
            }
        } finally {
            pending.delete()
        }
    }

    fun publishAdaptation(cache: AdaptationCache) = synchronized(lock) {
        val service = if (legacy) null else requireModern()
        val key = adaptKey(cache.app)
        val pattern = adaptName(cache.app)
        val remoteCurrent = service?.preferences()?.get(key) as? String
        val remoteMax = service?.listFiles().orEmpty().mapNotNull {
            pattern.matchEntire(it)?.groupValues?.get(2)?.toLongOrNull()
        }.maxOrNull() ?: 0
        val name = "kmeext-adapt-${cache.app.packageName}-${cache.versionCode}-${nextGeneration(remoteMax)}.json"
        val temp = File.createTempFile(".adapt-", ".tmp", directory)
        try {
            temp.writeJson(cache.json)
            deliver(service, key, name, temp, mapOf(key to name), pattern, remoteCurrent)
        } finally {
            temp.delete()
        }
    }

    private fun deliver(
        service: FrameworkService?, key: String, name: String, pending: File,
        values: Map<String, Any?>, pattern: Regex, remoteCurrent: String?,
        localMetadata: Map<String, Any?> = emptyMap(),
        validate: () -> Unit = {},
    ) {
        val previous = local.text(key)
        val target = File(directory, name)
        // Stage the complete local copy first. Its pointer remains unchanged during the remote commit.
        RandomAccessFile(pending, "rw").use { it.fd.sync() }
        validate()
        target.replaceWith(pending)
        service?.writeFile(name, target)
        validate()
        service?.commit(values)
        updateLocal(values + localMetadata)
        pruneLocal(pattern, setOfNotNull(name, previous))
        // After a failed binder commit the client's preferences may contain speculative values.
        // Prefer the last locally acknowledged pointer if that remote file still exists.
        pruneRemote(service, pattern, setOf(name), previous, remoteCurrent)
    }

    fun clearAdaptation(app: HostApp?) = synchronized(lock) {
        val apps = app?.let(::listOf) ?: HostApp.entries
        val service = if (legacy) null else requireModern()
        val values = apps.associate { adaptKey(it) to null }
        service?.commit(values)
        updateLocal(values)
        for (host in apps) {
            val pattern = adaptName(host)
            pruneLocal(pattern, emptySet())
            pruneRemote(service, pattern, emptySet())
        }
    }

    fun settings(values: Map<String, Any?>) = synchronized(lock) {
        updateLocal(values)
        if (!legacy) remote()?.let { service ->
            resultOf { service.commit(values) }.onFailure {
                Log.w("KmeextDelivery", "本地设置已保存，框架连接恢复后将重试同步", it)
            }
        }
    }

    fun syncSettings(service: FrameworkService, values: Map<String, Any?>) = synchronized(lock) {
        if (!legacy && service === remote()) service.commit(values)
    }

    fun increment(key: String) = synchronized(lock) {
        val service = if (legacy) null else requireModern()
        val values = mapOf(key to nextSequence(key, service))
        service?.commit(values)
        updateLocal(values)
    }

    fun cleanupHosts() = synchronized(bundleLock) {
        synchronized(lock) {
            val service = if (legacy) null else requireModern()
            val values = BUNDLE_KEYS.associateWith { null } + ("cleanupSeq" to nextSequence("cleanupSeq", service))
            service?.commit(values)
            updateLocal(values + mapOf("previousBundle" to null, "bundlePublishedAt" to null, PUBLISHED_KMEER_LAB to null))
            pruneLocal(BUNDLE_NAME, emptySet())
            deleteRemoteFiles(service, BUNDLE_NAME, emptySet())
        }
    }

    private fun nextSequence(key: String, service: FrameworkService?): Long {
        val remoteSeq = (service?.preferences()?.get(key) as? Number)?.toLong() ?: 0
        return Math.addExact(maxOf(remoteSeq, local.number(key) ?: 0), 1L)
    }

    fun rememberedHosts(): Set<HostApp> = synchronized(lock) {
        val scope = local.text("frameworkHostScope").orEmpty().split(',')
        HostApp.entries.filterTo(linkedSetOf()) { it.packageName in scope }
    }

    fun rememberHosts(hosts: Set<HostApp>) = synchronized(lock) {
        if (hosts.isNotEmpty() && hosts != rememberedHosts()) {
            updateLocal(mapOf("frameworkHostScope" to hosts.joinToString(",") { it.packageName }))
        }
    }

    fun reconcile(service: FrameworkService) = synchronized(lock) {
        if (legacy || service !== remote()) return@synchronized
        val remotePrefs = service.preferences()
        val updates = mutableMapOf<String, Any?>()
        val controls = listOf("safeModeResetSeq", "cleanupSeq") + HostApp.entries.map(::reloadKey)
        for (key in controls) {
            val localSequence = local.number(key) ?: continue
            if (localSequence > ((remotePrefs[key] as? Number)?.toLong() ?: 0)) updates[key] = localSequence
        }

        val bundle = local.text("bundle")
        val version = local.number("bundleVersion")
        val remoteVersion = (remotePrefs["bundleVersion"] as? Number)?.toLong() ?: 0
        val files = service.listFiles()
        if (bundle != null && version != null && remoteVersion <= version) {
            val hash = local.text("bundleSha256")
            if (remoteVersion < version || remotePrefs["bundle"] != bundle ||
                remotePrefs["bundleSha256"] != hash || bundle !in files
            ) {
                val source = currentFile("bundle") ?: error("找不到上次推送的主题包")
                if (bundle !in files && remotePrefs["bundle"] == bundle) {
                    // A failed rewrite must leave no pointer to an incomplete file.
                    service.commit(BUNDLE_KEYS.associateWith { null })
                }
                service.writeFile(bundle, source)
                updates += mapOf("bundle" to bundle, "bundleVersion" to version, "bundleSha256" to hash)
            }
        } else if (bundle == null && "cleanupSeq" in updates) {
            BUNDLE_KEYS.forEach { updates[it] = null }
        }
        for (key in HostApp.entries.map(::adaptKey)) {
            val name = local.text(key) ?: continue
            if (remotePrefs[key] != null) continue
            val source = currentFile(key) ?: continue
            service.writeFile(name, source)
            updates[key] = name
        }
        if (updates.isNotEmpty()) service.commit(updates)
    }

    private fun updateLocal(values: Map<String, Any?>) {
        val next = local.toMutableMap()
        for ((key, value) in values) {
            when (value) {
                null -> next.remove(key)
                is Number -> next[key] = JsonPrimitive(value)
                is String -> next[key] = JsonPrimitive(value)
                is Boolean -> next[key] = JsonPrimitive(value)
                else -> error("不支持的首选项类型")
            }
        }
        val json = JsonObject(next)
        pointers.writeJson(json)
        local = json
    }

    private fun nextGeneration(minimum: Long): Long {
        val next = Math.addExact(maxOf(reserved, minimum, local.number("bundleVersion") ?: 0), 1L)
        sequence.writeJson(JsonObject(mapOf("generation" to JsonPrimitive(next))))
        reserved = next
        return next
    }

    private fun pruneLocal(pattern: Regex, keep: Set<String>) {
        directory.listFiles().orEmpty().filter { pattern.matches(it.name) && it.name !in keep }.forEach(File::delete)
    }

    private fun pruneRemote(
        service: FrameworkService?, pattern: Regex, keep: Set<String>,
        acknowledged: String? = null, remoteCurrent: String? = null,
    ) {
        resultOf {
            val previous = acknowledged?.takeIf { it in service?.listFiles().orEmpty() } ?: remoteCurrent
            deleteRemoteFiles(service, pattern, keep + setOfNotNull(previous))
        }.onFailure { Log.w("KmeextDelivery", "远程文件清理将在下次发布重试", it) }
    }

    private fun deleteRemoteFiles(service: FrameworkService?, pattern: Regex, keep: Set<String>) {
        if (service == null) return
        var failure: Throwable? = null
        for (name in service.listFiles().filter { pattern.matches(it) && it !in keep }) {
            resultOf { service.deleteFile(name) }.onFailure { failure = it }
        }
        failure?.let { throw it }
    }

    private fun bundleGeneration(name: String): Long? =
        BUNDLE_NAME.matchEntire(name)?.groupValues?.get(1)?.toLongOrNull()

    private fun bundleGenerationOrZero(name: String) = bundleGeneration(name) ?: 0L

    companion object {
        private const val PUBLISHED_KMEER_LAB = "publishedKmeerLab"
        private val BUNDLE_KEYS = listOf("bundle", "bundleVersion", "bundleSha256")
        private val BUNDLE_NAME = Regex("kmeext-b-([0-9]+)\\.kxbundle")
        fun adaptKey(app: HostApp) = "adapt.${app.packageName}"
        fun reloadKey(app: HostApp) = "reloadSeq.${app.packageName}"
        private fun adaptName(app: HostApp) = Regex("kmeext-adapt-${Regex.escape(app.packageName)}-([0-9]+)-([0-9]+)\\.json")
    }
}

internal data class PublishedBundle(val version: Long, val atMillis: Long, val bytes: Long)

/** The three manifests contain the views, rules and SHA-256 of every referenced asset. */
private fun File.bundleContentHash(): String? = resultOf {
    ZipFile(this).use { zip ->
        val parts = listOf("resolved.json", "rules.json", "index.json").map { name ->
            val entry = zip.getEntry(name) ?: error("Bundle is missing $name")
            val json = zip.getInputStream(entry).use { ThemeJson.parseObject(it.readBytes(), name) }
            canonicalJson(if (name == "resolved.json") JsonObject(json - "bundleVersion" - "generatedAt") else json)
        }
        val bytes = JsonArray(parts).toString().encodeToByteArray()
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}.getOrNull()

private fun canonicalJson(value: JsonElement): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.toSortedMap().mapValues { canonicalJson(it.value) })
    is JsonArray -> JsonArray(value.map(::canonicalJson))
    else -> value
}
