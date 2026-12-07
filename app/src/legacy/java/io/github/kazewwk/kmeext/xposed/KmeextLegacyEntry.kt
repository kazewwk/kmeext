package io.github.kazewwk.kmeext.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kazewwk.kmeext.engine.Engine
import java.util.concurrent.atomic.AtomicBoolean

class KmeextLegacyEntry : IXposedHookLoadPackage {
    private val started = AtomicBoolean()

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (!param.isFirstApplication || param.processName != param.packageName) return
        val adapter = hostAdapter(param.packageName) ?: return
        if (!started.compareAndSet(false, true)) return
        Engine.start(adapter, null, XposedBridgeBackend(param.packageName))
    }
}
