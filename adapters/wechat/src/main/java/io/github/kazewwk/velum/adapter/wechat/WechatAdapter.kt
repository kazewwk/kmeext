package io.github.kazewwk.velum.adapter.wechat

import android.app.Activity
import android.app.Application
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.engine.EngineContext
import io.github.kazewwk.velum.engine.Feature
import io.github.kazewwk.velum.engine.FeatureGate
import io.github.kazewwk.velum.engine.FinderResults
import io.github.kazewwk.velum.engine.HostAdapter
import io.github.kazewwk.velum.engine.IconTarget
import io.github.kazewwk.velum.engine.PageBindings
import io.github.kazewwk.velum.engine.WindowStylers
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.SurfaceStyle
import java.util.Collections
import java.util.WeakHashMap

class WechatAdapter : HostAdapter {
    override val packageName = WECHAT
    override fun wantsProcess(processName: String) = processName == packageName
    override fun hostClassLoader(app: Application): ClassLoader = app.baseContext.classLoader
    override fun patchFingerprint(app: Application) = WechatFingerprint.fromHost(app, hostClassLoader(app))
    override val finders get() = WechatFinders.specs
    override val finderSetVersion get() = WechatFinders.VERSION
    override val pages get() = WechatRules.pages
    override val transparency get() = WechatRules.transparency
    override val colors get() = WechatColors.spec

    private val images = Collections.synchronizedMap(WeakHashMap<View, String>())
    private val views = WechatViews(::sourceName)
    private var host: WechatHooks? = null

    override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
        host = WechatHooks(ctx, found, views, images).also { it.install() }
    }

    override fun sourceName(view: View) = images[view]

    override fun pageBindings(activity: Activity, page: String): PageBindings {
        val root = activity.window.decorView
        val title = views.title(root)
        val bar = views.tabs(root)?.takeIf { page in WechatRules.tabPages }
        val footer = if (page == "chat") views.footer(root) else null
        val icons = title?.let { views.titleIcons(it, page) }.orEmpty() +
            bar?.let(views::tabItems).orEmpty().map { (key, view, _) -> IconTarget(key, view) } +
            footer?.let(views::inputIcons).orEmpty()
        val list = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
            it.isShownWithin(root) && when (page) {
                "main" -> it.isHostType(CONVERSATIONS)
                "chat" -> it.isHostType("$WECHAT.ui.chatting.view.MMChattingListView")
                "contacts", "settings" -> it is android.widget.ListView || it.isHostType("androidx.recyclerview.widget.RecyclerView")
                else -> false
            }
        }
        return PageBindings(icons, listContainer = list, headerContainer = title as? ViewGroup, chatInput = footer?.let(views::edit))
    }

    override fun stylePage(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        val root = activity.window.decorView
        if (features.allows(Feature.BAR)) {
            views.title(root)?.let { title ->
                stylers.bars.title(title)
                val labels = title.tree().filterIsInstance<TextView>().filter { it.isShownWithin(title) }.toList()
                stylers.bars.titleItems(labels, title.tree().filterIsInstance<ImageView>().toList())
                if (page == "chat") stylers.components.chatTitle(labels.firstOrNull(), labels.getOrNull(1), labels.getOrNull(2), restore = false)
            }
            if (page in WechatRules.tabPages) views.tabs(root)?.let { bar ->
                stylers.bars.tab(bar)
                val items = views.tabItems(bar)
                val labels = items.mapNotNull { it.third }.toSet()
                stylers.bars.tabItems(labels.toList(), items.map { it.second })
                if (features.allows(Feature.COMPONENTS)) bar.tree().filterIsInstance<TextView>()
                    .filter { it !in labels && it.isShownWithin(bar) && it.text.any(Char::isDigit) }
                    .forEach { stylers.components.badge(it, muted = false) }
            }
            if (page == "chat") views.footer(root)?.let { footer ->
                val edit = views.edit(footer)
                stylers.bars.input(footer, edit, views.send(footer))
                stylers.bars.inputIcons(views.inputIcons(footer).map(IconTarget::view))
                if (edit != null) stylers.components.inputField(edit, restore = false)
            }
        }
        host?.styleVisible(activity, page, stylers, features)
    }

    override fun surface(activity: Activity, page: String, theme: ThemeView, conversation: String?): SurfaceStyle {
        val style = super.surface(activity, page, theme, conversation)
        if (page != "chat") return style
        if (hasCustomChatBackground(activity, host?.chatImage(activity))) return style.copy(background = Background.None, transparent = false, special = emptyList())
        // Only a chat slot or a per-conversation override may provide the chat wallpaper.
        val perChat = if (style.perConversation == true) theme.model.perConversation[conversation]?.background else null
        return style.copy(background = perChat ?: theme.model.surfaces["chat"]?.background)
    }
}

internal fun hasCustomChatBackground(activity: Activity, located: ImageView? = null): Boolean {
    val candidates = sequenceOf(located).filterNotNull() +
        activity.window.decorView.tree().filterIsInstance<ImageView>().filter { it.isHostType(CHAT_IMAGE_BG) }
    return candidates.any { view ->
        view.drawable?.let { it !is ColorDrawable } == true || view.background?.let { it !is ColorDrawable } == true
    }
}
