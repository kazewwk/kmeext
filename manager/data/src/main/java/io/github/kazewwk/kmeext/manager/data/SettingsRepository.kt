package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.Feature
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ManagerSettings
import io.github.kazewwk.kmeext.manager.api.Quality
import io.github.kazewwk.kmeext.manager.api.SettingsRepository
import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream

internal class DefaultSettingsRepository(
    private val context: Context,
    private val delivery: Delivery,
    private val reports: StatusStore,
    framework: DefaultFrameworkRepository,
    worker: CoroutineScope,
    private val catalog: FinderCatalog = FinderCatalog.Empty,
) : SettingsRepository {
    private val lock = Any()
    private val _settings = MutableStateFlow(decodeSettings(delivery.preferences()))
    override val settings = _settings.asStateFlow()

    init {
        worker.launch {
            framework.remote.collect { service ->
                if (service != null) synchronized(lock) {
                    resultOf { delivery.syncSettings(service, _settings.value.preferences()) }
                        .onFailure { Log.w("KmeextSettings", "无法同步框架设置", it) }
                }
            }
        }
    }

    override suspend fun update(transform: (ManagerSettings) -> ManagerSettings) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val requested = transform(_settings.value)
            val next = requested.copy(
                fpsCap = requested.fpsCap.coerceAtLeast(1),
                features = Feature.entries.associateWith { requested.features[it] != false },
            )
            if (next != _settings.value) {
                try {
                    delivery.settings(next.preferences())
                    if (delivery.legacy) context.contentResolver.notifyChange(StatusProvider.URI, null)
                } finally {
                    _settings.value = decodeSettings(delivery.preferences())
                }
            }
        }
    }

    override suspend fun resetSafeMode(): Result<Unit> = ioResult {
        delivery.increment("safeModeResetSeq")
    }

    override suspend fun clearAdaptationCache(app: HostApp?): Result<Unit> = ioResult {
        delivery.clearAdaptation(app)
        for (host in app?.let(::listOf) ?: HostApp.entries) {
            reports.update(host) { it.copy(adaptation = Adaptation.Unknown) }
        }
    }

    override suspend fun importAdaptationOverride(source: Uri): Result<Unit> = ioResult {
        val output = ByteArrayOutputStream()
        context.readUri(source).use { it.copyBounded(output, ThemeJson.MAX_JSON_BYTES.toLong()) }
        val cache = AdaptationCache.parse(ThemeJson.parseObject(output.toByteArray(), "adaptation.json"))
        delivery.publishAdaptation(cache)
        val results = cache.json.objectAt("results")!!
        val failures = cache.json.objectAt("failures")!!
        val titles = catalog.forHost(cache.app).finders.associate { it.key to it.title }
        reports.update(cache.app) {
            it.copy(adaptation = adaptationFrom(results.keys, failures.keys.associateWith { key -> failures.text(key)!! }, titles))
        }
    }
}

internal const val HOST_QUERY_ENABLED = "hostQueryEnabled"

internal fun ManagerSettings.preferences(): Map<String, Any> = mapOf(
    "quality" to quality.name,
    "fpsCap" to fpsCap,
    "pauseOnPowerSave" to pauseOnPowerSave,
    "features" to Feature.entries.filter { features[it] == false }.joinToString(",") { it.name.lowercase() },
    "verbose" to verboseLog,
    HOST_QUERY_ENABLED to hostQueryEnabled,
)

internal fun decodeSettings(json: JsonObject): ManagerSettings {
    val disabled = json.text("features")?.split(',').orEmpty().toSet()
    return ManagerSettings(
        enumValue(json.text("quality"), Quality.AUTO),
        json.number("fpsCap")?.toInt() ?: 60,
        json.flag("pauseOnPowerSave") ?: true,
        Feature.entries.associateWith { it.name.lowercase() !in disabled },
        json.flag("verbose") ?: false,
        json.flag(HOST_QUERY_ENABLED) ?: true,
    )
}
