package io.github.kazewwk.kmeext.render

/**
 * Logging for the render module.
 *
 * The engine installs a [Sink] that forwards to the framework log and the status provider; without one,
 * messages go to `android.util.Log`. JVM unit tests have no working `Log`, so every call is guarded.
 */
object RenderLog {
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6

    private const val TAG = "KmeextRender"

    fun interface Sink {
        fun log(level: Int, tag: String, message: String, error: Throwable?)
    }

    @Volatile
    var sink: Sink? = null

    @Volatile
    var verbose: Boolean = false

    fun d(message: String) {
        if (verbose) emit(DEBUG, message, null)
    }

    fun i(message: String) = emit(INFO, message, null)

    fun w(message: String, error: Throwable? = null) = emit(WARN, message, error)

    fun e(message: String, error: Throwable? = null) = emit(ERROR, message, error)

    private fun emit(level: Int, message: String, error: Throwable?) {
        val s = sink
        if (s != null) {
            try {
                s.log(level, TAG, message, error)
            } catch (_: Throwable) {
            }
            return
        }
        try {
            val text = if (error == null) message else message + '\n' + android.util.Log.getStackTraceString(error)
            android.util.Log.println(level, TAG, text)
        } catch (_: Throwable) {
            // Not available (JVM tests); dropped.
        }
    }
}
