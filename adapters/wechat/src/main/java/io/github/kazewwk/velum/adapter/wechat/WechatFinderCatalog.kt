package io.github.kazewwk.velum.adapter.wechat

import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.data.FinderCatalog

object WechatFinderCatalog : FinderCatalog {
    private val wechat = FinderCatalog.FinderSet(
        WechatFinders.VERSION,
        WechatFinders.specs.map { spec ->
            FinderCatalog.Finder(spec.key, "微信 · ${spec.key}") { bridge -> spec.query(bridge) }
        },
        apkFingerprint = { _, info, files -> WechatFingerprint.fromApk(info, files) },
    )

    override fun forHost(app: HostApp): FinderCatalog.FinderSet =
        if (app.packageName == WECHAT) wechat else FinderCatalog.Empty.forHost(app)
}
