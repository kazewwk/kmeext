package io.github.kazewwk.kmeext.xposed

import android.content.SharedPreferences
import android.util.Log
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.HookBackend
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

internal class LibxposedBackend(private val framework: XposedInterface, private val pkg: String) :
    HookBackend, ConfigSource {
    override val config: ConfigSource get() = this
    private fun preferences() = framework.getRemotePreferences("kmeext")

    override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
        val handle = framework.hook(member).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
            val call = HookCall(chain.thisObject, chain.args.toTypedArray())
            callbacks.before?.invoke(call)
            val next = { chain.proceed(call.args) }
            val replace = callbacks.replace
            val after = callbacks.after
            val result = when {
                call.returnsEarly -> call.earlyResult
                replace == null -> next()
                else -> replace(call, next)
            }
            if (after == null) result else after(call, result)
        }
        return AutoCloseable { handle.unhook() }
    }

    override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? = try {
        when (member) {
            is Method -> framework.getInvoker(member).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(receiver, *args)
            is Constructor<*> -> framework.getInvoker(member).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(receiver, *args)
            else -> error("Unsupported executable")
        }
    } catch (error: InvocationTargetException) {
        throw error.targetException
    }

    override fun deoptimize(member: Executable) = framework.deoptimize(member)
    override fun log(message: String, error: Throwable?) = framework.log(Log.WARN, "Kmeext", message, error)
    override fun settings() = EngineSettings.from(preferences().all, pkg)
    override fun bundleExists(name: String) = name in framework.listRemoteFiles()
    override fun openBundle(name: String) = framework.openRemoteFile(name)
    override fun openAdaptation(name: String) = framework.openRemoteFile(name)

    override fun listen(onChanged: () -> Unit): AutoCloseable {
        val preferences = preferences()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChanged() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}
