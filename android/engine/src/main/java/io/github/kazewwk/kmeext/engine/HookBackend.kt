package io.github.kazewwk.kmeext.engine

import android.app.Application
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.render.RenderQuality
import io.github.kazewwk.kmeext.render.RenderSettings
import java.lang.reflect.Executable

interface HookBackend {
    val config: ConfigSource
    fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable
    fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any?
    fun deoptimize(member: Executable): Boolean = false
    fun log(message: String, error: Throwable? = null)
}

class HookCall(val receiver: Any?, val args: Array<Any?>) {
    var returnsEarly: Boolean = false
        private set
    var earlyResult: Any? = null
        private set

    fun returnEarly(result: Any?) {
        earlyResult = result
        returnsEarly = true
    }

    internal fun clearEarlyReturn() {
        returnsEarly = false
        earlyResult = null
    }
}

/** Before can edit arguments, after can edit a successful result, and replace may call the next hook. */
data class HookCallbacks(
    val before: ((HookCall) -> Unit)? = null,
    val after: ((HookCall, Any?) -> Any?)? = null,
    val replace: ((HookCall, () -> Any?) -> Any?)? = null,
)

interface ConfigSource {
    fun attach(app: Application) {}
    fun attach(app: Application, provider: HostProvider) = attach(app)
    fun settings(): EngineSettings?
    fun bundleExists(name: String): Boolean? = null
    fun openBundle(name: String): ParcelFileDescriptor?
    fun openAdaptation(name: String): ParcelFileDescriptor?
    fun listen(onChanged: () -> Unit): AutoCloseable?
}

data class EngineSettings(
    val bundle: String? = null,
    val bundleSha256: String? = null,
    val bundleVersion: Long? = null,
    val render: RenderSettings = RenderSettings(),
    val disabled: Set<String> = emptySet(),
    val safeModeResetSeq: Long = 0,
    val adaptation: String? = null,
    val verbose: Boolean = false,
    val reloadSeq: Long = 0,
    val cleanupSeq: Long = 0,
    val hostQueryEnabled: Boolean = true,
) {
    companion object {
        fun from(values: Map<String, *>, pkg: String): EngineSettings {
            fun number(key: String) = values[key]?.toString()?.toLongOrNull()
            fun flag(key: String, default: Boolean) = values[key]?.toString()?.toBooleanStrictOrNull() ?: default
            return EngineSettings(
                bundle = remoteName(values["bundle"]),
                bundleSha256 = values["bundleSha256"] as? String,
                bundleVersion = number("bundleVersion"),
                render = RenderSettings(
                    RenderQuality.entries.firstOrNull { it.name.equals(values["quality"] as? String, true) }
                        ?: RenderQuality.HIGH,
                    number("fpsCap")?.coerceIn(1, 240)?.toInt() ?: 60,
                    flag("pauseOnPowerSave", true),
                ),
                disabled = (values["features"] as? String).orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toSet(),
                safeModeResetSeq = number("safeModeResetSeq") ?: 0,
                adaptation = remoteName(values["adapt.$pkg"]),
                verbose = flag("verbose", false),
                cleanupSeq = number("cleanupSeq") ?: 0,
                hostQueryEnabled = flag("hostQueryEnabled", true),
                reloadSeq = number("reloadSeq.$pkg") ?: number("reloadSeq") ?: 0,
            )
        }

        private fun remoteName(value: Any?) = (value as? String)?.takeIf {
            it.isNotBlank() && it != "." && it != ".." && '/' !in it && '\\' !in it
        }
    }
}
