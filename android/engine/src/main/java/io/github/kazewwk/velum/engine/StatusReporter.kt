package io.github.kazewwk.velum.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import java.util.concurrent.Executor

class StatusReporter(
    private val resolver: ContentResolver,
    private val pkg: String,
    private val worker: Executor,
) {
    fun heartbeat(versionCode: Long, bundleVersion: Long?, mode: SafeMode.Level) = report("heartbeat") {
        putLong("versionCode", versionCode)
        putLong("loadedBundleVersion", bundleVersion ?: 0)
        putString("safeMode", mode.name)
    }

    fun log(message: String, level: String = "warn", tag: String = "Velum") = report("log") {
        putString("level", level)
        putString("tag", tag)
        putString("message", message.take(4096))
    }

    fun adaptReport(cache: AdaptationCache, found: FinderResults) = report("adaptReport") {
        val missing = cache.matches.failures.mapValues { it.value.wire } +
            found.invalidDescriptors.associateWith { "descriptor could not be restored" }
        putString("cache", cache.encode())
        putInt("located", found.keys.size)
        putInt("total", found.keys.size + missing.size)
        putParcelableArrayList("missing", ArrayList(missing.map { (key, reason) -> Bundle().apply {
            putString("key", key)
            putString("title", found.title(key))
            putString("detail", reason)
        } }))
    }

    fun safeMode(mode: SafeMode.Level) = report("safeMode") {
        putString("level", mode.name)
    }

    private fun report(method: String, fill: Bundle.() -> Unit) {
        runCatching {
            worker.execute {
                runCatching {
                    resolver.call(URI, method, pkg, Bundle().apply { putString("pkg", pkg); fill() })
                }
            }
        }
    }

    companion object {
        val URI: Uri = Uri.parse("content://io.github.kazewwk.velum.status")
    }
}
