package io.github.kazewwk.kmeext.render

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Threads used by the render components: the main looper, and one low-priority worker for decoding. */
object RenderThreads {
    val main: Handler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Decoding runs on a single worker so a theme with many images cannot flood the host process with
     * threads. The worker dies after 30 s idle.
     */
    val io: ExecutorService by lazy {
        val factory = ThreadFactory { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "kmeext-render-io").apply { isDaemon = true }
        }
        ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue(), factory).apply {
            allowCoreThreadTimeOut(true)
        }
    }

    fun isMain(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    fun runOnMain(action: Runnable) {
        if (isMain()) action.run() else main.post(action)
    }
}
