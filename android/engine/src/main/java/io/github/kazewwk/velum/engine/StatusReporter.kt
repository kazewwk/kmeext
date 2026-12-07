package io.github.kazewwk.velum.engine

import android.os.Bundle
import android.os.Parcel
import java.util.concurrent.Executor

class StatusReporter(
    private val provider: HostProvider,
    private val pkg: String,
    private val worker: Executor,
) {
    private val lock = Any()
    private var version = 0L
    private var bundleVersion = 0L
    private var safeMode = SafeMode.Level.NORMAL
    private var safeModeSince = 0L
    private var adaptation = Bundle()
    private val logs = ArrayDeque<Bundle>()

    fun heartbeat(versionCode: Long, bundleVersion: Long?, mode: SafeMode.Level) {
        synchronized(lock) {
            version = versionCode
            this.bundleVersion = bundleVersion ?: 0
            setMode(mode)
        }
        report("heartbeat", Bundle().apply {
            putLong("versionCode", versionCode)
            putLong("loadedBundleVersion", bundleVersion ?: 0)
            putString("safeMode", mode.name)
        })
    }

    fun log(message: String, level: String = "warn", tag: String = "Velum") {
        val entry = Bundle().apply {
            putLong("atMillis", System.currentTimeMillis())
            putString("level", level)
            putString("tag", tag.take(128))
            putString("message", message.take(4096))
        }
        synchronized(lock) {
            if (logs.size == LOG_LIMIT) logs.removeFirst()
            logs.addLast(entry)
        }
        report("log", entry)
    }

    fun adaptReport(cache: AdaptationCache, found: FinderResults) {
        val missing = cache.matches.failures.mapValues { it.value.wire } +
            found.invalidDescriptors.associateWith { "descriptor could not be restored" }
        val payload = Bundle().apply {
            putLong("computedAtMillis", System.currentTimeMillis())
            putInt("located", found.keys.size)
            putInt("total", found.keys.size + missing.size)
            putParcelableArrayList("missing", ArrayList(missing.map { (key, reason) -> Bundle().apply {
                putString("key", key)
                putString("title", found.title(key))
                putString("detail", reason)
            } }))
        }
        synchronized(lock) { adaptation = payload }
        report("adaptReport", payload)
    }

    internal fun clearAdaptation() {
        synchronized(lock) { adaptation = Bundle() }
        report("adaptReport", Bundle())
    }

    fun safeMode(mode: SafeMode.Level) {
        val since = synchronized(lock) {
            setMode(mode)
            safeModeSince
        }
        report("safeMode", Bundle().apply {
            putString("level", mode.name)
            putLong("sinceMillis", since)
        })
    }

    internal fun resendState() = synchronized(lock) {
        safeMode(safeMode)
        heartbeat(version, bundleVersion, safeMode)
        report("adaptReport", adaptation)
    }

    private fun setMode(mode: SafeMode.Level) {
        if (mode != safeMode) {
            safeMode = mode
            safeModeSince = System.currentTimeMillis()
        }
    }

    @Suppress("DEPRECATION")
    internal fun snapshot(): Bundle = synchronized(lock) {
        Bundle().apply {
            putLong("versionCode", version)
            putString("velumVersion", Engine.VELUM_VERSION)
            putLong("loadedBundleVersion", bundleVersion)
            putString("safeMode", safeMode.name)
            putLong("sinceMillis", safeModeSince)
            putAll(adaptation)
            val missing = adaptation.getParcelableArrayList<Bundle>("missing").orEmpty()
            putParcelableArrayList("missing", bounded(missing.asSequence(), 40_000))
            putParcelableArrayList("logs", bounded(logs.asReversed().asSequence(), 52_000))
        }
    }

    /** Budget for typed-list metadata as well as each Bundle's serialized contents. */
    private fun bounded(entries: Sequence<Bundle>, budget: Int): ArrayList<Bundle> {
        val parcel = Parcel.obtain()
        return try {
            val result = ArrayList<Bundle>()
            var remaining = budget
            for (entry in entries) {
                parcel.setDataPosition(0)
                parcel.setDataSize(0)
                parcel.writeBundle(entry)
                remaining -= parcel.dataSize() + 128
                if (remaining < 0) break
                result.add(entry)
            }
            result
        } finally {
            parcel.recycle()
        }
    }

    private fun report(method: String, payload: Bundle) {
        runCatching {
            worker.execute { runCatching { provider.use { it.call(method, pkg, payload) } } }
        }
    }

    private companion object {
        const val LOG_LIMIT = 64
    }
}
