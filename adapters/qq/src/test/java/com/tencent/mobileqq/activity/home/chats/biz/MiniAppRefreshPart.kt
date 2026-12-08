package com.tencent.mobileqq.activity.home.chats.biz

import android.app.Activity
import android.view.View

class MiniAppRefreshPart(private val activity: Activity, private val showPanel: (Boolean) -> Unit) {
    var twoLevelEnabled = true
        private set
    var refreshes = 0
        private set

    fun getActivity() = activity
    fun onInitView(view: View) { check(view.context == activity) }
    fun switchTwoLevel(enabled: Boolean) { twoLevelEnabled = enabled }
    fun releasePull() {
        if (twoLevelEnabled) showPanel(true) else refreshes++
    }
}
