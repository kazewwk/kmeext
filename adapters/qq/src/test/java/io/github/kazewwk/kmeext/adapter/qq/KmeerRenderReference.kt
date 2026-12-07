// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.theme.ResolvedTheme
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Alignment
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ScaleMode
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import io.github.kazewwk.kmeext.theme.model.VisualState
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
            screen.startsWith("chat") || screen == "group-todo" -> "chat"
            screen in setOf("assistant", "forward") -> "other"
            screen == "login" -> "splash"
            screen == "channel" -> "discover"
            else -> screen
        }
        when (key) {
            "main" -> home()
            "chat" -> chat()
            "splash" -> {
                page.root.tree().filterIsInstance<ViewGroup>().filter { it !== page.root }.forEach { it.background = null }
                val logo = page.root.tree().filterIsInstance<ImageView>().firstOrNull {
                    it.contentDescription in setOf("QQ标志", "QQ")
                }
                val button = page.root.tree().filterIsInstance<android.widget.Button>().firstOrNull()
                (rawDrawable("splash_logo_ico") ?: bitmap(model.surface("splash").logo?.normal)?.let {
                    BitmapDrawable(page.activity.resources, it)
                })?.let { logo?.setImageDrawable(it) }
                (rawDrawable("splash_login_ico") ?: bitmap(model.surface("splash").loginButton?.normal)?.let {
                    BitmapDrawable(page.activity.resources, it)
                })?.let { artwork ->
                    button?.apply {
                        background = QqGlyphDrawable(artwork, glyphSize = 1)
                        setTextColor(Color.TRANSPARENT)
                    }
                }
            }
            "other" -> page.root.tree().filterIsInstance<ViewGroup>().filter { it !== page.root }.forEach {
                it.background = null
                if (screen == "assistant" && it is androidx.recyclerview.widget.RecyclerView) {
                    val params = it.layoutParams
                    params.height = page.dp(400)
                    it.layoutParams = params
                    it.isVerticalScrollBarEnabled = false
                }
            }
            "drawer" -> {
                page.root.tree().filterIsInstance<ViewGroup>().filter {
                    it !== page.root && it !== page.tab
                }.forEach { it.background = null }
                val drawer = page.root.tree().firstOrNull { it.isType(QqPages.DRAWER) }
                val assets = mapOf("扫一扫" to "scan", "打卡" to "clockun", "群聊" to "qun",
                    "QQ钱包" to "qb", "文件" to "wj", "收藏" to "sc")
                for (label in drawer?.tree()?.filterIsInstance<TextView>() ?: emptySequence()) {
                    val slot = assets[label.text.toString()]
                    val branch = label.parent as? ViewGroup
                    val glyph = branch?.tree()?.filterIsInstance<ImageView>()?.firstOrNull()
                    val image = when (slot) {
                        "clockun" -> rawDrawable("side_top_ico_clockun")
                        "scan" -> rawDrawable("side_top_ico_scan") ?: rawDrawable("side_bottom_ico_scan")
                        null -> null
                        else -> rawDrawable("side_bottom_ico_$slot")
                    }
                    if (image != null) glyph?.setImageDrawable(image)
                    val fallback = if (page.dark) 0xff27262e.toInt() else 0xfffaf6f8.toInt()
                    val themed = model.color("surface")?.argb ?: fallback
                    if (slot != null) branch?.background = rawDrawable("side_bottom_bg_$slot") ?: page.rounded(themed, 14)
                    val ink = model.components.drawerPanel?.menuTextColor?.normal?.argb ?: label.currentTextColor
                    label.setTextColor(qqReadableColor(ink, themed))
                }
            }
            else -> page.root.tree().filterIsInstance<ViewGroup>().forEach { group ->
                if (group !== page.root && group !== page.tab) group.background = null
            }
        }
        if (screen == "channel") {
            // The 17090 channel list is a host pane. Give its neutral fixture labels the
            // same readable base ink as the reference's light surface.
            page.root.tree().filterIsInstance<TextView>()
                .filter { label -> label.parents().none { it === page.tab } }
                .forEach { it.setTextColor(0xff202124.toInt()) }
        }
        if (screen != "drawer" && page.tab.parent != null) homeBottom(screen == "home-menu")
        if (screen == "group-todo") {
            page.root.tree().firstOrNull(View::isQqNotificationList)?.let { todo ->
                todo.background = rawDrawable("chat_card_bg") ?: page.rounded(page.paper, 14)
            }
        }
        val backdrop = model.surface(key).background
            ?: model.surface("main").background.takeIf { key in setOf("contacts", "discover") }
        val keyPrefix = when (key) {
            "main" -> "home"
            "chat" -> "chat"
            "drawer" -> "side"
            "other" -> "other"
            "splash" -> "splash"
            else -> null
        }
        val slot = if (key == "splash") "splash_main_bg" else keyPrefix?.let { "${it}_main_bg_1" }
        val login = if (screen == "login") {
            val raw = original?.image("other_main_bg_1")
            val other = model.surface("other").background
            val image = (other as? Background.Layers)?.layers?.filterIsInstance<Background.Image>()?.firstOrNull()
                ?: other as? Background.Image
            (raw ?: bitmap(image?.src?.normal))?.let { scroll(it, true) }
        } else null
        val media = if (slot != null && !hasVideo(backdrop)) rawWall(slot, backdrop) else null
        val child = login ?: media ?: wall(backdrop) ?: return
        page.root.addView(child, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun home() {
        val list = page.list ?: return
        list.background = null
        val refresh = list.parent as? com.tencent.mobileqq.springhb.widget.HongBaoSmartRefreshLayout
        refresh?.background = null
        refresh?.tree()?.filterIsInstance<com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView>()
            ?.forEach { it.background = null }
        (page.title?.parent as? View)?.background = null
        page.panel?.tree()?.filterIsInstance<ViewGroup>()?.forEach { it.background = null }
        page.title?.setTextColor(model.components.titleBar?.textColor?.normal?.argb ?: page.ink)
        val module = model.layout["main"]?.kmeerModule
        if (module == "rrine") {
            val titleAction = (page.title?.parent as? View)?.tree()?.filterIsInstance<ImageView>()
                ?.firstOrNull { it.contentDescription == "添加" }
            rawDrawable("home_msgbox_ico")?.let { titleAction?.setImageDrawable(it) }
        }
        val search = list.tree().firstOrNull { it.isType(QqFinders.SEARCH_BAR) }
        val query = search?.tree()?.filterIsInstance<TextView>()?.firstOrNull()
        if (query != null) {
            val back = rawDrawable("home_search_bg_center") ?: drawable(model.components.searchBar?.center)
            val color = qqChromeTint(view)
            query.background = back ?: page.rounded(color, 12)
            query.setTextColor(qqReadableColor(query.currentTextColor, qqSurfaceColor(Background.Color(
                io.github.kazewwk.kmeext.theme.model.ThemeColor(color)), view.dark)))
        }
        val item = model.components.listItem
        for (row in page.rows) {
            val name = if (row.pinned) "home_item_bg_top" else "home_item_bg_untop"
            row.fill.background = rawDrawable(name) ?: drawable(if (row.pinned) item?.pinnedBackground ?: item?.card?.background
                else item?.card?.background ?: item?.background)
            row.fill.setPadding(0, 0, 0, 0)
            row.divider.visibility = View.INVISIBLE
            item?.titleColor?.normal?.argb?.let(row.name::setTextColor)
            if (row.pinned) {
                val tag = row.fill.tree().filterIsInstance<TextView>().firstOrNull { it.text == "置顶" }
                if (tag != null) {
                    original?.setting("home_item_topico_text")?.takeIf(String::isNotBlank)?.let { tag.text = it }
                    original?.setting("home_item_topico_textcolor")?.let(::parseColor)?.let(tag::setTextColor)
                    val color = original?.setting("home_item_topico_bg")?.let(::parseColor)
                    if (color != null) tag.background = page.rounded(color, 5)
                }
            }
            if (module == "rrine") {
                val mark = rawDrawable(if (row.pinned) "home_item_ico_top" else "home_item_ico_untop")
                val size = page.dp(14)
                mark?.setBounds(0, 0, size, size)
                row.name.setCompoundDrawablesRelative(mark, null, null, null)
                row.name.compoundDrawablePadding = page.dp(2)
            }
            val frame = bitmap(model.components.avatar?.frame?.normal)
            if (frame != null && frame.getPixel(frame.width / 2, frame.height / 2) ushr 24 < 32) {
                row.avatar.foreground = BitmapDrawable(page.activity.resources, frame)
            }
        }
        val layout = model.layout["main"]
        val homeHeight = original?.setting("home_top_height")?.toFloatOrNull() ?: layout?.headerHeight
        val extra = when (layout?.kmeerModule) {
            "hana" -> 80f + (homeHeight ?: 160f)
            "amai" -> 90f + (homeHeight ?: 190f)
            "breeze" -> 65f + (homeHeight ?: 10f)
            "scarlet" -> {
                // NTHomeBG also positions the lower card at 119dp + width/8 (mode 0);
                // C1967 has a separate list offset.
                val offset = if (layout.preset == 1) 185f else 60f + width / density / 2.5f
                offset + (homeHeight?.takeUnless { it == 119f || it == 110f } ?: 60f)
            }
            else -> homeHeight ?: 0f
        }.takeIf { model.surface("main").background?.let { it != Background.None } == true } ?: 0f
        if (extra > 0f) {
            val flanOffset = if (module == "scarlet") original?.setting("flan_home_list_h_fix")?.toFloatOrNull() else null
            val offset = flanOffset ?: layout?.listOffset ?: 0f
            val margin = original?.setting("home_lr_margin")?.toFloatOrNull() ?: layout?.listInset ?: 0f
            val side = (margin * density).toInt()
            list.setPadding(side, ((extra + offset) * density - page.dp(60)).toInt().coerceAtLeast(0), side, 0)
            list.clipToPadding = false
        }
        // NT home initialization folds rabbit, tea and ling unless h_fold is false.
        // Tea has a 40dp control strip in addition to its five rows and the tail.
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

    // ej4 gives QQTabLayout 0×0 here. Assemble the visible HomeBottomView artwork.
    private fun homeBottom(expanded: Boolean) {
        val module = model.layout["main"]?.kmeerModule ?: return
        val panel = page.tab.parent as? FrameLayout ?: return
        val popup = when (module) {
            "hana", "ocha" -> 76
            "rrine", "scarlet" -> 80
            else -> 0
        }
        page.tab.visibility = View.INVISIBLE
        if (popup > 0) {
            val opener = rawDrawable(if (module == "scarlet") "home_popmenu_ico_open" else "home_tab_ico_open")
                ?: icon("tab.expand", VisualState.NORMAL)
            val side = when (module) { "ocha" -> 25; "scarlet" -> 0; else -> 40 }
            val bottom = if (module == "scarlet") 30 else 40
            val gravity = Gravity.BOTTOM or if (module == "scarlet") Gravity.CENTER_HORIZONTAL else Gravity.END
            if (expanded) {
                panel.addView(View(page.activity).apply { setBackgroundColor(0x24000000) }, FrameLayout.LayoutParams(-1, -1))
                val buttons = listOf("xx" to "message", "lxr" to "contacts", "kj" to "discover")
                for ((index, pair) in buttons.withIndex()) {
                    val (slot, key) = pair
                    val art = rawDrawable("home_tab_ico_$slot") ?: icon("tab.$key", VisualState.NORMAL) ?: continue
                    val entry = ImageView(page.activity).apply { setImageDrawable(art); scaleType = ImageView.ScaleType.FIT_CENTER }
                    panel.addView(entry, FrameLayout.LayoutParams(page.dp(popup), page.dp(popup), gravity).apply {
                        rightMargin = page.dp(if (module == "rrine" && index != 1) side + popup else side)
                        bottomMargin = page.dp(when (module) {
                            "rrine" -> if (index == 2) bottom else bottom + popup
                            "scarlet" -> bottom + popup
                            else -> bottom + popup * (index + 1)
                        })
                    })
                    if (module == "scarlet") entry.translationX = page.dp((index - 1) * popup).toFloat()
                }
            }
            val control = ImageView(page.activity).apply {
                setImageDrawable(opener)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "展开底栏"
            }
            panel.addView(control, FrameLayout.LayoutParams(page.dp(popup), page.dp(popup), gravity).apply {
                rightMargin = page.dp(side)
                bottomMargin = page.dp(bottom)
            })
            return
        }
        val row = LinearLayout(page.activity).apply {
            gravity = Gravity.CENTER
            background = rawDrawable(when (module) {
                "amai" -> "home_tab_bg_sweet"
                "breeze" -> "home_tab_bg_ccon"
                else -> "home_tab_bg"
            }) ?: drawable(model.components.tabBar?.background)
        }
        val height = when (module) { "amai" -> 60; "breeze" -> 82; else -> 80 }
        val side = when (module) { "amai" -> 35; "breeze" -> 25; else -> 15 }
        val bottom = when (module) { "amai" -> 35; "breeze" -> 25; else -> 20 }
        panel.addView(row, FrameLayout.LayoutParams(if (module == "breeze") page.dp(180) else -1, page.dp(height),
            Gravity.BOTTOM or Gravity.END).apply {
            setMargins(page.dp(side), 0, page.dp(side), page.dp(bottom))
        })
        val buttons = listOf("xx" to "message", "lxr" to "contacts", "kj" to "discover")
        for ((slot, key) in if (module == "breeze") buttons.filter { it.first != "lxr" } else buttons) {
            val target = FrameLayout(page.activity)
            val button = ImageView(page.activity).apply {
                setImageDrawable(rawDrawable("home_tab_ico_$slot") ?: icon("tab.$key", VisualState.NORMAL))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val size = page.dp(if (module == "breeze") 60 else 50)
            target.addView(button, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            row.addView(target, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun parseColor(value: String) = runCatching { android.graphics.Color.parseColor(value) }.getOrNull()

    private fun chat() {
        page.chatRoot?.tree()?.filterIsInstance<ViewGroup>()?.filter {
            it === page.chatRoot || it.javaClass.name == "androidx.recyclerview.widget.RecyclerView"
        }?.forEach { it.background = null }
        (page.title?.parent as? View)?.background = rawDrawable("chat_titlebar_bg")
            ?: drawable(model.components.titleBar?.background)
        model.components.chatTitle?.textColor?.normal?.argb?.let { page.title?.setTextColor(it) }
        val input = model.components.inputBar
        page.composer?.background = drawable(input?.background)
        val editor = page.editor
        if (editor != null) {
            val field = rawDrawable("chat_edit_bg") ?: drawable(model.components.inputField?.background ?: input?.fieldBackground)
            if (field != null && model.layout["main"]?.kmeerModule == "hana") {
                page.composer?.apply {
                    background = InsetDrawable(field, page.dp(16), page.dp(7), page.dp(16), page.dp(6))
                    setPadding(0, 0, 0, 0)
                }
                editor.background = null
            } else if (field != null) {
                editor.background = field
            }
            editor.setPadding(page.dp(13), 0, page.dp(12), 0)
            original?.setting("chat_edit_hint_text")?.let { editor.hint = it }
        }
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
                send.background = QqGlyphDrawable(it, 0, square = model.layout["main"]?.kmeerModule == "hana")
                send.setTextColor(android.graphics.Color.TRANSPARENT)
            }
        }
        for (row in page.messages) {
            if (row.member) continue
            val spec = if (row.self) model.components.bubble?.self else model.components.bubble?.peer
            if (spec == null) continue
            val keyName = if (row.self) "bubble_my" else "bubble"
            val color = original?.setting(keyName)?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
            val artwork = if (color != null) page.rounded(color, 20)
                else rawDrawable(keyName) ?: bitmap(spec.imageFor(VisualState.NORMAL))?.let(::bitmapDrawable)
                    ?: drawable(spec.background, spec.radius ?: 16f)
            val padding = android.graphics.Rect()
            val inset = spec.drawableInset
            val background = if (artwork != null && inset != null) {
                InsetDrawable(artwork, (inset.left * density).toInt(), (inset.top * density).toInt(),
                    (inset.right * density).toInt(), (inset.bottom * density).toInt())
            } else artwork
            if (artwork?.getPadding(padding) == true && padding != android.graphics.Rect()) {
                background?.getPadding(padding)
            } else {
                padding.set(row.bubble.paddingLeft, row.bubble.paddingTop, row.bubble.paddingRight, row.bubble.paddingBottom)
            }
            row.bubble.background = background
            row.bubble.setPadding(padding.left, padding.top, padding.right, padding.bottom)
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
