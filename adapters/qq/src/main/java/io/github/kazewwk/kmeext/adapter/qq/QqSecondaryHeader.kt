// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap

// RunnableC0007.java:907–917 stacks a 110dp header above the existing list.
internal const val QQ_GROUP_ASSISTANT_LIST_TOP_DP = 110

private val backChevron = Path().apply {
    moveTo(32f, 7f)
    lineTo(14f, 25f)
    lineTo(32f, 43f)
    lineTo(37f, 38f)
    lineTo(24f, 25f)
    lineTo(37f, 12f)
    close()
}

internal class QqSecondaryHeader(private val runtime: QqRuntime) {
    private data class Mount(
        val root: FrameLayout, val native: View, val originalVisibility: Int,
        val header: FrameLayout, val title: TextView, val fold: ImageView, val theme: ThemeView,
    )
    private val mounts = WeakHashMap<Activity, Mount>()

    /** Null keeps QQ's own header and the existing fallback fold control. */
    fun bind(activity: Activity, signals: QqViewSignals, theme: ThemeView, initial: Boolean?): Boolean? {
        val root = signals.content as? FrameLayout ?: return null
        val nav = signals.secondaryNav ?: return null
        val module = theme.model.layout["main"]?.kmeerModule ?: return null
        val status = root.qqStatusBarHeight()
        if (root.width < root.dp(240) || root.height < root.dp(QQ_GROUP_ASSISTANT_LIST_TOP_DP) || !nav.isAttachedToWindow) return null
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("kmeext_qq_home_fold", 0),
            module, listOfNotNull("secondary", initial?.toString()).joinToString(":"))
        val folded = preference.folded(initial ?: true)
        val titleInk = if (theme.dark) theme.model.color("textPrimary")?.argb ?: 0xfff3f1f6.toInt()
            else 0xff666666.toInt()
        val mount = mounts[activity]?.takeIf { it.root === root && it.native === nav && it.theme === theme &&
            it.header.parent === root } ?: run {
            restore(activity)
            val back = nav.qqNativeAction { it.label().lowercase() in setOf("返回", "back") ||
                it.idName() in setOf("ivTitleBtnLeft", "ivTitleBtnLeftImage") } ?: return null
            val backArt = artwork(nav, theme, "secondary.left") ?: return null
            val foldArt = artwork(nav, theme, "secondary.right") ?: return null
            val original = nav.visibility
            val header = FrameLayout(activity).apply { tag = "kmeext-qzs-header" }
            // QzsView.java:64–95 centers two 60dp assets and the title in this row.
            val center = status + (root.dp(100) + status) / 2
            val top = center - root.dp(30)
            fun button(caption: String, art: Drawable) = ImageView(activity).apply {
                setImageDrawable(art)
                contentDescription = caption
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = true
            }
            val backView = button("返回", backArt).apply {
                val capsule = backCapsuleColor(backArt.bitmap)
                if (capsule != null) {
                    val color = qqReadableColor(titleInk, capsule)
                    background = backArt
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(navigationGlyph(root.dp(13), false, listOf(backChevron to color)))
                } else qqSupportOperationArt(theme.qqHomePanelColor())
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
                setTextColor(titleInk)
            }
            header.addView(title, FrameLayout.LayoutParams(-1, root.dp(60), Gravity.TOP or Gravity.START).apply {
                marginStart = root.dp(75)
                marginEnd = root.dp(80)
                topMargin = top
            })
            root.addView(header, FrameLayout.LayoutParams(-1, root.dp(QQ_GROUP_ASSISTANT_LIST_TOP_DP)))
            nav.visibility = View.INVISIBLE
            Mount(root, nav, original, header, title, fold, theme).also { mounts[activity] = it }
        }
        runtime.ctx.style(activity, Feature.COMPONENTS) { it.qqWallpaperTextWithShadow(mount.title, StateValue(ThemeColor(titleInk))) }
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

    /** The bundled narrow capsule has no directional mark. Subtheme artwork can supply one. */
    private fun backCapsuleColor(image: Bitmap): Int? {
        if (image.config == Bitmap.Config.HARDWARE || image.width != image.height || image.width < 16) return null
        val size = image.width
        val center = image.getPixel(size / 2, size / 2)
        if (Color.alpha(center) < 224) return null
        if (listOf(5, 11).any { Color.alpha(image.getPixel(size * it / 16, size / 2)) > 32 }) return null
        for (y in 3..5) for (x in 7..9) {
            val pixel = image.getPixel(size * x / 16, size * y / 8)
            if (Color.alpha(pixel) < 224 || ColorContrast.ratio(ThemeColor(pixel), ThemeColor(center)) > 1.3) {
                return null
            }
        }
        return center
    }

    private fun artwork(view: View, theme: ThemeView, role: String) =
        (theme.model.icons[role]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }
}
