// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap

internal class QqSecondaryHeader(private val runtime: QqRuntime) {
    private data class Mount(
        val root: FrameLayout, val native: View, val originalVisibility: Int,
        val header: FrameLayout, val fold: ImageView, val theme: ThemeView,
    )
    private val mounts = WeakHashMap<Activity, Mount>()

    /** Null keeps QQ's own header and the existing fallback fold control. */
    fun bind(activity: Activity, signals: QqViewSignals, theme: ThemeView, initial: Boolean?): Boolean? {
        val root = signals.content as? FrameLayout ?: return null
        val nav = signals.secondaryNav ?: return null
        val module = theme.model.layout["main"]?.kmeerModule ?: return null
        val status = root.qqStatusBarHeight()
        if (root.width < root.dp(240) || root.height < root.dp(110) || !nav.isAttachedToWindow) return null
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("kmeext_qq_home_fold", 0),
            module, listOfNotNull("secondary", initial?.toString()).joinToString(":"))
        val folded = preference.folded(initial ?: true)
        val mount = mounts[activity]?.takeIf { it.root === root && it.native === nav && it.theme === theme &&
            it.header.parent === root } ?: run {
            restore(activity)
            val back = nav.qqNativeAction { it.label().lowercase() in setOf("返回", "back") ||
                it.idName() in setOf("ivTitleBtnLeft", "ivTitleBtnLeftImage") } ?: return null
            val backArt = artwork(nav, theme, "secondary.left") ?: return null
            val foldArt = artwork(nav, theme, "secondary.right") ?: return null
            val original = nav.visibility
            val header = FrameLayout(activity).apply { tag = "kmeext-qzs-header" }
            val center = status + (root.dp(100) + status) / 2
            val top = center - root.dp(30)
            fun button(caption: String, art: Drawable) = ImageView(activity).apply {
                setImageDrawable(art)
                contentDescription = caption
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = true
            }
            val backView = button("返回", backArt).apply {
                setOnClickListener {
                    if (!back.isAttachedToWindow || !back.isEnabled || !back.hasOnClickListeners()) {
                        restore(activity)
                    } else {
                        val alpha = nav.alpha
                        nav.alpha = 0f
                        nav.visibility = View.VISIBLE
                        try { if (!back.performClick()) restore(activity) }
                        finally {
                            nav.alpha = alpha
                            if (mounts[activity]?.header === header) nav.visibility = View.INVISIBLE
                        }
                    }
                }
            }
            header.addView(backView, FrameLayout.LayoutParams(root.dp(60), root.dp(60), Gravity.TOP or Gravity.START).apply {
                marginStart = root.dp(15)
                topMargin = top
            })
            val fold = button("折叠", foldArt).apply { tag = "kmeext-qzs-fold" }
            header.addView(fold, FrameLayout.LayoutParams(root.dp(60), root.dp(60), Gravity.TOP or Gravity.END).apply {
                marginEnd = root.dp(15)
                topMargin = top
            })
            val title = TextView(activity).apply {
                tag = "kmeext-qzs-title"
                text = "群助手"
                textSize = 22f
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                if (theme.dark) {
                    val plate = qqChromeTint(theme) or Color.BLACK
                    background = QqCaptionSurface(this, plate)
                    setTextColor(qqReadableColor(0xfff3f1f6.toInt(), plate))
                } else {
                    setTextColor(0xff444444.toInt())
                }
            }
            header.addView(title, FrameLayout.LayoutParams(-1, root.dp(60), Gravity.TOP or Gravity.START).apply {
                marginStart = root.dp(75)
                marginEnd = root.dp(75)
                topMargin = top
            })
            root.addView(header, FrameLayout.LayoutParams(-1, root.dp(110)))
            nav.visibility = View.INVISIBLE
            Mount(root, nav, original, header, fold, theme).also { mounts[activity] = it }
        }
        mount.fold.contentDescription = if (folded) "展开群助手" else "收起群助手"
        mount.fold.setOnClickListener {
            preference.setFolded(!folded)
            runtime.schedule(activity, true)
        }
        return folded
    }

    fun restore(activity: Activity) {
        val mount = mounts.remove(activity) ?: return
        mount.root.removeView(mount.header)
        if (mount.native.visibility == View.INVISIBLE) mount.native.visibility = mount.originalVisibility
    }

    private fun artwork(view: View, theme: ThemeView, role: String) =
        (theme.model.icons[role]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }
}
