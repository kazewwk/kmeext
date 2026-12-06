package io.github.kazewwk.velum.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kazewwk.velum.engine.Engine
import java.util.concurrent.atomic.AtomicBoolean

class VelumLegacyEntry : IXposedHookLoadPackage {
    private val started = AtomicBoolean()

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (!param.isFirstApplication || param.processName != param.packageName) return
        val adapter = hostAdapter(param.packageName) ?: return
        if (!started.compareAndSet(false, true)) return
        Engine.start(adapter, null, XposedBridgeBackend(param.packageName))
    }
}
