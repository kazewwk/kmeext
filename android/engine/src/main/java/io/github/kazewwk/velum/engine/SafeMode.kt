package io.github.kazewwk.velum.engine

import android.util.AtomicFile
import java.io.File

class SafeMode(private val directory: File, private val manualFile: () -> File?) {
    enum class Level { NORMAL, REDUCED, DISABLED }

    private val path = File(directory, "boot")
    private val file = AtomicFile(path)
    private data class Boot(val reset: Long, val failures: Int, val pending: Boolean)

    private var boot = Boot(0, 0, false)
    private var latched = Level.NORMAL
    val level: Level get() = if (manualFile()?.isFile == true) Level.DISABLED else latched

    fun start(resetSeq: Long): Level {
        val fields = try {
            // A pre-existing empty marker also represents an interrupted boot.
            file.readFully().decodeToString().trim().split(' ')
        } catch (_: java.io.FileNotFoundException) {
            emptyList()
        }
        val previous = if (fields.size == 3) {
            Boot(fields[0].toLongOrNull() ?: 0, fields[1].toIntOrNull()?.coerceIn(0, 3) ?: 0, fields[2] == "1")
        } else Boot(0, 0, fields.isNotEmpty())
        val count = if (previous.reset != resetSeq || !previous.pending) 0 else (previous.failures + 1).coerceAtMost(3)
        latched = when (count) {
            2 -> Level.REDUCED
            3 -> Level.DISABLED
            else -> Level.NORMAL
        }
        write(Boot(resetSeq, count, true))
        return level
    }

    fun refresh(resetSeq: Long): Level {
        if (boot.reset != resetSeq) {
            latched = Level.NORMAL
            if (boot.pending) write(Boot(resetSeq, 0, true))
            else boot = Boot(resetSeq, 0, false)
        }
        return level
    }

    fun stable() {
        file.delete()
        boot = boot.copy(failures = 0, pending = false)
    }

    private fun write(value: Boot) {
        directory.mkdirs()
        val stream = file.startWrite()
        try {
            stream.write("${value.reset} ${value.failures} 1".encodeToByteArray())
            file.finishWrite(stream)
            boot = value
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }
}
