package io.github.kazewwk.velum.xposed

import io.github.kazewwk.velum.engine.Engine
import io.github.kazewwk.velum.engine.NoopAdapter
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.atomic.AtomicBoolean

class VelumEntry : XposedModule() {
    private var process: String? = null
    private val started = AtomicBoolean()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        process = param.processName.takeIf { !param.isSystemServer && it in NoopAdapter.targets }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage || process != param.packageName || !started.compareAndSet(false, true)) return
        Engine.start(if (param.packageName == "com.tencent.mm") io.github.kazewwk.velum.adapter.wechat.WechatAdapter() else NoopAdapter(param.packageName), null, LibxposedBackend(this, param.packageName))
    }
}
