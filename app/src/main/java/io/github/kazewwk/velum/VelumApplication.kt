package io.github.kazewwk.velum

import android.app.Application
import io.github.kazewwk.velum.adapter.qq.QqFinderCatalog
import io.github.kazewwk.velum.adapter.wechat.WechatFinderCatalog
import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.api.VelumManagerProvider
import io.github.kazewwk.velum.manager.data.FinderCatalog

/**
 * Composition root of the manager process. Registers the host adapters' finder definitions before
 * any activity, provider or worker can create the manager, so every entry point sees the same set.
 */
class VelumApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        VelumManagerProvider.registerFinders(HostFinders)
    }
}

private val HostFinders = FinderCatalog { app ->
    when (app) {
        HostApp.QQ -> QqFinderCatalog.forHost(app)
        HostApp.WECHAT -> WechatFinderCatalog.forHost(app)
    }
}
