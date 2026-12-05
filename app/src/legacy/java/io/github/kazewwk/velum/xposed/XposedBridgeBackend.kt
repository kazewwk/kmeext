package io.github.kazewwk.velum.xposed

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.kazewwk.velum.engine.ConfigSource
import io.github.kazewwk.velum.engine.EngineSettings
import io.github.kazewwk.velum.engine.HookBackend
import io.github.kazewwk.velum.engine.HookCall
import io.github.kazewwk.velum.engine.HookCallbacks
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CopyOnWriteArrayList

internal class XposedBridgeBackend(private val pkg: String) : HookBackend, ConfigSource {
    override val config: ConfigSource get() = this
    private lateinit var app: Application
    private val hooks = mutableMapOf<Executable, Dispatch>()

    @Synchronized override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
        val dispatch = hooks.getOrPut(member) { Dispatch(member) }
        val entry = Entry(callbacks)
        dispatch.entries += entry
        return AutoCloseable {
            synchronized(this) {
                dispatch.entries -= entry
                if (dispatch.entries.isEmpty() && hooks[member] === dispatch) {
                    dispatch.handle.unhook()
                    hooks.remove(member)
                }
            }
        }
    }

    private class Entry(val callbacks: HookCallbacks)

    private inner class Dispatch(private val member: Executable) : XC_MethodHook() {
        val entries = CopyOnWriteArrayList<Entry>()
        val handle: Unhook = XposedBridge.hookMethod(member, this)
        private val invocationKey = "velum.dispatch.${System.identityHashCode(this)}"

        override fun beforeHookedMethod(param: MethodHookParam) {
            val chain = entries.toList()
            val call = HookCall(param.thisObject, param.args)
            if (chain.none { it.callbacks.replace != null }) {
                for ((index, entry) in chain.withIndex()) {
                    entry.callbacks.before?.invoke(call)
                    if (call.returnsEarly) {
                        param.result = call.earlyResult
                        param.setObjectExtra(invocationKey, chain.take(index + 1))
                        return
                    }
                }
                param.setObjectExtra(invocationKey, chain)
                return
            }
            // XposedBridge exposes a separate after phase but no continuation for a replacement.
            // Run the Velum chain locally and enter the original method only if requested.
            fun invoke(index: Int): Any? {
                if (index == chain.size) return invokeOriginal(member, call.receiver, call.args)
                val callback = chain[index].callbacks
                callback.before?.invoke(call)
                val replace = callback.replace
                val result = when {
                    call.returnsEarly -> call.earlyResult
                    replace == null -> invoke(index + 1)
                    else -> replace(call) { invoke(index + 1) }
                }
                val after = callback.after
                return if (after == null) result else after(call, result)
            }
            try {
                param.result = invoke(0)
            } catch (error: Throwable) {
                param.throwable = error
            }
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            if (param.hasThrowable()) return
            val chain = param.getObjectExtra(invocationKey) as? List<*> ?: return
            val call = HookCall(param.thisObject, param.args)
            var result = param.result
            for (entry in chain.asReversed()) {
                val after = (entry as Entry).callbacks.after ?: continue
                result = after(call, result)
            }
            param.result = result
        }
    }

    override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? = try {
        XposedBridge.invokeOriginalMethod(member, receiver, args)
    } catch (error: InvocationTargetException) {
        throw error.targetException
    }

    override fun log(message: String, error: Throwable?) {
        XposedBridge.log("Velum: $message")
        error?.let { XposedBridge.log(it) }
    }

    override fun attach(app: Application) { this.app = app }

    @Suppress("DEPRECATION")
    override fun settings(): EngineSettings {
        val response = app.contentResolver.call(CONFIG, "settings", pkg, null)
            ?: error("Velum settings provider unavailable")
        val settings = EngineSettings.from(response.keySet().associateWith { response.get(it) }, pkg)
        val version = settings.bundleVersion?.takeIf { it > 0 }
        return settings.copy(
            bundle = settings.bundle ?: version?.let { "b-$it.vbundle" },
            bundleVersion = version,
            adaptation = settings.adaptation ?: "adapt-" + response.getLong("reloadSeq", 0),
        )
    }

    override fun openBundle(name: String) = open("bundle")
    override fun openAdaptation(name: String) = open("adapt")
    private fun open(path: String) = app.contentResolver.openFileDescriptor(
        CONFIG.buildUpon().appendPath(path).build(), "r",
    )

    override fun listen(onChanged: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChanged()
        }
        val resolver = app.contentResolver
        resolver.registerContentObserver(CONFIG, true, observer)
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }

    private companion object {
        val CONFIG: Uri = Uri.parse("content://io.github.kazewwk.velum.status")
    }
}
