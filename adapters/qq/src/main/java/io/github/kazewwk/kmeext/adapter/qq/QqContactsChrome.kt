// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap

internal class QqContactsChrome(private val runtime: QqRuntime) {
    private enum class Entry(val caption: String, val art: String, val original: Set<String>) {
        FRIENDS("好友请求", "contacts.newFriend", setOf("新朋友", "好友请求", "new friends")),
        GROUPS("群通知", "contacts.groupNotice", setOf("群通知", "群通知按钮", "group notifications")),
    }

    private class Cards(context: Context) : LinearLayout(context), QqNavigationLayer

    private data class Binding(
        val native: ViewGroup, val cards: Cards, val theme: ThemeView,
        val replaced: Map<View, Int>,
    )

    private val bindings = WeakHashMap<Activity, Binding>()
    private class SwitchPart(view: View) {
        val params = view.layoutParams
        val originalHeight = params?.height
        val originalBackground = view.background
        val clear = ColorDrawable(Color.TRANSPARENT)
    }

    private val switches = WeakHashMap<Activity, Map<View, SwitchPart>>()
    private val switchColors = QqRowColors()
    private data class ActionPart(val view: View, val original: Drawable?, val plate: Drawable, val pigment: Int)
    private val actionParts = WeakHashMap<Activity, ActionPart>()

