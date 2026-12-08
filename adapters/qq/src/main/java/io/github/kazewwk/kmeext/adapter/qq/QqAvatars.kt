// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.engine.AvatarStyler
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.roundToInt

internal fun AvatarStyler.qqAvatar(view: View) {
    val image = view as? ImageView ?: return
    if (image.hasQqAvatarPendant()) {
        restore(image)
        return
    }
    applyFrameAroundContent(image, ::qqFrameHasOpenCenter)
}

private fun ImageView.hasQqAvatarPendant(): Boolean {
    val ownPendant = QqReflect.call(this, "getPendantId") as? Number
    if (ownPendant != null && ownPendant.toLong() > 0L) return true
    val parent = parent as? View ?: return false
    return parent.tree().any { sibling ->
        sibling !== this && sibling.isShown &&
            (sibling.javaClass.simpleName.contains("Pendant", ignoreCase = true) ||
                sibling.idName()?.contains("pendant", ignoreCase = true) == true) &&
            (sibling !is ImageView || sibling.drawable != null)
    }
}

/** A default portrait can have transparent corners, so check the actual head area. */
internal fun qqFrameHasOpenCenter(bitmap: Bitmap): Boolean {
    val radius = minOf(bitmap.width, bitmap.height) * .32f
    val centerX = (bitmap.width - 1) / 2f
    val centerY = (bitmap.height - 1) / 2f
    for (y in -8..8) for (x in -8..8) {
        if (x * x + y * y > 64) continue
        if (Color.alpha(bitmap.getPixel((centerX + radius * x / 8).roundToInt(),
                (centerY + radius * y / 8).roundToInt())) > 24) return false
    }
    return true
}

internal class QqAvatarBackplates(private val runtime: QqRuntime) {
    fun settings(styler: WindowStylers, views: Iterable<View>, theme: ThemeView) {
        val view = views.firstOrNull { it.isQqAvatarImage() && it.isShown } as? ImageView ?: return
        bind(styler, view, theme, "settings.avatarFrame", 70, 50)
    }

    fun drawer(styler: WindowStylers, root: View, theme: ThemeView) {
        val images = root.tree().filterIsInstance<ImageView>().filter { it.isQqAvatarImage() && it.isShown }.toList()
        val portrait = images.firstOrNull() ?: return
        val module = theme.model.layout["drawer"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule
        val footer = images.drop(1).firstOrNull { it.parents().any { parent ->
            parent.idName() in setOf("drawer_footer", "setting_me_footer", "drawer_bottom")
        } } ?: portrait.takeIf { module == "hana" }
        if (footer !== portrait) {
            val (plate, size) = when (module) {
                "scarlet" -> 62 to 42
                "amai" -> 77 to 70
                "ocha" -> 68 to 62
                else -> 80 to 60
            }
            bind(styler, portrait, theme, "drawer.avatarFrame", plate, size)
        }
        footer?.let { bind(styler, it, theme, "drawer.footerAvatarFrame", 68, 62) }
    }

    private fun bind(styler: WindowStylers, view: ImageView, theme: ThemeView, key: String, plateDp: Int, portraitDp: Int) {
        val spec = theme.model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image ?: return
        val layout = view.layoutParams ?: return
        // Keep the original portrait drawable and listener. QQ can update the account photo in this ImageView.
        if (view.background is QqAvatarPlateDrawable || layout.width <= 0 || layout.height <= 0 ||
            view.hasQqAvatarPendant()) return
        val artwork = runtime.image(view, spec.src) ?: return
        styler.avatar.restore(view)
        val density = view.resources.displayMetrics.density
        val plate = (plateDp * density).roundToInt()
        val portrait = (portraitDp * density).roundToInt()
        val width = layout.width
        val height = layout.height
        // Leave a larger QQ hit rectangle in place and center Kmeer's artwork inside it.
        val slotWidth = maxOf(width, plate)
        val slotHeight = maxOf(height, plate)
        val imageX = (slotWidth - portrait) / 2
        val imageY = (slotHeight - portrait) / 2
        val relative = view.isPaddingRelative
        val left = if (relative) view.paddingStart else view.paddingLeft
        val right = if (relative) view.paddingEnd else view.paddingRight
        val top = view.paddingTop
        val bottom = view.paddingBottom
        val scale = view.scaleType
        val clipped = view.clipToOutline
        styler.onVisualRestore(view, "qq:avatar-backplate") {
            val image = it as ImageView
            image.scaleType = scale
            image.clipToOutline = clipped
            if (relative) image.setPaddingRelative(left, top, right, bottom)
            else image.setPadding(left, top, right, bottom)
            image.layoutParams?.let { params ->
                if (params === layout && params.width == slotWidth && params.height == slotHeight) {
                    params.width = width
                    params.height = height
                    image.layoutParams = params
                }
            }
        }
        styler.backgroundDrawable(view, QqAvatarPlateDrawable(view, artwork, plate, slotWidth, slotHeight))
        view.clipToOutline = false
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setPaddingRelative(imageX, imageY, slotWidth - portrait - imageX, slotHeight - portrait - imageY)
        if (width != slotWidth || height != slotHeight) {
            layout.width = slotWidth
            layout.height = slotHeight
            view.layoutParams = layout
        }
    }
}

internal class QqAvatarPlateDrawable(
    view: ImageView, source: BitmapDrawable, val size: Int, width: Int, height: Int,
) : InsetDrawable(
    BitmapDrawable(view.resources, source.bitmap).apply {
        gravity = Gravity.FILL
        isFilterBitmap = true
    },
    (width - size) / 2, (height - size) / 2, (width - size + 1) / 2, (height - size + 1) / 2,
)
