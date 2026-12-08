// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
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
import io.github.kazewwk.kmeext.render.NinePatchGuides
import io.github.kazewwk.kmeext.render.bitmap.StackBlur
import io.github.kazewwk.kmeext.theme.KmeerLab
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
    private val lab: KmeerLab = KmeerLab(),
    private val trimmedBubbleSides: Set<Boolean> = emptySet(),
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
        if (screen == "channel") {
            // The 17090 channel list is a host pane. Give its neutral fixture labels the
            // same readable base ink as the reference's light surface.
            page.root.tree().filterIsInstance<TextView>()
                .filter { label -> label.parents().none { it === page.tab } }
                .forEach { it.setTextColor(0xff202124.toInt()) }
        }
        if (screen != "drawer" && page.tab.parent != null) homeBottom()
        val surface = model.surface(key)
        val regular = surface.background ?: model.surface("main").background.takeIf { key in setOf("contacts", "discover") }
        val secret = surface.special.firstOrNull()?.background
        val entered = page.editor?.text?.toString().orEmpty()
        val keys = lab.egg?.keywords.orEmpty().flatMap { it.split('/') }.filter(String::isNotEmpty)
            .ifEmpty { original?.setting("chat_sp_bg_key").orEmpty().split('/').filter(String::isNotEmpty) }
            .ifEmpty { KmeerLab.DEFAULT_EGG_KEYWORDS }
        val egg = key == "chat" && lab.egg?.enabled != false && keys.any { entered.contains(it) }
        val useSecret = key == "chat" && secret != null && ((lab.egg?.reverse == true) xor egg)
        val backdrop = if (useSecret) secret else regular
        val keyPrefix = when (key) {
            "main" -> "home"
            "chat" -> "chat"
            "drawer" -> "side"
            else -> null
        }
        val media = if (keyPrefix != null && !hasVideo(backdrop)) rawWall(
            if (useSecret) "chat_main_bg_sp" else "${keyPrefix}_main_bg_1", backdrop,
        ) else null
        val child = if (key == "chat" && lab.display?.chatBackground == false) {
            View(page.activity).apply { setBackgroundColor(Color.WHITE) }
        } else media ?: wall(backdrop) ?: return
        page.root.addView(child, 0, FrameLayout.LayoutParams(-1, -1))
        if (key == "chat") chatCards()
    }

    private fun home() {
        val list = page.list ?: return
        list.background = null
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

    // ej4 gives QQTabLayout 0×0 here. Draw HomeBottomView's resting state.
    private fun homeBottom() {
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
            val control = ImageView(page.activity).apply {
                setImageDrawable(opener)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "展开底栏"
            }
            panel.addView(control, FrameLayout.LayoutParams(page.dp(popup), page.dp(popup),
                Gravity.BOTTOM or if (module == "scarlet") Gravity.CENTER_HORIZONTAL else Gravity.END).apply {
                rightMargin = page.dp(when (module) { "ocha" -> 25; "scarlet" -> 0; else -> 40 })
                bottomMargin = page.dp(if (module == "scarlet") 30 else 40)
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
        val module = model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule
        val titleGroup = page.title?.parent as? ViewGroup
        titleGroup?.background = when (module) {
            "usagi", "scarlet", "rrine" -> rawDrawable("chat_titlebar_bg")
            "breeze" -> rawDrawable("chat_title0_bg")
            else -> null
        }
        titleGroup?.tree()?.filterIsInstance<ImageView>()?.forEach { control ->
            val key = when (control.contentDescription) {
                "返回" -> "chat_titlebar_ico_back"
                "聊天设置" -> "chat_titlebar_ico_menu"
                else -> return@forEach
            }
            rawDrawable(key)?.let { control.setImageDrawable(it) }
        }
        page.title?.setTextColor(original?.setting("chat_title_text_color")?.let(::parseColor) ?: 0xff666666.toInt())
        page.todo?.let { todo ->
            val edges = when (module) {
                "hana" -> listOf(15, 15)
                "amai" -> listOf(15, 80)
                "ocha" -> listOf(20, 10)
                "scarlet" -> listOf(15, 18)
                "breeze" -> listOf(20, 15)
                "rrine" -> listOf(10, 85)
                else -> listOf(15, 12)
            }
            todo.setPadding(page.dp(edges[0]), page.dp(edges[1]), page.dp(edges[0]), 0)
        }
        val input = model.components.inputBar
        page.composer?.background = drawable(input?.background)
        val editor = page.editor
        if (editor != null) {
            val default = when (module) {
                "scarlet", "rrine" -> 0
                "breeze" -> 0xfff4f4f4.toInt()
                "ocha" -> 0xefffffff.toInt()
                else -> 0xeffff1ed.toInt()
            }
            val field = original?.setting("chat_edit_bg")?.let(::parseColor)
                ?.let { drawable(Background.Color(io.github.kazewwk.kmeext.theme.model.ThemeColor(it)), 20f) }
                ?: rawDrawable("chat_edit_bg") ?: if (original == null) {
                    drawable(model.components.inputField?.background ?: input?.fieldBackground, 20f)
                } else null
            val editBackground = field ?: drawable(Background.Color(io.github.kazewwk.kmeext.theme.model.ThemeColor(default)), 20f)
            if (editBackground != null && module in setOf("hana", "amai")) {
                page.composer?.apply {
                    background = InsetDrawable(editBackground, page.dp(16), page.dp(7), page.dp(16), page.dp(6))
                    setPadding(0, 0, 0, 0)
                }
                editor.background = null
            } else {
                editor.background = editBackground
            }
            val side = page.dp(if (module == "rrine") 12 else 16)
            editor.setPadding(side, page.dp(6), side, page.dp(6))
            editor.setTextColor(original?.setting("chat_edit_text_color")?.let(::parseColor) ?: 0xff444444.toInt())
            editor.setHintTextColor(original?.setting("chat_edit_hint_text_color")?.let(::parseColor) ?: 0x88444444.toInt())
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
        val pair = original?.let { it.hasSampleBubble("bubble") && it.hasSampleBubble("bubble_my") } == true
        val scale = when (page.activity.resources.displayMetrics.widthPixels) {
            in 720..800 -> .5f
            in 1440..2400 -> 1f
            else -> .75f
        }
        val autoPatch = original?.setting("auto_9_patch")?.let { it.isNotEmpty() && it != "0" } == true
        for (row in page.messages) {
            if (if (row.self) lab.chat?.hideSelfAvatar == true else lab.chat?.hidePeerAvatar == true) {
                row.avatarSlot?.apply {
                    alpha = 0f
                    visibility = View.GONE
                }
            }
            if (row.member || !row.nativeSkin) continue
            val spec = if (row.self) model.components.bubble?.self else model.components.bubble?.peer
            val keyName = if (row.self) "bubble_my" else "bubble"
            val color = original?.setting(keyName)?.takeIf { pair }?.let { runCatching { Color.parseColor(it) }.getOrNull() }
            val image = if (autoPatch) original?.image(keyName, preferred = "qhd", baseOnly = !pair)
                else original?.image(keyName, baseOnly = !pair)
            val artwork = if (color != null) referenceSolid(color)
                else image?.let {
                    NinePatchFactory.createKmeer(it, if (autoPatch) scale else 1f, inspect = { bitmap, guides ->
                        if (row.self in trimmedBubbleSides) imageEnvelope(bitmap, guides) else null
                    })
                }
                    ?: referenceSolid(if (module == "ocha") 0xefffffff.toInt() else 0xe6ffebeb.toInt())
            val margin = lab.bubbleMargin
            fun edge(labValue: Int?, edge: String) = (labValue ?: original?.setting("bubble_margin_$edge")
                ?.toIntOrNull()?.takeIf { it in -5..5 } ?: 3).coerceIn(-5, 5)
            val bounds = Rect(edge(margin?.left, "left"), edge(margin?.top, "top"),
                edge(margin?.right, "right"), edge(margin?.bottom, "bottom"))
            val bubble = row.bubble
            val horizontal = if (row.self) bubble.paddingLeft else bubble.paddingRight
            val top = bubble.paddingTop
            val bottom = bubble.paddingBottom
            bubble.background = ReferenceBubble(artwork, bounds)
            bubble.setPadding(horizontal, top, horizontal, bottom)
            val fallback = when (module) {
                "scarlet" -> Color.WHITE
                "breeze", "rrine" -> 0xe6444444.toInt()
                else -> 0xe6666666.toInt()
            }
            row.text.setTextColor(spec?.textColor?.normal?.argb ?: fallback)
        }
        page.chatViewport?.let { list ->
            val scale = (lab.topScale ?: KmeerLab.DEFAULT_TOP_SCALE) / 100f
            val status = if (android.os.Build.VERSION.SDK_INT >= 30) {
                page.activity.window.decorView.rootWindowInsets
                    ?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars())?.top ?: 0
            } else 0
            val configured = original?.setting("chat_top_height")?.toIntOrNull()
            val target = when (module) {
                "hana" -> page.dp(70 + ((configured ?: 160) * scale).toInt()) + status
                "amai" -> page.dp(((configured ?: 190) * scale).toInt()) + status
                "breeze" -> page.dp(61 + ((configured ?: 0) * scale).toInt()) + status
                "rrine" -> page.dp(((configured ?: 140) * scale).toInt()) + status
                "usagi" -> page.dp(70) + status
                "ocha" -> page.dp(60) + status
                "scarlet" -> page.dp(53) + status
                else -> 0
            }
            val contentY = IntArray(2).also(page.activity.findViewById<View>(android.R.id.content)::getLocationInWindow)[1]
            val decorY = IntArray(2).also(page.activity.window.decorView::getLocationInWindow)[1]
            val nativeNoticeEdge = page.todo?.let { todo ->
                page.dp(60 + 23) + todo.paddingTop + todo.paddingBottom + contentY - decorY
            } ?: 0
            val gap = (maxOf(target, nativeNoticeEdge) - page.dp(60) - (contentY - decorY)).coerceAtLeast(0)
            list.setPadding(list.paddingLeft, list.paddingTop + page.dp(20) + gap,
                list.paddingRight, list.paddingBottom + page.dp(10))
            list.clipToPadding = false
            (list as? androidx.recyclerview.widget.RecyclerView)?.let { viewport ->
                val top = lab.fade?.chatTop ?: original?.setting("fad_chat_top")?.toIntOrNull() ?: 160
                val bottom = lab.fade?.chatBottom ?: original?.setting("fad_chat_bottom")?.toIntOrNull() ?: 120
                viewport.drawing = { canvas, draw -> drawChatFade(canvas, viewport, top, bottom, draw) }
            }
        }
        page.systemTip?.let { label ->
            val ink = original?.setting("nick_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0xe6666666.toInt()
            label.setTextColor(ink)
            val params = label.layoutParams as? ViewGroup.MarginLayoutParams
            if (params != null) {
                params.leftMargin += page.dp(20)
                params.rightMargin += page.dp(20)
                label.layoutParams = params
            }
        }
        page.editor?.let { editor ->
            editor.hint = lab.chat?.inputHint?.takeIf(String::isNotEmpty)
                ?: original?.setting("chat_edit_hint_text") ?: "请输入消息内容…"
            editor.setTextColor(original?.setting("chat_edit_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0xff444444.toInt())
            editor.setHintTextColor(original?.setting("chat_edit_hint_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0x88444444.toInt())
            editor.highlightColor = 0x66f57882
            if (editor.text.toString().startsWith('@')) {
                val accent = original?.setting("chat_edit_at_text_color")?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                    ?: kmeerMentionAccent(0xff1561af.toInt())
                editor.text?.setSpan(android.text.style.ForegroundColorSpan(accent), 0, editor.text.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (lab.display?.cameraEntry == false) page.shortcuts?.tree()?.firstOrNull {
            it.contentDescription == "拍摄"
        }?.let { (it.parent as? View)?.visibility = View.INVISIBLE }
    }

    private fun drawChatFade(canvas: Canvas, viewport: View, top: Int, bottom: Int, draw: () -> Unit) {
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        if (width <= 0f || height <= 0f) {
            draw()
            return
        }
        val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        val layer = canvas.saveLayer(0f, 0f, width, height, null)
        draw()
        if (top > 0) {
            mask.shader = LinearGradient(0f, 0f, 0f, top.toFloat(), Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, height, mask)
        }
        if (bottom > 0) {
            mask.shader = LinearGradient(0f, height - bottom, 0f, height, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, height, mask)
        }
        canvas.restoreToCount(layer)
    }

    private fun imageEnvelope(image: Bitmap, guides: NinePatchGuides): Rect? {
        val visible = Rect(guides.xDivs.first(), guides.yDivs.first(), guides.xDivs.last(), guides.yDivs.last())
        for (y in 0 until image.height) for (x in 0 until image.width) {
            if (Color.alpha(image.getPixel(x, y)) > 0) visible.union(x, y, x + 1, y + 1)
        }
        return visible.takeUnless { it == Rect(0, 0, image.width, image.height) }
    }

    private fun referenceSolid(color: Int): Drawable {
        val size = (30f * density).toInt()
        val padding = (7f * density).toInt()
        val radius = (10f * density).toInt().toFloat()
        val edge = size + padding * 2
        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(padding.toFloat(), padding.toFloat())
        val last = size.toFloat()
        val path = android.graphics.Path().apply {
            moveTo(radius, 0f)
            lineTo(last - radius, 0f)
            quadTo(last, 0f, last, radius)
            lineTo(last, last - radius)
            quadTo(last, last, last - radius, last)
            lineTo(radius, last)
            quadTo(0f, last, 0f, last - radius)
            lineTo(0f, radius)
            quadTo(0f, 0f, radius, 0f)
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        val start = (edge - 10) / 2
        val divisions = intArrayOf(start, start + 10)
        val chunk = NinePatchFactory.buildChunk(edge, edge, NinePatchGuides(divisions, divisions, Rect()))
        return android.graphics.drawable.NinePatchDrawable(null, bitmap, chunk, Rect(), null)
    }

    private inner class ReferenceBubble(private val art: Drawable, private val margins: Rect) : Drawable() {
        override fun draw(canvas: Canvas) {
            fun dp(value: Float) = (value * density).toInt()
            art.setBounds(bounds.left + dp(margins.left.toFloat()) - dp(.5f),
                bounds.top + dp(margins.top.toFloat()) + dp(1.6f),
                bounds.right - dp(margins.right.toFloat()) + dp(.5f),
                bounds.bottom - dp(margins.bottom.toFloat()) - dp(1.6f))
            art.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Translucent drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun chatCards() {
        val module = model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule
        val keys = if (module == "ocha") listOf("chat_card_bg", "chat_main_fg_1") else listOf("chat_card_bg", "chat_card_fg")
        for ((index, name) in keys.withIndex()) {
            val art = rawDrawable(name) ?: continue
            val top = if (index == 1 && module in setOf("amai", "rrine")) 66 else 0
            val horizontal = when (module) { "amai" -> 5; "ocha" -> 17; "breeze" -> 7; else -> 0 }
            val bottom = when (module) { "amai" -> 5; "ocha" -> 60; "breeze" -> 70; else -> 0 }
            val config = FrameLayout.LayoutParams(-1, -1).apply {
                setMargins(page.dp(horizontal), page.dp(top), page.dp(horizontal), page.dp(bottom))
            }
            val view = if (name == "chat_main_fg_1") ImageView(page.activity).apply {
                setImageDrawable(art)
                scaleType = ImageView.ScaleType.CENTER_CROP
            } else View(page.activity).apply { background = art }
            page.root.addView(view, minOf(index + 1, page.root.childCount), config)
        }
    }

    private fun hasVideo(background: Background?): Boolean =
        background is Background.Video || background is Background.Layers && background.layers.any(::hasVideo)

    private fun rawWall(key: String, backup: Background?): View? {
        val source = original ?: return null
        val image = source.image(key) ?: return null
        val blur = key.startsWith("chat_") && (lab.blur?.chat ?: (source.setting("blur_bg_chat") == "1"))
        val bitmap = if (blur) Bitmap.createScaledBitmap(image, maxOf(1, image.width / 8), maxOf(1, image.height / 8), true)
            .copy(Bitmap.Config.ARGB_8888, true).also { StackBlur().blurKmeer(it) } else image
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
