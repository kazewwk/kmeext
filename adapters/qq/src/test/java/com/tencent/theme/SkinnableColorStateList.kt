package com.tencent.theme

import android.content.res.ColorStateList

/** Bench stand-in for QQ's skin-aware list: `skin.loadColorStateList` is declared to return this class. */
class SkinnableColorStateList(private val specs: Array<IntArray>, private val values: IntArray) :
    ColorStateList(specs, values) {
    @JvmField var skinData: Any? = null

    fun getStateSpecs(): Array<IntArray> = specs

    fun getColors(): IntArray = values
}
