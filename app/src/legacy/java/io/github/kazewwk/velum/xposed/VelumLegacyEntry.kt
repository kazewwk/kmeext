package io.github.kazewwk.velum.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kazewwk.velum.engine.Engine
import io.github.kazewwk.velum.engine.NoopAdapter
import java.util.concurrent.atomic.AtomicBoolean

class VelumLegacyEntry : IXposedHookLoadPackage {
    private val started = AtomicBoolean()

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (!param.isFirstApplication || param.packageName !in NoopAdapter.targets ||
            param.processName != param.packageName || !started.compareAndSet(false, true)) return
        Engine.start(if (param.packageName == "com.tencent.mm") io.github.kazewwk.velum.adapter.wechat.WechatAdapter() else NoopAdapter(param.packageName), null, XposedBridgeBackend(param.packageName))
    }
}
