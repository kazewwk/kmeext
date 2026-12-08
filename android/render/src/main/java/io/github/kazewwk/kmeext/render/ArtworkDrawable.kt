package io.github.kazewwk.kmeext.render

import android.content.res.ColorStateList
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper

/** The host can change the drawable state without recoloring the theme's artwork. */
open class ArtworkDrawable(artwork: Drawable) : DrawableWrapper(artwork) {
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun setTintList(tint: ColorStateList?) = Unit
}
