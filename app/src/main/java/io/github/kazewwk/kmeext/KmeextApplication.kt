package io.github.kazewwk.kmeext

import android.app.Application
import io.github.kazewwk.kmeext.adapter.qq.QqFinderCatalog
import io.github.kazewwk.kmeext.adapter.wechat.WechatFinderCatalog
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.manager.data.FinderCatalog

/**
 * Composition root of the manager process. Registers the host adapters' finder definitions before
 * any activity, provider or worker can create the manager, so every entry point sees the same set.
 */
class KmeextApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        KmeextManagerProvider.registerFinders(HostFinders)
    }
}

private val HostFinders = FinderCatalog { app ->
    when (app) {
        HostApp.QQ -> QqFinderCatalog.forHost(app)
        HostApp.WECHAT -> WechatFinderCatalog.forHost(app)
    }
}
