package io.github.kazewwk.kmeext.xposed

import io.github.kazewwk.kmeext.adapter.qq.QqAdapter
import io.github.kazewwk.kmeext.adapter.wechat.WechatAdapter
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.manager.api.HostApp

internal fun hostAdapter(packageName: String): HostAdapter? = when (packageName) {
    HostApp.QQ.packageName -> QqAdapter()
    HostApp.WECHAT.packageName -> WechatAdapter()
    else -> null
}
