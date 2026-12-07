package io.github.kazewwk.velum.manager.data

import android.util.Log
import android.os.ParcelFileDescriptor
import io.github.kazewwk.velum.manager.api.HostApp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.RandomAccessFile

internal class Delivery(
    root: File,
    private val remote: () -> FrameworkService?,
    private val legacy: Boolean,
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

    fun publishBundle(build: (Long, File) -> Unit): PublishedBundle = synchronized(bundleLock) {
        val service = if (legacy) null else requireModern()
        val version = synchronized(lock) {
            val remoteVersion = (service?.preferences()?.get("bundleVersion") as? Number)?.toLong() ?: 0
            val fileVersions = service?.listFiles().orEmpty().mapNotNull {
                BUNDLE_NAME.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull()
            }
            nextGeneration(maxOf(remoteVersion, fileVersions.maxOrNull() ?: 0))
        }
        val name = "b-$version.vbundle"
        val pending = File.createTempFile(".bundle-", ".tmp", directory)
        try {
            build(version, pending)
            val bytes = pending.length()
            val values = mapOf("bundle" to name, "bundleVersion" to version, "bundleSha256" to pending.sha256())
            synchronized(lock) {
                if (service != null) check(service === remote()) { "发布期间框架连接已变更，请重试" }
                val remoteCurrent = service?.preferences()?.get("bundle") as? String
                deliver(service, "bundle", name, pending, values, BUNDLE_NAME, remoteCurrent)
            }
            PublishedBundle(version, System.currentTimeMillis(), bytes)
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
        val name = "adapt-${cache.app.packageName}-${cache.versionCode}-${nextGeneration(remoteMax)}.json"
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
    ) {
        val previous = local.text(key)
        val target = File(directory, name)
        // Stage the complete local copy first. Its pointer remains unchanged during the remote commit.
        RandomAccessFile(pending, "rw").use { it.fd.sync() }
        target.replaceWith(pending)
        service?.writeFile(name, target)
        service?.commit(values)
        updateLocal(values)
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

    fun settings(values: Map<String, Any?>, localOnly: Map<String, Any?> = emptyMap()) = synchronized(lock) {
        updateLocal(values + localOnly)
        if (!legacy) remote()?.let { service ->
            resultOf { service.commit(values) }.onFailure {
                Log.w("VelumDelivery", "本地设置已保存，框架连接恢复后将重试同步", it)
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

    fun cleanupHosts() = synchronized(lock) {
        val service = if (legacy) null else requireModern()
        val values = BUNDLE_KEYS.associateWith { null } + ("cleanupSeq" to nextSequence("cleanupSeq", service))
        service?.commit(values)
        updateLocal(values)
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
        if (service == null) return
        resultOf {
            val files = service.listFiles()
            val previous = acknowledged?.takeIf { it in files } ?: remoteCurrent
            for (name in files.filter { pattern.matches(it) && it !in keep && it != previous }) {
                service.deleteFile(name)
            }
        }.onFailure { Log.w("VelumDelivery", "远程文件清理将在下次发布重试", it) }
    }

    companion object {
        private val BUNDLE_KEYS = listOf("bundle", "bundleVersion", "bundleSha256")
        private val BUNDLE_NAME = Regex("b-([0-9]+)\\.vbundle")
        fun adaptKey(app: HostApp) = "adapt.${app.packageName}"
        fun reloadKey(app: HostApp) = "reloadSeq.${app.packageName}"
        private fun adaptName(app: HostApp) = Regex("adapt-${Regex.escape(app.packageName)}-([0-9]+)-([0-9]+)\\.json")
    }
}

internal data class PublishedBundle(val version: Long, val atMillis: Long, val bytes: Long)
