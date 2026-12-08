package com.tencent.mobileqq.activity

import android.app.Activity

class QPublicFragmentActivity : Activity() {
    var fixtureFragment: Any? = null
    fun getFragment(): Any? = fixtureFragment
    override fun getPackageName() = "com.tencent.mobileqq"
}
class MultiForwardActivity : Activity() {
    override fun getPackageName() = "com.tencent.mobileqq"
}
