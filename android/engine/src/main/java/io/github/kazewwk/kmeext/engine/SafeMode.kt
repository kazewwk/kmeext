package io.github.kazewwk.kmeext.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

class SafeMode internal constructor(
    private val directory: () -> File,
    private val pid: Int,
    private val startedAt: Long,
    private val now: () -> Long,
    private val wasFailure: (Int, Long) -> Boolean?,
    private val manualFile: () -> File?,
) {
    enum class Level { NORMAL, REDUCED, DISABLED }

    constructor(context: Context, directory: () -> File, manualFile: () -> File?) : this(
        directory, Process.myPid(),
        System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()),
        SystemClock::uptimeMillis, { pid, start -> previousFailure(context, pid, start) }, manualFile,
    )

    private val file get() = AtomicFile(directory().resolve("boot"))
    private data class Boot(
        val reset: Long,
        val failures: Int = 0,
        val pending: Boolean = false,
        val pid: Int = 0,
        val startedAt: Long = 0,
        val notified: Int = 0,
    )

    private var boot = Boot(0)
    private var latched = Level.NORMAL
    private var observed = false
    private var visibleSince: Long? = null
    private var visibleMillis = 0L
    val level: Level get() = if (manualFile()?.isFile == true) Level.DISABLED else latched

    fun start(resetSeq: Long): Level {
        val previous = read()
        if (previous.reset != resetSeq) {
            clear(resetSeq)
            return level
        }
        val count = if (previous.pending && wasFailure(previous.pid, previous.startedAt) != false) {
            (previous.failures + 1).coerceAtMost(3)
        } else previous.failures
        boot = previous.copy(failures = count, pending = false)
        latched = when (count) {
            2 -> Level.REDUCED
            3 -> Level.DISABLED
            else -> Level.NORMAL
        }
        return level
    }

    fun refresh(resetSeq: Long): Level {
        if (boot.reset != resetSeq) clear(resetSeq)
        return level
    }

    /** Called immediately before updating the first eligible foreground window. */
    fun decorating() {
        if (observed || level == Level.DISABLED) return
        write(boot.copy(pending = true, pid = pid, startedAt = startedAt))
        observed = true
    }

    /** Returns the remaining visible time, or null when no callback is needed. */
    fun visible(visible: Boolean): Long? {
        if (!boot.pending) return null
        val instant = now()
        visibleSince?.let { visibleMillis += (instant - it).coerceAtLeast(0) }
        visibleSince = instant.takeIf { visible }
        val remaining = STABLE_MILLIS - visibleMillis
        if (remaining <= 0) {
            file.delete()
            boot = Boot(boot.reset)
            visibleSince = null
            return null
        }
        return remaining.takeIf { visible }
    }

    fun takeNotice(): Boolean {
        if (latched == Level.NORMAL || boot.notified >= latched.ordinal) return false
        write(boot.copy(notified = latched.ordinal))
        return true
    }

    fun stopDecorating() {
        if (boot.pending) {
            file.delete()
            boot = boot.copy(pending = false)
        }
        observed = false
        visibleSince = null
        visibleMillis = 0
    }

    fun clear(resetSeq: Long) {
        file.delete()
        boot = Boot(resetSeq)
        latched = Level.NORMAL
        observed = false
        visibleSince = null
        visibleMillis = 0
    }

    private fun read(): Boot {
        val fields = try {
            file.readFully().decodeToString().trim().split(' ')
        } catch (_: FileNotFoundException) {
            return Boot(0)
        }
        if (fields.size < 3) return Boot(0, pending = true)
        return Boot(
            fields[0].toLongOrNull() ?: 0,
            fields[1].toIntOrNull()?.coerceIn(0, 3) ?: 0,
            fields[2] == "1",
            fields.getOrNull(3)?.toIntOrNull() ?: 0,
            fields.getOrNull(4)?.toLongOrNull() ?: 0,
            fields.getOrNull(5)?.toIntOrNull() ?: 0,
        )
    }

    private fun write(value: Boot) {
        directory().mkdirs()
        val stream = file.startWrite()
        try {
            stream.write(("${value.reset} ${value.failures} ${if (value.pending) 1 else 0} " +
                "${value.pid} ${value.startedAt} ${value.notified}").encodeToByteArray())
            file.finishWrite(stream)
            boot = value
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }

    companion object {
        private const val STABLE_MILLIS = 15_000L
        private val externalExit = Regex(
            "sync(?:hronous)? (?:binder )?transaction while (?:app is )?frozen|\\bapp freezer\\b|\\bfreezer\\b|" +
                "\\b(?:low memory|memory pressure|system update done)\\b|\\bforce[- ]stop(?:ped)?\\b|\\bpackage (?:updated?|replaced?)\\b|" +
                "\\bpermission (?:change[d]?|revoked?)\\b|\\buser requested\\b",
            RegexOption.IGNORE_CASE,
        )

        internal fun failure(reason: Int, description: String?): Boolean = when (reason) {
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
            ApplicationExitInfo.REASON_OTHER -> !externalExit.containsMatchIn(description.orEmpty())
            else -> false
        }

        private fun previousFailure(context: Context, pid: Int, startedAt: Long): Boolean? {
            if (Build.VERSION.SDK_INT < 30 || pid <= 0 || startedAt <= 0) return null
            val thisStart = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
            return runCatching {
                context.getSystemService(ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(null, 0, 32)
                    ?.filter { it.pid == pid && it.timestamp in startedAt..thisStart && it.processName == context.packageName }
                    ?.maxByOrNull { it.timestamp }
                    ?.let { failure(it.reason, it.description) }
            }.getOrNull()
        }
    }
}
