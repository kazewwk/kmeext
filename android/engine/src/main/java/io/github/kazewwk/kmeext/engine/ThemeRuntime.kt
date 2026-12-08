package io.github.kazewwk.kmeext.engine

import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.render.asset.AssetFd
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.theme.BundleAsset
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

class ThemeRuntime(
    private val config: ConfigSource,
    private val target: HostTarget,
    private val worker: Executor,
    private val main: Executor,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
) : AutoCloseable {
    class Snapshot @JvmOverloads internal constructor(
        val version: Long,
        val light: ThemeView,
        val dark: ThemeView,
        internal val files: BundleAssets,
        val kmeerLab: KmeerLab = KmeerLab(),
    ) {
        val kmeerLabView = KmeerLabView(kmeerLab)
        val assets: AssetSource get() = files
        fun view(dark: Boolean) = if (dark) this.dark else light
    }

    private data class Pointer(val name: String, val sha: String?, val version: Long?)
    private data class Failure(val pointer: Pointer, val fileMissing: Boolean)
    private class Request(val pointer: Pointer?, val failure: Failure?)
    private val listeners = CopyOnWriteArrayList<(Snapshot?) -> Unit>()
    internal var trace: (String) -> Unit = {}
    private var received: Pointer? = null
    private var pending: Request? = null
    private var handled: Pointer? = null
    private var failed: Failure? = null
    @Volatile var current: Snapshot? = null
        private set

    private fun EngineSettings.pointer() = bundle?.let { Pointer(it, bundleSha256, bundleVersion) }

    /** Called on the main thread during attach, before the host initializes its caches. */
    fun loadInitial(settings: EngineSettings) = request(settings, Executor(Runnable::run), Executor(Runnable::run))

    fun reload(settings: EngineSettings) = request(settings, worker, main)

    fun subscribe(listener: (Snapshot?) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    @Synchronized private fun request(settings: EngineSettings, reader: Executor, publisher: Executor) {
        val next = settings.pointer()
        if (next != received) {
            received = next
            trace("Kmeext received bundle pointer: ${next?.name}; active: ${activeName()}")
        }
        if (pending?.let { it.pointer == next } == true) return
        val request = Request(next, failed?.takeIf { it.pointer == next })
        pending = request
        if (next == handled) {
            pending = null
            return
        }
        reader.execute { load(request, publisher) }
    }

    private fun activeName() = handled?.name?.takeIf { current != null }

    private fun load(request: Request, publisher: Executor) {
        synchronized(this) { if (pending !== request) return }
        val failure = request.failure
        if (failure != null) {
            val settings = readSettings()
            if (settings == null || replaceIfStale(request, settings) ||
                failure.fileMissing && runCatching { config.bundleExists(failure.pointer.name) }.getOrNull() == false
            ) {
                synchronized(this) { if (pending === request) pending = null }
                return
            }
        }
        val next = request.pointer
        synchronized(this) {
            if (pending !== request) return
            trace("Kmeext attempting bundle pointer: ${next?.name}; received: ${received?.name}; active: ${activeName()}")
        }
        val snapshot = try {
            next?.let(::read)
        } catch (error: Exception) {
            if (error is FileNotFoundException &&
                readSettings()?.let { replaceIfStale(request, it) } == true
            ) return
            synchronized(this) {
                if (pending !== request) return
                failed = next?.let { Failure(it, error is FileNotFoundException) }
                pending = null
                log("Kmeext could not open theme bundle ${next?.name}", error)
            }
            return
        }
        publisher.execute {
            synchronized(this) {
                if (pending !== request) {
                    snapshot?.files?.close()
                    return@execute
                }
                pending = null
                failed = null
                if (next != null && snapshot == null) {
                    log("Kmeext bundle ${next.name} has no ${target.key} view; leaving host undecorated", null)
                }
                publish(next, snapshot)
            }
        }
    }

    private fun readSettings() = runCatching { config.settings() }.getOrNull()

    @Synchronized private fun replaceIfStale(request: Request, settings: EngineSettings): Boolean {
        if (pending !== request) return true
        if (settings.pointer() == request.pointer) return false
        trace("Kmeext discarded missing or superseded bundle pointer: ${request.pointer?.name}")
        // Queue the replacement after this attempt unwinds, including during synchronous attach.
        this.request(settings, worker, main)
        return true
    }

    private fun publish(next: Pointer?, snapshot: Snapshot?) {
        val old = current
        current = snapshot
        handled = next
        trace("Kmeext active bundle pointer: ${activeName()}; received: ${received?.name}")
        try {
            listeners.forEach { listener ->
                runCatching { listener(snapshot) }.onFailure { log("Kmeext theme listener failed", it) }
            }
        } finally {
            old?.files?.close()
        }
    }

    private fun read(pointer: Pointer): Snapshot? {
        val pfd = config.openBundle(pointer.name) ?: throw FileNotFoundException(pointer.name)
        var snapshot: Snapshot? = null
        try {
            val input = FdInput(ParcelFileDescriptor.dup(pfd.fileDescriptor))
            input.use {
                pointer.sha?.let { require(input.sha256().equals(it, ignoreCase = true)) { "Bundle SHA-256 mismatch" } }
                BundleReader.open(input).use { bundle ->
                    require(pointer.version == null || bundle.bundleVersion == pointer.version) { "Bundle version mismatch" }
                    if (target in bundle.targets) {
                        val light = bundle.view(target)
                        val dark = bundle.view(target, dark = true)
                        (light.issues + dark.issues).distinct().forEach { log("Kmeext theme: ${it.location} ${it.message}", null) }
                        snapshot = Snapshot(
                            bundle.bundleVersion, light, dark, BundleAssets(pfd, bundle.assets), bundle.kmeerLab(target),
                        )
                    }
                }
            }
            return snapshot
        } finally {
            if (snapshot == null) pfd.close()
        }
    }

    @Synchronized fun clear() {
        pending = null
        failed = null
        received = null
        if (handled != null || current != null) publish(null, null)
    }

    @Synchronized override fun close() {
        listeners.clear()
        clear()
    }

    private class FdInput(pfd: ParcelFileDescriptor) : RandomAccessInput {
        private val stream = ParcelFileDescriptor.AutoCloseInputStream(pfd)
        override val size: Long get() = stream.channel.size()
        private var closed = false

        override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
            val out = ByteBuffer.wrap(buffer, offset, length)
            var cursor = position
            while (out.hasRemaining()) {
                val read = stream.channel.read(out, cursor)
                if (read <= 0) throw EOFException("Incomplete bundle")
                cursor += read
            }
        }

        fun sha256(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var position = 0L
            while (position < size) {
                val count = minOf(size - position, buffer.size.toLong()).toInt()
                readFully(position, buffer, 0, count)
                digest.update(buffer, 0, count)
                position += count
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }

        override fun close() {
            if (!closed) {
                closed = true
                stream.close()
            }
        }
    }
}

internal class BundleAssets(private val fd: ParcelFileDescriptor, private val assets: Map<String, BundleAsset>) :
    AssetSource, AutoCloseable {
    private var closed = false
    @Synchronized override fun exists(path: String) = !closed && path in assets
    override fun isKmeerArtwork(path: String) = assets[path]?.entry?.kmeerArtwork == true

    @Synchronized override fun openFd(path: String): AssetFd? {
        if (closed) return null
        val asset = assets[path] ?: return null
        return AssetFd(ParcelFileDescriptor.dup(fd.fileDescriptor), asset.offset, asset.length)
    }

    override fun open(path: String): InputStream? = openFd(path)?.use { it.openStream() }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        fd.close()
    }
}
