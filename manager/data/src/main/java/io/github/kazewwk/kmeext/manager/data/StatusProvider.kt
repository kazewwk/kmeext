package io.github.kazewwk.kmeext.manager.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FeatureIssue
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import java.io.FileNotFoundException

class StatusProvider internal constructor(private val suppliedStorage: ManagerStorage?) : ContentProvider() {
    constructor() : this(null)

    private val storage get() = suppliedStorage ?: ManagerStorage.get(requireNotNull(context))

    override fun onCreate() = true

    @Suppress("DEPRECATION")
    private fun requireHost(): HostApp {
        val uid = Binder.getCallingUid()
        val pm = requireNotNull(context).packageManager
        val packages = pm.getPackagesForUid(uid).orEmpty().toSet()
        return HostApp.entries.singleOrNull { app ->
            app.packageName in packages && try {
                pm.getApplicationInfo(app.packageName, 0).uid == uid
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        } ?: throw SecurityException("Kmeext status is restricted to installed QQ and WeChat")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireHost()
        val now = System.currentTimeMillis()
        val payload = extras ?: Bundle.EMPTY
        when (method) {
            "heartbeat" -> storage.reports.update(app) { current ->
                val loaded = if (payload.containsKey("loadedBundleVersion")) {
                    payload.getLong("loadedBundleVersion").takeIf { it > 0 }
                } else current.loadedBundle
                current.copy(lastSeen = now, loadedBundle = loaded,
                    versionCode = payload.getLong("versionCode").takeIf { it > 0 } ?: current.versionCode,
                    hostMode = payload.getString("hostMode")?.take(64) ?: current.hostMode,
                    transparencyDisabled = payload.getBoolean("transparencyDisabled", current.transparencyDisabled))
            }
            "log" -> storage.logs.add(readLog(app, payload, now))
            "adaptReport" -> {
                val report = readAdaptation(payload, now)
                storage.reports.update(app) { it.copy(adaptation = report) }
            }
            "safeMode" -> {
                val level = SafeModeState.Level.valueOf(payload.getString("level")?.uppercase() ?: "NORMAL")
                val state = if (level == SafeModeState.Level.NORMAL) SafeModeState.Normal else SafeModeState(
                    level, payload.getString("reason")?.take(1024), payload.getLong("sinceMillis", now),
                )
                storage.reports.update(app) { it.copy(safeMode = state) }
            }
            "settings" -> return settings(app)
            else -> throw IllegalArgumentException("Unsupported Kmeext status method: $method")
        }
        return Bundle().apply { putBoolean("ok", true) }
    }

    private fun settings(app: HostApp): Bundle {
        val local = storage.delivery.preferences()
        return Bundle().apply {
            for ((key, value) in decodeSettings(local).preferences()) {
                when (value) {
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                }
            }
            putString("bundle", local.text("bundle"))
            putLong("cleanupSeq", local.number("cleanupSeq") ?: 0)
            putLong("bundleVersion", local.number("bundleVersion") ?: 0)
            putString("bundleSha256", local.text("bundleSha256"))
            putString(Delivery.adaptKey(app), local.text(Delivery.adaptKey(app)))
            putLong("reloadSeq", local.number(Delivery.reloadKey(app)) ?: 0)
            putLong("safeModeResetSeq", local.number("safeModeResetSeq") ?: 0)
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val app = requireHost()
        if (mode != "r") throw FileNotFoundException("Kmeext status files are read-only")
        val key = when (uri.pathSegments) {
            listOf("bundle") -> "bundle"
            listOf("adapt"), listOf("adapt", app.packageName) -> Delivery.adaptKey(app)
            else -> throw FileNotFoundException("Unknown Kmeext status file")
        }
        return storage.delivery.openCurrent(key) ?: throw FileNotFoundException("No published $key")
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): Cursor? = unsupported()
    override fun getType(uri: Uri): String? = unsupported()
    override fun insert(uri: Uri, values: ContentValues?): Uri? = unsupported()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = unsupported()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = unsupported()

    private fun unsupported(): Nothing {
        requireHost()
        throw UnsupportedOperationException("Use call or openFile")
    }

    companion object {
        const val AUTHORITY = "io.github.kazewwk.kmeext.status"
        internal val URI: Uri = Uri.parse("content://$AUTHORITY")
    }
}

@Suppress("DEPRECATION")
internal fun readAdaptation(payload: Bundle, now: Long): Adaptation {
    val located = payload.getInt("located")
    val total = payload.getInt("total")
    require(located in 0..total) { "Invalid adaptation counts" }
    val status = payload.getString("status")?.uppercase()?.let(Adaptation.Status::valueOf)
        ?: adaptationStatus(located, total)
    val missing = payload.getParcelableArrayList<Bundle>("missing").orEmpty().take(512).map {
        FeatureIssue(it.getString("key").orEmpty().take(128), it.getString("title").orEmpty().take(256),
            it.getString("detail").orEmpty().take(1024))
    }
    return Adaptation(status, located, total, missing, payload.getLong("computedAtMillis", now))
}
