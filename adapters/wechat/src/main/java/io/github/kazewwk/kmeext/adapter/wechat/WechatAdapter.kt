package io.github.kazewwk.kmeext.adapter.wechat

import android.app.Activity
import android.app.Application
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.FeatureGate
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.engine.IconTarget
import io.github.kazewwk.kmeext.engine.PageAvatarSource
import io.github.kazewwk.kmeext.engine.PageBindings
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.MaterialType
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.Collections
import java.util.WeakHashMap

class WechatAdapter : HostAdapter, PageAvatarSource {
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
    private data class ScrollBinding(val page: String, val conversation: String?, val source: WechatScrollSource)
    private val scrollSources = WeakHashMap<ViewGroup, ScrollBinding>()

    override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
        host = WechatHooks(ctx, found, views, images).also { it.install() }
    }

    override fun sourceName(view: View) = images[view]

    override fun pageBindings(activity: Activity, page: String): PageBindings {
        val root = activity.window.decorView
        val title = views.title(root, page)
        val footer = if (page == "chat") views.footer(root) else null
        val list = views.pageList(root, page)
        val scrolling = list?.let(views::scrollingList)
        val conversation = if (page == "chat") host?.conversation(activity) else null
        val scroll = scrolling?.let { view ->
            val existing = scrollSources[view]
            if (existing?.page == page && existing.conversation == conversation) existing.source
            else WechatScrollSource(view).also { scrollSources[view] = ScrollBinding(page, conversation, it) }
        }
        return PageBindings(
            listContainer = scrolling ?: list, headerContainer = title as? ViewGroup,
            scroll = scroll,
            chatInput = footer?.let(views::edit),
            transparentViews = views.backdropContainers(root, page, list),
            // The home tabs' bar floats over the end of the conversation list; on the device (8.0.80) rows showed through it.
            bottomBar = if (page in WechatRules.tabPages) views.tabs(root) else null,
        )
    }

    override fun pageAvatars(activity: Activity, page: String): List<View> =
        views.title(activity.window.decorView, page)?.let(views::avatars).orEmpty()

    override fun stylePage(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        val root = activity.window.decorView
        if (features.allows(Feature.BAR)) {
            val nativeTitle = views.title(root, page)
            nativeTitle?.let { title ->
                val backing = stylers.wechatTitleBacking(title)
                if (backing != null) views.titleContainers(title).forEach { stylers.background(it, Background.None) }
                val chatTheme = host?.theme(activity).takeIf { page == "chat" }
                if (chatTheme != null) {
                    val tint = ThemeColor(WechatPullDownPalette.from(chatTheme).surface)
                    val fill = chatTheme.model.components.titleBar?.background?.forState(VisualState.NORMAL)
                    val protectedSurface = if (fill is Background.MaterialFill && fill.material.type != MaterialType.NONE) {
                        fill.copy(material = fill.material.copy(tint = fill.material.tint.copy(normal = tint)))
                    } else Background.Color(tint)
                    stylers.bars.titleInNativeLayout(title, backing, protectedSurface)
                } else {
                    stylers.bars.titleInNativeLayout(title, backing)
                    val labels = title.tree().filterIsInstance<TextView>().filter { it.isShownWithin(title) }.toList()
                    stylers.bars.titleItems(labels, title.tree().filterIsInstance<ImageView>().toList())
                }
            }
            if (page == "profile" && nativeTitle == null) {
                host?.theme(activity)?.let { profileTheme ->
                    stylers.wechatTitleBacking(root, statusOnly = true)?.let { status ->
                        val tint = WechatPullDownPalette.from(profileTheme).surface
                        val opaque = androidx.core.graphics.ColorUtils.setAlphaComponent(tint, if (profileTheme.dark) 220 else 199)
                        stylers.background(status, Background.Color(ThemeColor(opaque)))
                    }
                }
            }
            if (page == "chat") views.footer(root)?.let { footer ->
                val edit = views.edit(footer)
                val fieldSurface = host?.theme(activity)?.takeIf { it.dark && it.model.usesKmeerWechatLayout() }
                    ?.model?.color("surface")?.let { Background.Color(it) }
                stylers.bars.input(footer, edit, views.send(footer), fieldSurface = fieldSurface)
                val icons = views.inputIcons(footer).map(IconTarget::view)
                if (stylers.hasScene) icons.filterIsInstance<ImageView>().forEach { icon ->
                    val nativeTint = icon.imageTintList
                    stylers.onVisualRestore(icon, "tint") { (it as ImageView).imageTintList = nativeTint }
                }
                stylers.bars.inputIcons(icons)
                if (edit != null) stylers.components.inputField(edit, restore = false,
                    colorFromBackdrop = stylers.hasScene, keepSurface = fieldSurface != null)
            }
        }
        host?.styleAfterLayout(activity, page, stylers, features)
    }

    override fun surface(activity: Activity, page: String, theme: ThemeView, conversation: String?): SurfaceStyle {
        val style = super.surface(activity, page, theme, conversation)
        val background = when (page) {
            "chat" -> {
                if (hasCustomChatBackground(activity, host?.chatImage(activity))) {
                    host?.renderDiagnostic("chat wallpaper", "retaining a native wallpaper image")
                    return style.nativeWechatChat()
                }
                val perChat = if (style.perConversation == true) theme.model.perConversation[conversation]?.background else null
                perChat ?: theme.model.surfaces["chat"]?.background
            }
            "contacts", "discover", "profile" -> theme.model.surfaces[page]?.background
                ?: theme.model.surfaces["main"]?.background.takeIf { theme.model.usesKmeerWechatLayout() }
                ?: style.background ?: theme.model.color("surface")?.let { Background.Color(it) }
                ?: theme.model.surface("main").background
            else -> style.background
        }
        // Converted themes can specify a wallpaper without an explicit transparency flag.
        // The identified WeChat containers are the surfaces the wallpaper replaces.
        val lab = host?.labOverrides() ?: KmeerLab()
        val resolved = if (page == "chat" && theme.dark) style.withKmeerWechatDarkEgg(host?.lightTheme()) else style
        val configured = lab.applyWechatSurface(page, theme, resolved.copy(background = background))
        val showsWallpaper = configured.background != null && configured.background != Background.None
        val transparent = configured.transparent ?: (showsWallpaper && (page == "chat" || page in WechatRules.tabPages))
        return configured.copy(transparent = transparent)
    }
}

internal fun hasCustomChatBackground(activity: Activity, located: ImageView? = null): Boolean {
    val candidates = sequenceOf(located).filterNotNull() +
        activity.window.decorView.tree().filterIsInstance<ImageView>().filter { it.isHostType(CHAT_IMAGE_BG) }
    return candidates.any { view ->
        view.isShownWithin(activity.window.decorView) &&
            (view.drawable?.let { it !is ColorDrawable } == true ||
                view.background?.let { it !is ColorDrawable } == true)
    }
}
