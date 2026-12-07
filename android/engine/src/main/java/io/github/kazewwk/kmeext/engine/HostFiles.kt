package io.github.kazewwk.kmeext.engine

import android.content.Context
import java.io.File

internal class HostFiles(cacheDir: File, filesDir: File) {
    constructor(context: Context) : this(context.cacheDir, context.filesDir)

    private val root = File(cacheDir, "kmeext")
    private val oldCache = File(cacheDir, "velum")
    private val oldFiles = File(filesDir, ".velum")
    var directory = root.resolve("0")
        private set
    val adaptation get() = directory.resolve("adaptation.json")

    fun start(cleanupSeq: Long?, hasPointer: Boolean) {
        migrate()
        if (cleanupSeq == null) return
        directory = root.resolve(cleanupSeq.toString())
        // The directory name records the last cleanup sequence only when a theme writes a cache.
        if (root.listFiles().orEmpty().any { it != directory } || cleanupSeq != 0L && !hasPointer) {
            delete(root)
        }
    }

    fun cleanup(cleanupSeq: Long) {
        migrate()
        delete(root)
        directory = root.resolve(cleanupSeq.toString())
    }

    private fun migrate() {
        delete(oldCache)
        delete(oldFiles)
    }

    private fun delete(directory: File) {
        check(directory.deleteRecursively()) { "Could not delete ${directory.name}" }
    }
}
