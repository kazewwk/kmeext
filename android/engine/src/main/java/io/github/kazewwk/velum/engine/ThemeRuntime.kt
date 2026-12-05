package io.github.kazewwk.velum.engine

import android.os.ParcelFileDescriptor
import io.github.kazewwk.velum.render.asset.AssetFd
import io.github.kazewwk.velum.render.asset.AssetSource
import io.github.kazewwk.velum.theme.BundleAsset
import io.github.kazewwk.velum.theme.BundleReader
import io.github.kazewwk.velum.theme.HostTarget
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.source.RandomAccessInput
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ThemeRuntime(
    private val config: ConfigSource,
    private val target: HostTarget,
    private val worker: Executor,
    private val main: Executor,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
) : AutoCloseable {
    class Snapshot internal constructor(
        val version: Long,
        val light: ThemeView,
        val dark: ThemeView,
        internal val files: BundleAssets,
    ) {
        val assets: AssetSource get() = files
        fun view(dark: Boolean) = if (dark) this.dark else light
    }

    private data class Pointer(val name: String, val sha: String?, val version: Long?)
    private data class Request(val generation: Long, val pointer: Pointer?)
    private val pending = AtomicReference<Request>()
    private val requests = AtomicLong()
    private val listeners = CopyOnWriteArrayList<(Snapshot?) -> Unit>()
    @Volatile private var pointer: Pointer? = null
    @Volatile var current: Snapshot? = null
        private set

    /** Called on the main thread during attach, before the host initializes its caches. */
    fun loadInitial(settings: EngineSettings) = request(settings, Executor(Runnable::run), Executor(Runnable::run))

    fun reload(settings: EngineSettings) = request(settings, worker, main)

    fun subscribe(listener: (Snapshot?) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    @Synchronized private fun request(settings: EngineSettings, reader: Executor, publisher: Executor) {
        val next = settings.bundle?.let { Pointer(it, settings.bundleSha256, settings.bundleVersion) }
        val queued = pending.get()
        if (next == (if (queued == null) pointer else queued.pointer)) return
        val request = Request(requests.incrementAndGet(), next)
        pending.set(request)
        reader.execute { load(request, publisher) }
    }

    private fun load(request: Request, publisher: Executor) {
        if (request.generation != requests.get()) return
        val next = request.pointer
        if (next == pointer) {
            pending.compareAndSet(request, null)
            return
        }
        val snapshot = try {
            next?.let(::read)
        } catch (error: Exception) {
            pending.compareAndSet(request, null)
            log("Velum could not open theme bundle", error)
            return
        }
        publisher.execute {
            try {
                if (request.generation == requests.get()) {
                    val old = current
                    current = snapshot
                    pointer = next
                    try {
                        listeners.forEach { listener ->
                            runCatching { listener(snapshot) }.onFailure { log("Velum theme listener failed", it) }
                        }
                    } finally {
                        old?.files?.close()
                    }
                } else snapshot?.files?.close()
            } finally {
                pending.compareAndSet(request, null)
            }
        }
    }

    private fun read(pointer: Pointer): Snapshot {
        val pfd = config.openBundle(pointer.name) ?: error("Bundle file unavailable")
        try {
            val input = FdInput(ParcelFileDescriptor.dup(pfd.fileDescriptor))
            return input.use {
                pointer.sha?.let { require(input.sha256().equals(it, ignoreCase = true)) { "Bundle SHA-256 mismatch" } }
                BundleReader.open(input).use { bundle ->
                    require(pointer.version == null || bundle.bundleVersion == pointer.version) { "Bundle version mismatch" }
                    val light = bundle.view(target)
                    val dark = bundle.view(target, dark = true)
                    (light.issues + dark.issues).distinct().forEach { log("Velum theme: ${it.location} ${it.message}", null) }
                    Snapshot(bundle.bundleVersion, light, dark, BundleAssets(pfd, bundle.assets))
                }
            }
        } catch (error: Throwable) {
            pfd.close()
            throw error
        }
    }

    @Synchronized override fun close() {
        requests.incrementAndGet()
        pending.set(null)
        listeners.clear()
        current?.files?.close()
        current = null
        pointer = null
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
