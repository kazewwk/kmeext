// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.view.View
import java.util.WeakHashMap

internal class QqHomeMisc {
    private val ears = WeakHashMap<View, Float?>()
    private val notices = WeakHashMap<View, Int>()

    fun rememberEar(view: View) {
        if (view !in ears) ears[view] = null
    }

    fun apply(activity: Activity, content: View?, list: View?, enabled: Boolean) {
        val top = list?.takeIf { enabled && it.height > 0 }?.qqWindowY()
        for ((view, original) in ears.entries) {
            if (view.context.activity() !== activity) continue
            if (top == null || !view.isAttachedToWindow) {
                if (original != null) view.translationY = original
                ears[view] = null
            } else {
                val base = original ?: view.translationY.also { ears[view] = it }
                moveEar(view, top, base)
            }
        }

        val current = if (enabled) content?.tree { it.isType(QqFinders.SWIPE) }
            ?.filter { it.isQqNoticeBar() && it.parents().none { parent -> parent === list } }
            ?.toSet().orEmpty() else emptySet()
        for ((view, original) in notices.entries.toList()) {
            if (view.context.activity() === activity && view !in current) {
                if (view.visibility == View.GONE) view.visibility = original
                notices.remove(view)
            }
        }
        for (view in current) {
            if (view.visibility != View.GONE) {
                notices.putIfAbsent(view, view.visibility)
                view.visibility = View.GONE
            }
        }
    }

    internal fun moveEar(view: View, listTop: Int, baseTranslationY: Float) {
        val naturalTop = view.qqWindowY() - view.translationY + baseTranslationY
        val destination = baseTranslationY + (listTop - naturalTop).coerceAtLeast(0f)
        if (view.translationY != destination) view.translationY = destination
    }

    companion object {
        fun resetDrawerScale(home: View) {
            home.scaleX = 1f
            home.scaleY = 1f
        }
    }
}

internal fun View.isQqNoticeBar() =
    isType("com.tencent.biz.qui.noticebar.view.VQUINoticeBarLayout") ||
        isType("com.tencent.biz.qui.noticebar.QUINoticeBar") ||
        javaClass.name.startsWith("com.tencent.biz.qui.noticebar.") && javaClass.simpleName.endsWith("NoticeBarView")
