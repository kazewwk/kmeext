package io.github.kazewwk.velum.xposed

import io.github.kazewwk.velum.adapter.qq.QqAdapter
import io.github.kazewwk.velum.adapter.wechat.WechatAdapter
import io.github.kazewwk.velum.engine.HostAdapter
import io.github.kazewwk.velum.manager.api.HostApp

internal fun hostAdapter(packageName: String): HostAdapter? = when (packageName) {
    HostApp.QQ.packageName -> QqAdapter()
    HostApp.WECHAT.packageName -> WechatAdapter()
    else -> null
}
