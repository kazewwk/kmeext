package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FeatureIssue
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

internal data class HostReport(
    val lastSeen: Long? = null,
    val loadedBundle: Long? = null,
    val adaptation: Adaptation = Adaptation.Unknown,
    val safeMode: SafeModeState = SafeModeState.Normal,
    val versionCode: Long? = null,
    val hostMode: String? = null,
    val transparencyDisabled: Boolean = false,
)

internal class StatusStore(root: File) {
    private val file = File(root, "hosts.json")
    private val _reports = MutableStateFlow(file.readJson()?.let { json ->
        HostApp.entries.mapNotNull { app -> json.objectAt(app.packageName)?.let { app to decodeReport(it) } }.toMap()
    }.orEmpty())
    val reports = _reports.asStateFlow()
    val queries = MutableStateFlow<Map<HostApp, HostQueryResult>>(emptyMap())

    fun effectiveReports(provider: Map<HostApp, HostReport>, pull: Map<HostApp, HostQueryResult>): Map<HostApp, HostReport> {
        val now = System.currentTimeMillis()
        return HostApp.entries.associateWith { app ->
            val report = provider[app] ?: HostReport()
            val queried = pull[app]
            val fresh = report.lastSeen?.let { now - it in 0..30_000 && it >= (queried?.requestedAt ?: 0) } == true
            val response = queried?.report
            val effective = response ?: if (fresh) report else report.copy(lastSeen = null, loadedBundle = null)
            val modeReport = if (response?.hostMode != null &&
                (report.hostMode == null || (response.lastSeen ?: 0) >= (report.lastSeen ?: 0))) response else report
            effective.copy(hostMode = modeReport.hostMode, transparencyDisabled = modeReport.transparencyDisabled)
        }
    }

    @Synchronized
    fun update(app: HostApp, change: (HostReport) -> HostReport) {
        val current = _reports.value
        val report = change(current[app] ?: HostReport())
        val next = current + (app to report)
        if (next != current) {
            file.writeJson(JsonObject(next.mapKeys { it.key.packageName }.mapValues { encodeReport(it.value) }))
            _reports.value = next
        }
    }

    private fun encodeReport(report: HostReport) = buildJsonObject {
        put("lastSeenMillis", report.lastSeen)
        put("loadedBundleVersion", report.loadedBundle)
        put("versionCode", report.versionCode)
        put("hostMode", report.hostMode)
        put("transparencyDisabled", report.transparencyDisabled)
        put("adaptation", buildJsonObject {
            val adapt = report.adaptation
            put("status", adapt.status.name)
            put("located", adapt.located)
            put("total", adapt.total)
            put("computedAtMillis", adapt.computedAtMillis)
            put("missing", JsonArray(adapt.missing.map { issue ->
                buildJsonObject {
                    put("key", issue.key)
                    put("title", issue.title)
                    put("detail", issue.detail)
                }
            }))
        })
        put("safeMode", buildJsonObject {
            val state = report.safeMode
            put("level", state.level.name)
            put("reason", state.reason)
            put("sinceMillis", state.sinceMillis)
        })
    }

    private fun decodeReport(json: JsonObject): HostReport {
        val adapt = json.objectAt("adaptation")
        val safe = json.objectAt("safeMode")
        val adaptation = adapt?.let {
            Adaptation(
                enumValue(it.text("status"), Adaptation.Status.UNKNOWN),
                it.number("located")?.toInt() ?: 0,
                it.number("total")?.toInt() ?: 0,
                (it["missing"] as? JsonArray).orEmpty().mapNotNull { value ->
                    val issue = value as? JsonObject ?: return@mapNotNull null
                    FeatureIssue(issue.text("key").orEmpty(), issue.text("title").orEmpty(), issue.text("detail").orEmpty())
                },
                it.number("computedAtMillis"),
            )
        } ?: Adaptation.Unknown
        val safeMode = safe?.let {
            SafeModeState(enumValue(it.text("level"), SafeModeState.Level.NORMAL), it.text("reason"), it.number("sinceMillis"))
        } ?: SafeModeState.Normal
        return HostReport(json.number("lastSeenMillis"), json.number("loadedBundleVersion"), adaptation, safeMode,
            json.number("versionCode"), json.text("hostMode"), json.flag("transparencyDisabled") ?: false)
    }
}

internal inline fun <reified E : Enum<E>> enumValue(text: String?, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == text } ?: fallback
