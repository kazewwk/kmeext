package io.github.kazewwk.kmeext.engine

import android.os.ParcelFileDescriptor
import java.lang.reflect.Executable
import java.lang.reflect.Method

internal open class TestConfig : ConfigSource {
    override fun settings() = EngineSettings()
    override fun openBundle(name: String): ParcelFileDescriptor? = null
    override fun openAdaptation(name: String): ParcelFileDescriptor? = null
    override fun listen(onChanged: () -> Unit) = AutoCloseable {}
}

internal class TestBackend : HookBackend {
    override val config = TestConfig()
    var callbacks = HookCallbacks()
    val logs = mutableListOf<String>()
    var failInstall = false

    override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
        check(!failInstall)
        this.callbacks = callbacks
        return AutoCloseable {}
    }

    override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? =
        (member as Method).invoke(receiver, *args)
    override fun log(message: String, error: Throwable?) { logs += message }

    fun call(vararg args: Any?, original: (HookCall) -> Any?): Any? {
        val call = HookCall(null, arrayOf(*args))
        callbacks.before?.invoke(call)
        val replace = callbacks.replace
        val after = callbacks.after
        val result = when {
            call.returnsEarly -> call.earlyResult
            replace != null -> replace(call) { original(call) }
            else -> original(call)
        }
        return if (after != null) after(call, result) else result
    }
}
