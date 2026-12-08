package io.github.kazewwk.kmeext.engine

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
    private val skips = ArrayDeque<String>()
    private var diagnosticPage: DiagnosticPage? = null
    private var hostMode: HostMode? = null
    private var transparencyDisabled = false

    internal data class DiagnosticPage(
        val key: String, val dark: Boolean?, val version: Long?,
        val hostMode: HostMode = HostMode.DEFAULT, val transparencyDisabled: Boolean = false,
    )
    internal data class Layer(val key: String, val mounted: Boolean, val width: Int, val height: Int)

    internal fun setPage(page: DiagnosticPage?) = synchronized(lock) {
        val changed = page != diagnosticPage
        if (changed) skips.clear()
        diagnosticPage = page
        if (page != null) setHostMode(page.hostMode, page.transparencyDisabled)
        changed
    }

    internal fun setHostMode(mode: HostMode, disabled: Boolean) = synchronized(lock) {
        hostMode = mode
        transparencyDisabled = disabled
    }

    private fun Bundle.writeHostMode() {
        hostMode?.let {
            putString("hostMode", it.name)
            putBoolean("transparencyDisabled", transparencyDisabled)
        }
    }

    internal fun skip(reason: String) = synchronized(lock) {
        if (diagnosticPage == null) return@synchronized
        val skip = reason.take(256)
        skips.remove(skip)
        if (skips.size == SKIP_LIMIT) skips.removeFirst()
        skips.addLast(skip)
    }

    fun heartbeat(versionCode: Long, bundleVersion: Long?, mode: SafeMode.Level) {
        synchronized(lock) {
            version = versionCode
            this.bundleVersion = bundleVersion ?: 0
            setMode(mode)
        }
        val payload = synchronized(lock) {
            Bundle().apply {
                putLong("versionCode", versionCode)
                putLong("loadedBundleVersion", bundleVersion ?: 0)
                putString("safeMode", mode.name)
                writeHostMode()
            }
        }
        report("heartbeat", payload)
    }

    fun log(message: String, level: String = "warn", tag: String = "Kmeext") {
        val entry = Bundle().apply {
            putLong("atMillis", System.currentTimeMillis())
            putString("level", level)
            putString("tag", tag.take(128))
            putString("message", message.take(4096))
        }
        synchronized(lock) {
            if (logs.size == LOG_LIMIT) logs.removeFirst()
            logs.addLast(entry)
            if (SKIPPED_STYLE.containsMatchIn(message)) skip(message)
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
    internal fun snapshot(layers: List<Layer> = emptyList(), foreground: Boolean = true): Bundle = synchronized(lock) {
        Bundle().apply {
            putLong("versionCode", version)
            putString("kmeextVersion", Engine.KMEEXT_VERSION)
            writeHostMode()
            putLong("loadedBundleVersion", bundleVersion)
            putString("safeMode", safeMode.name)
            putLong("sinceMillis", safeModeSince)
            putAll(adaptation)
            val missing = adaptation.getParcelableArrayList<Bundle>("missing").orEmpty()
            putParcelableArrayList("missing", bounded(missing.asSequence(), 34_000))
            putParcelableArrayList("logs", bounded(logs.asReversed().asSequence(), 50_000))
            diagnosticPage?.let { page ->
                putBundle("diagnostic", Bundle().apply {
                    putString("page", page.key.take(128))
                    putBoolean("foreground", foreground)
                    putString("hostMode", page.hostMode.name)
                    putBoolean("transparencyDisabled", page.transparencyDisabled)
                    page.dark?.let { putString("view", if (it) "dark" else "light") }
                    putParcelableArrayList("layers", ArrayList(layers.map { layer ->
                        Bundle().apply {
                            putString("key", layer.key)
                            putBoolean("mounted", layer.mounted)
                            putInt("width", layer.width)
                            putInt("height", layer.height)
                        }
                    }))
                    putStringArrayList("skips", ArrayList(skips.asReversed()))
                })
            }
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
        const val SKIP_LIMIT = 12
        val SKIPPED_STYLE = Regex(
            """\b(skip(?:ped|ping)?|unavailable|excluded|rejected|unsupported|disabled)\b|could not|no active|no installed snapshot|跳过|缺少必需字段""",
            RegexOption.IGNORE_CASE,
        )
    }
}
