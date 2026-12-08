package com.tencent.mm.ui.widget.pulldown

import android.content.Context
import android.widget.FrameLayout
import android.view.View

open class WeUIBounceViewV2(context: Context) : FrameLayout(context) {
    @JvmField val backdrop: View = View(context)
}

class NestedBounceView(context: Context) : android.widget.FrameLayout(context)