    fun apply(activity: Activity, signals: QqViewSignals, theme: ThemeView, styler: WindowStylers) {
        val header = signals.contactsHeader ?: return restore(activity)
        if (theme.dark && theme.model.layout["main"]?.kmeerModule == "ocha") {
            val refresh = header.parents().firstOrNull {
                it.isType("com.tencent.mobileqq.activity.contacts.pullrefresh.CommonRefreshLayout")
            }
            val toolbarRoot = (refresh?.parent ?: header.parent) as? View
            val action = toolbarRoot?.tree { it === (refresh ?: header) }?.firstOrNull { view ->
                view.isShown && (view.idName() == "ivTitleBtnRightImage" || view.label() == "添加好友")
            }
            if (action != null) styleDarkTeaAction(activity, action, theme, styler)
            else restoreAction(activity)
        } else restoreAction(activity)
        val bar = header.tree().firstOrNull { it.isType("com.tencent.biz.qui.quipagetabbar.QUIPageTabBar") }
        if (bar != null) styleSwitch(activity, bar, theme)

        val native = (signals.contactTopCard as? ViewGroup)
            ?: (signals.contactsPager?.parent as? ViewGroup)?.let { holder ->
                (0 until holder.childCount).map(holder::getChildAt).takeWhile { it !== signals.contactsPager }
                    .filterIsInstance<ViewGroup>().firstOrNull { view ->
                        view.tree().any { it.contactLabel() in Entry.FRIENDS.original }
                    }
            }
            ?: return restoreCards(activity)
        val parent = native.parent as? LinearLayout ?: return restoreCards(activity)
        if (parent.orientation != LinearLayout.VERTICAL || parent.indexOfChild(native) < 0) return restoreCards(activity)
        val existing = bindings[activity]
        if (existing?.native === native && existing.cards.parent === parent && existing.theme == theme) return
        restoreCards(activity)
        val actions = Entry.entries.associateWith { entry ->
            val target = nativeAction(native, entry)
            val route = activity.qqContactsRoute(entry == Entry.GROUPS)
            if (target == null && route == null) return
            target to route
        }
        val cards = Cards(activity).apply {
            tag = "kmeext-contacts-top-cards"
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), if (theme.model.layout["main"]?.kmeerModule == "ocha") dp(15) else 0, dp(15), dp(15))
        }
        val model = theme.model
        val style = model.components.contacts?.topCard
        val paper = model.color("surface") ?: ThemeColor(0xff2b2528.toInt())
        val artwork = (runtime.assets()?.snapshot?.light?.model?.components?.contacts?.topCard?.background
            ?: style?.background)?.forState(VisualState.NORMAL)
        for ((entry, pair) in actions) {
            val (target, route) = pair
            val card = LinearLayout(activity).apply {
                tag = "kmeext-contact-entry-" + entry.name.lowercase()
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                contentDescription = entry.caption
                setOnClickListener {
                    val action = target?.takeIf { it.isAttachedToWindow && it.isEnabled && it.hasOnClickListeners() }
                    if (action?.performClick() != true) route?.open(activity)
                }
            }
            cards.addView(card, LinearLayout.LayoutParams(-1, card.dp(70)))
            val tint = if (theme.dark && artwork is Background.Image) styler.qqTintedShape(card, artwork, paper.argb) else null
            val fill = if (theme.dark && artwork is Background.Image) Background.Color(paper) else style?.background
            card.background = tint ?: styler.drawable(card, fill)
            card.setPadding(card.dp(20), 0, card.dp(20), 0)
            card.addView(icon(card, theme, entry.art), LinearLayout.LayoutParams(card.dp(40), card.dp(40)))
            val caption = TextView(card.context).apply {
                text = entry.caption
                textSize = 16f
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            card.addView(caption, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = card.dp(5) })
            val pigment = if (theme.dark) qqSurfaceColor(Background.Color(paper), true)
                else runtime.qqTitleSurfaceColor(card, style?.background, false)
            val requested = if (theme.dark) 0xfff3f1f6.toInt() else 0xff666666.toInt()
            val comfortable = if (ColorContrast.ratio(ThemeColor(requested), ThemeColor(pigment)) >= 5.1) requested
                else if (theme.dark) Color.WHITE else 0xff555555.toInt()
            val color = style?.textColor ?: StateValue(ThemeColor(comfortable))
            caption.setTextColor(qqReadableStates(color, comfortable, pigment).stateColors(comfortable))
            val arrow = icon(card, theme, "contacts.arrow")
            val neutral = if (theme.dark) 0xffded7df.toInt() else 0xff67636a.toInt()
            arrow.setColorFilter(qqReadableColor(neutral, pigment))
            card.addView(arrow, LinearLayout.LayoutParams(card.dp(40), card.dp(40)))
        }
        parent.addView(cards, parent.indexOfChild(native), LinearLayout.LayoutParams(-1, -2))
        // Retain unrelated QQ header actions and the original callbacks for the two replaced entries.
        val replaced = actions.values.mapNotNull { it.first }.distinct().filter { it !== native }
            .associateWith { it.visibility }
        replaced.keys.forEach { it.visibility = View.GONE }
        bindings[activity] = Binding(native, cards, theme, replaced)
    }

    fun restore(activity: Activity) {
        restoreCards(activity)
        switches.remove(activity)?.forEach(::restoreSwitchPart)
        switchColors.restore(activity)
        restoreAction(activity)
    }

    private fun restoreCards(activity: Activity) {
        val binding = bindings.remove(activity) ?: return
        (binding.cards.parent as? ViewGroup)?.removeView(binding.cards)
        binding.replaced.forEach { (view, original) ->
            if (view.visibility == View.GONE) view.visibility = original
        }
    }

    private fun nativeAction(root: ViewGroup, entry: Entry): View? =
        root.tree().filter { it.contactLabel() in entry.original }.mapNotNull { hit ->
            hit.parents().takeWhile { it !== root }.firstOrNull { it.isEnabled && it.hasOnClickListeners() }
        }.distinct().singleOrNull()

    private fun icon(parent: View, theme: ThemeView, key: String) = ImageView(parent.context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val image = theme.model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image
        setImageDrawable(image?.src?.let { runtime.image(this, it) })
    }

    private fun styleSwitch(activity: Activity, bar: View, theme: ThemeView) {
        // Kmeer's list prunes tab entries and hides x99. QQ's full native switch
        // remains available here because some QQ builds do not offer a swipe switch.
        val container = (bar.parent as? View)?.takeIf { it.idName() == "x99" || it is android.widget.FrameLayout && it.childCount == 1 }
        val parts = listOfNotNull(bar, container).distinct()
        val known = switches[activity].orEmpty()
        for ((view, previous) in known) {
            if (view !in parts || view.layoutParams !== previous.params) restoreSwitchPart(view, previous)
        }
        switches[activity] = parts.associateWith { view ->
            val part = known[view]?.takeIf { view.layoutParams === it.params } ?: SwitchPart(view)
            if (view.background !== part.clear) view.background = part.clear
            val params = part.params
            val height = view.dp(48)
            if (params != null && params.height != height && (view === bar || params.height >= 0)) {
                params.height = height
                view.layoutParams = params
            }
            part
        }
        val surface = qqSurfaceColor(null, theme.dark)
        val active = ThemeColor(if (theme.dark) 0xffffe4eb.toInt() else 0xff2c0b17.toInt())
        val normal = if (theme.dark) Color.WHITE else 0xff101014.toInt()
        val ink = qqReadableStates(StateValue(ThemeColor(normal), selected = active), normal, surface)
            .stateColors(normal)
        bar.tree().filterIsInstance<TextView>().forEach { label ->
            switchColors.override(label, -1, label.textColors, ink)
        }
    }

    private fun styleDarkTeaAction(activity: Activity, action: View, theme: ThemeView, styler: WindowStylers) {
        // The Tea foreground illustration places a pale disc behind this native control.
        val surface = theme.model.color("surface")?.argb ?: 0xff302623.toInt()
        val pigment = (surface and 0xffffff) or 0xe0000000.toInt()
        val current = actionParts[activity]
        val part = if (current?.view === action && current.pigment == pigment) current else {
            restoreAction(activity)
            ActionPart(action, action.background, ActionPlate(pigment), pigment).also { actionParts[activity] = it }
        }
        if (action.background !== part.plate) action.background = part.plate
        styler.chromeForeground(action, 0xfff3f1f6.toInt())
    }

    private fun restoreAction(activity: Activity) {
        val part = actionParts.remove(activity) ?: return
        if (part.view.background === part.plate) part.view.background = part.original
    }

    private class ActionPlate(pigment: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pigment }

        override fun draw(canvas: Canvas) {
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(),
                minOf(bounds.width(), bounds.height()) * .42f, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Translucent title action surface")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun restoreSwitchPart(view: View, part: SwitchPart) {
        if (view.background === part.clear) view.background = part.originalBackground
        val params = part.params
        if (params != null && view.layoutParams === params && params.height == view.dp(48) && part.originalHeight != null) {
            params.height = part.originalHeight
            view.layoutParams = params
        }
    }


}

private fun View.contactLabel(): String =
    label().ifEmpty { (QqReflect.call(this, "getText") as? CharSequence)?.toString()?.trim().orEmpty() }
