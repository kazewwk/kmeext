package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.LogRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

internal class LogRing(private val file: File, private val capacity: Int = 2_000_000) {
    @Synchronized
    fun add(entry: LogEntry) {
        val line = buildJsonObject {
            put("atMillis", entry.atMillis)
            put("app", entry.app?.name)
            put("level", entry.level.name)
            put("tag", entry.tag)
            put("message", entry.message)
        }.toString().plus('\n').toByteArray()
        if (line.size > capacity) return
        file.parentFile!!.ensureDirectory()
        RandomAccessFile(file, "rw").use { log ->
            val length = log.length()
            if (length > 0) {
                log.seek(length - 1)
                if (log.read() != NEWLINE) {
                    // Discard a partial tail left by an interrupted append.
                    var end = length - 1
                    while (end >= 0) {
                        log.seek(end)
                        if (log.read() == NEWLINE) break
                        end--
                    }
                    log.setLength(end + 1)
                }
            }
            if (log.length() + line.size <= capacity) {
                log.seek(log.length())
                log.write(line)
                return
            }
            // Evict complete records, leaving room for subsequent appends.
            val available = (capacity - line.size).coerceAtMost(capacity * 3 / 4)
            log.seek((log.length() - available).coerceAtLeast(0))
            if (log.filePointer > 0) {
                log.seek(log.filePointer - 1)
                var byte = log.read()
                while (byte != -1 && byte != NEWLINE) byte = log.read()
            }
            val tail = ByteArray((log.length() - log.filePointer).toInt())
            log.readFully(tail)
            file.writeAtomically {
                it.write(tail)
                it.write(line)
            }
        }
    }

    @Synchronized
    fun recent(app: HostApp?, limit: Int): List<LogEntry> {
        if (!file.isFile || limit <= 0) return emptyList()
        return file.readLines().asReversed().asSequence().mapNotNull { row ->
            resultOf {
                val json = Json.parseToJsonElement(row) as JsonObject
                LogEntry(json.number("atMillis") ?: return@resultOf null,
                    HostApp.entries.firstOrNull { it.name == json.text("app") },
                    enumValue(json.text("level"), LogEntry.Level.INFO),
                    json.text("tag").orEmpty(), json.text("message").orEmpty())
            }.getOrNull()
        }.filter { app == null || it.app == app }.take(limit).toList()
    }

    companion object {
        private val NEWLINE = '\n'.code
    }
}

internal fun readLog(app: HostApp, entry: Bundle, now: Long) = LogEntry(
    entry.getLong("atMillis", now).coerceIn(0, now),
    app,
    enumValue(entry.getString("level")?.uppercase(), LogEntry.Level.INFO),
    entry.getString("tag").orEmpty().take(128),
    entry.getString("message").orEmpty().take(16_384),
)

internal class DefaultLogRepository(
    private val context: Context,
    private val ring: LogRing,
    private val status: StatusStore? = null,
) : LogRepository {
    override val diagnostics = (status?.queries ?: MutableStateFlow(emptyMap())).map { queries ->
        queries.mapNotNull { (app, result) -> result.diagnostic?.let { app to it } }.toMap()
    }

    private fun combined(app: HostApp?, limit: Int): List<LogEntry> {
        val queried = status?.queries?.value.orEmpty().filterKeys { app == null || it == app }
            .values.flatMap { it.logs }
        return (queried + ring.recent(app, limit)).distinct().sortedByDescending { it.atMillis }.take(limit)
    }

    override suspend fun recent(app: HostApp?, limit: Int): List<LogEntry> =
        withContext(Dispatchers.IO) { combined(app, limit) }

    override suspend fun export(target: Uri): Result<Unit> = ioResult {
        val output = context.contentResolver.openOutputStream(target, "wt") ?: error("无法写入所选位置")
        output.bufferedWriter().use { writer ->
            for ((app, result) in status?.queries?.value.orEmpty()) {
                val diagnostic = result.diagnostic ?: continue
                writer.appendLine("${app.packageName} page=${diagnostic.page} view=${diagnostic.snapshotView?.name?.lowercase() ?: "-"} foreground=${diagnostic.foreground}")
                for (layer in diagnostic.layers) {
                    writer.appendLine("  ${layer.key} mounted=${layer.mounted} ${layer.width}×${layer.height}px")
                }
                diagnostic.skippedStyles.forEach { writer.appendLine("  $it") }
            }
            for (entry in combined(null, Int.MAX_VALUE).asReversed()) {
                val app = entry.app?.packageName ?: "manager"
                writer.appendLine("${Instant.ofEpochMilli(entry.atMillis)} ${entry.level} $app/${entry.tag} ${entry.message}")
            }
        }
    }
}
