package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.engine.AvatarStyler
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
