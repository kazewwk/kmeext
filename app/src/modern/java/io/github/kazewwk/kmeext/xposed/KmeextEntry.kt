package io.github.kazewwk.kmeext.xposed

import io.github.kazewwk.kmeext.engine.Engine
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.atomic.AtomicBoolean

class KmeextEntry : XposedModule() {
    private var process: String? = null
    private val started = AtomicBoolean()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        process = param.processName.takeIf { !param.isSystemServer }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage || process != param.packageName) return
        val adapter = hostAdapter(param.packageName) ?: return
        if (!started.compareAndSet(false, true)) return
        Engine.start(adapter, null, LibxposedBackend(this, param.packageName))
    }
}
