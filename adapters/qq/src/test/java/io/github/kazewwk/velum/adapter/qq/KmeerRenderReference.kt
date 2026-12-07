// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.velum.adapter.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.kazewwk.velum.render.NinePatchFactory
import io.github.kazewwk.velum.theme.ResolvedTheme
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.Alignment
import io.github.kazewwk.velum.theme.model.AssetRef
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.ScaleMode
import io.github.kazewwk.velum.theme.model.ScrollAnchor
import io.github.kazewwk.velum.theme.model.VisualState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/**
 * Independent, static assembly from NTHomeBG, HomeMarginTop, NTHomeView, NTHomeCutListView,
 * FadingEdgeLayout, ChatBG, MessageListItem and NTDiyBubble. Asset names are read through the
 * resolved Kmeer mapping, with the corresponding limitations when a slot was lost on conversion.
 */
internal class KmeerRenderReference(
    private val theme: ResolvedTheme,
    private val view: ThemeView,
    private val page: QqRenderFixture,
    private val original: KmeerReferenceAssets.Source?,
) {
    private val model = view.model
    private val density = page.activity.resources.displayMetrics.density
    private val width = page.dp(411)

    fun assemble(screen: String) {
        val key = when {
            screen.startsWith("home") -> "main"
            screen.startsWith("chat") -> "chat"
            screen == "channel" -> "discover"
            else -> screen
        }
        when (key) {
            "main" -> home()
            "chat" -> chat()
            else -> page.root.tree().filterIsInstance<ViewGroup>().forEach { group ->
                if (group !== page.root && group !== page.tab) group.background = null
            }
        }
        val backdrop = model.surface(key).background
            ?: model.surface("main").background.takeIf { key in setOf("contacts", "discover") }
        val keyPrefix = when (key) {
            "main" -> "home"
            "chat" -> "chat"
            "drawer" -> "side"
            else -> null
        }
        val media = if (keyPrefix != null && !hasVideo(backdrop)) rawWall("${keyPrefix}_main_bg_1", backdrop) else null
        val child = media ?: wall(backdrop) ?: return
        page.root.addView(child, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun home() {
        val list = page.list ?: return
        list.background = null
        (page.title?.parent as? View)?.background = null
        page.panel?.tree()?.filterIsInstance<ViewGroup>()?.forEach { it.background = null }
        page.title?.setTextColor(model.components.titleBar?.textColor?.normal?.argb ?: page.ink)
        val item = model.components.listItem
        for (row in page.rows) {
            val name = if (row.pinned) "home_item_bg_top" else "home_item_bg_untop"
            row.fill.background = rawDrawable(name) ?: drawable(if (row.pinned) item?.pinnedBackground ?: item?.card?.background
                else item?.card?.background ?: item?.background)
            row.fill.setPadding(0, 0, 0, 0)
            item?.titleColor?.normal?.argb?.let(row.name::setTextColor)
            val frame = bitmap(model.components.avatar?.frame?.normal)
            if (frame != null && frame.getPixel(frame.width / 2, frame.height / 2) ushr 24 < 32) {
                row.avatar.foreground = BitmapDrawable(page.activity.resources, frame)
            }
        }
        val layout = model.layout["main"]
        val extra = original?.setting("home_top_height")?.toFloatOrNull() ?: layout?.headerHeight ?: when (layout?.kmeerModule) {
            "hana" -> 160f
            "amai" -> 190f
            "scarlet" -> if (layout.preset == 0) width / density / 2.5f + 50f else 185f
            else -> 0f
        }
        if (extra > 0f) {
            list.setPadding(0, (extra * density - page.dp(60)).toInt().coerceAtLeast(0), 0, 0)
            list.clipToPadding = false
        }
        // NT home initialization folds rabbit, tea and ling unless h_fold is false.
        // Tea has a 40dp control strip in addition to its five rows and the tail.
        val module = layout?.kmeerModule
        if (module in setOf("usagi", "ocha", "rrine")) {
            val strip = if (module == "ocha") 40 else 0
            list.layoutParams = list.layoutParams.apply { height = page.dp(strip + 5 + 5 * 80) }
        }
        val fields = (view.json["layout"] as? JsonObject)?.get("main") as? JsonObject
        val scale = if ((fields?.get("fadeUnit") as? JsonPrimitive)?.content == "px") 1f else density
        val top = (layout?.listTopFade ?: 0f) * scale
        val bottom = (layout?.listBottomFade ?: 0f) * scale
        if (top > 0f || bottom > 0f) {
            val parent = list.parent as FrameLayout
            val index = parent.indexOfChild(list)
            val params = list.layoutParams
            parent.removeView(list)
            val fade = FadeViewport(page, top, bottom).apply {
                translationY = list.translationY
                list.translationY = 0f
                addView(list, FrameLayout.LayoutParams(-1, -1))
            }
            parent.addView(fade, index, params)
        }
    }

    private fun chat() {
        page.chatRoot?.tree()?.filterIsInstance<ViewGroup>()?.filter {
            it === page.chatRoot || it.javaClass.name == "androidx.recyclerview.widget.RecyclerView"
        }?.forEach { it.background = null }
        (page.title?.parent as? View)?.background = rawDrawable("chat_titlebar_bg")
            ?: drawable(model.components.titleBar?.background)
        model.components.chatTitle?.textColor?.normal?.argb?.let { page.title?.setTextColor(it) }
        val input = model.components.inputBar
        page.composer?.background = drawable(input?.background)
        page.shortcuts?.background = rawDrawable("chat_input_ico_menu_bg")
            ?: drawable(input?.buttonsBackground ?: input?.background)
        val key = listOf("voice" to "menuyy", "album" to "menuxc", "camera" to "menuxj",
            "redPacket" to "menuhb", "emoji" to "menubq", "more" to "menugd")
        page.shortcuts?.tree()?.filterIsInstance<ImageView>()?.zip(key.asSequence())?.forEach { (image, slot) ->
            (rawDrawable("chat_input_ico_${slot.second}") ?: icon("input.${slot.first}", VisualState.NORMAL))?.let {
                image.setImageDrawable(it)
                image.scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        page.send?.let { send ->
            (rawDrawable(if (send.isEnabled) "chat_input_ico_send" else "chat_input_ico_sendun")
                ?: icon("input.send", if (send.isEnabled) VisualState.NORMAL else VisualState.DISABLED))?.let {
                send.background = it
                send.setTextColor(android.graphics.Color.TRANSPARENT)
            }
        }
        for (row in page.messages) {
            if (row.member) continue
            val spec = if (row.self) model.components.bubble?.self else model.components.bubble?.peer
            if (spec == null) continue
            val keyName = if (row.self) "bubble_my" else "bubble"
            val color = original?.setting(keyName)?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
            row.bubble.background = if (color != null) page.rounded(color, 20)
                else rawDrawable(keyName) ?: bitmap(spec.imageFor(VisualState.NORMAL))?.let(::bitmapDrawable)
                    ?: drawable(spec.background, spec.radius ?: 16f)
            row.bubble.setPadding(0, 0, 0, 0)
            spec.textColor?.normal?.argb?.let(row.text::setTextColor)
        }
    }

    private fun hasVideo(background: Background?): Boolean =
        background is Background.Video || background is Background.Layers && background.layers.any(::hasVideo)

    private fun rawWall(key: String, backup: Background?): View? {
        val source = original ?: return null
        val bitmap = source.image(key) ?: return null
        val layer = ((backup as? Background.Layers)?.layers?.firstOrNull() ?: backup) as? Background.Image
        val mode = source.setting("$key.mode")?.toIntOrNull()
        return when (mode) {
            0 -> scroll(bitmap, true)
            1, 4 -> scroll(bitmap, false)
            3 -> image(bitmap, ScaleMode.STRETCH, Alignment.CENTER)
            null -> if (layer?.scale == ScaleMode.SCROLL) scroll(bitmap, layer.anchor == ScrollAnchor.BOTTOM)
                else image(bitmap, layer?.scale ?: ScaleMode.CROP, layer?.align ?: Alignment.CENTER)
            else -> image(bitmap, ScaleMode.CROP, Alignment.CENTER)
        }
    }

    private fun rawDrawable(key: String) = original?.image(key)?.let(::bitmapDrawable)

    private fun bitmapDrawable(bitmap: Bitmap): Drawable = NinePatchFactory.create(bitmap, autoNinePatch = true)
        ?: BitmapDrawable(page.activity.resources, bitmap)

    private fun bitmap(asset: AssetRef?): Bitmap? {
        val path = asset?.select(width) ?: return null
        val bytes = theme.asset(path)?.read() ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun icon(key: String, state: VisualState): Drawable? =
        (model.icons[key]?.forState(state) as? IconSpec.Image)?.src?.let(::bitmap)
            ?.let { BitmapDrawable(page.activity.resources, it) }

    private fun drawable(value: Background?, radius: Float = 0f): Drawable? =
        when (val normal = value?.forState(VisualState.NORMAL)) {
            is Background.Color -> GradientDrawable().apply {
                setColor(normal.color.argb)
                cornerRadius = radius * density
            }
            is Background.MaterialFill -> ColorDrawable(normal.material.tint.normal?.argb ?: 0)
            is Background.Image -> bitmap(normal.src.normal)?.let {
                NinePatchFactory.create(it, autoNinePatch = true) ?: BitmapDrawable(page.activity.resources, it)
            }
            is Background.Layers -> LayerDrawable(normal.layers.mapNotNull { drawable(it, radius) }.toTypedArray())
            else -> null
        }

    private fun wall(background: Background?): View? = when (val spec = background?.forState(VisualState.NORMAL)) {
        is Background.Layers -> FrameLayout(page.activity).apply {
            spec.layers.mapNotNull(::wall).forEach { addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        is Background.Image -> bitmap(spec.src.normal)?.let { image ->
            if (spec.scale == ScaleMode.SCROLL) scroll(image, spec.anchor == ScrollAnchor.BOTTOM)
            else image(image, spec.scale, spec.align)
        }
        is Background.Video -> bitmap(spec.poster?.normal)?.let { image(it, spec.scale, spec.align) }
        is Background.Color -> View(page.activity).apply { setBackgroundColor(spec.color.argb) }
        else -> null
    }

    private fun scroll(bitmap: Bitmap, bottom: Boolean): View = FrameLayout(page.activity).apply {
        val height = (this@KmeerRenderReference.width.toFloat() * bitmap.height / bitmap.width).toInt()
        clipChildren = true
        addView(image(bitmap, ScaleMode.STRETCH, Alignment.CENTER),
            FrameLayout.LayoutParams(-1, height, if (bottom) Gravity.BOTTOM else Gravity.TOP))
    }

    private fun image(bitmap: Bitmap, scale: ScaleMode, align: Alignment) = ImageView(page.activity).apply {
        scaleType = when {
            scale == ScaleMode.STRETCH -> ImageView.ScaleType.FIT_XY
            scale == ScaleMode.FIT -> when (align) {
                Alignment.TOP, Alignment.TOP_LEFT -> ImageView.ScaleType.FIT_START
                Alignment.BOTTOM, Alignment.BOTTOM_RIGHT -> ImageView.ScaleType.FIT_END
                else -> ImageView.ScaleType.FIT_CENTER
            }
            else -> ImageView.ScaleType.CENTER_CROP
        }
        setImageBitmap(bitmap)
    }

    private class FadeViewport(fixture: QqRenderFixture, private val top: Float, private val bottom: Float)
        : FrameLayout(fixture.activity) {
        private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

        override fun dispatchDraw(canvas: Canvas) {
            val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            super.dispatchDraw(canvas)
            if (top > 0f) erase(canvas, 0f, top, -1, 0)
            if (bottom > 0f) erase(canvas, height - bottom, height.toFloat(), 0, -1)
            canvas.restoreToCount(save)
        }

        private fun erase(canvas: Canvas, start: Float, end: Float, from: Int, to: Int) {
            mask.shader = LinearGradient(0f, start, 0f, end, from, to, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, start, width.toFloat(), end, mask)
        }
    }
}
