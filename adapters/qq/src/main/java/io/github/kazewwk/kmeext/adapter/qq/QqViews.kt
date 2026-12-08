package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TabHost
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.CompoundIcon
import io.github.kazewwk.kmeext.engine.IconTarget
import io.github.kazewwk.kmeext.engine.OverlayLayer
import io.github.kazewwk.kmeext.engine.PageBindings
import io.github.kazewwk.kmeext.engine.ScrollSource
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

internal object QqReflect {
    private val methods = ConcurrentHashMap<Pair<Class<*>, String>, List<Method>>()
    private val fields = ConcurrentHashMap<Pair<Class<*>, String>, List<Field>>()

    fun methods(type: Class<*>, name: String): List<Method> = methods.getOrPut(type to name) {
        generateSequence(type) { it.superclass }.flatMap { it.declaredMethods.asSequence() }
            .filter { it.name == name }.onEach { it.isAccessible = true }.toList()
    }

    fun call(instance: Any?, name: String, vararg args: Any?): Any? {
        instance ?: return null
        return runCatching {
            methods(instance.javaClass, name).firstOrNull { method ->
                method.parameterCount == args.size && method.parameterTypes.zip(args).all { (type, value) ->
                    value == null && !type.isPrimitive || value != null && (type.isInstance(value) ||
                        type == Int::class.javaPrimitiveType && value is Int ||
                        type == Float::class.javaPrimitiveType && value is Float ||
                        type == Boolean::class.javaPrimitiveType && value is Boolean)
                }
            }?.invoke(instance, *args)
        }.getOrNull()
    }

    fun field(instance: Any?, name: String): Field? {
        instance ?: return null
        return fields.getOrPut(instance.javaClass to name) {
            generateSequence(instance.javaClass) { it.superclass }
                .mapNotNull { runCatching { it.getDeclaredField(name).apply { isAccessible = true } }.getOrNull() }
                .take(1).toList()
        }.firstOrNull()
    }

    fun read(instance: Any?, name: String): Any? = runCatching { field(instance, name)?.get(instance) }.getOrNull()

    fun load(loader: ClassLoader, name: String): Class<*>? = runCatching { Class.forName(name, false, loader) }.getOrNull()

    fun static(loader: ClassLoader, owner: String, name: String): Any? =
        runCatching { load(loader, owner)?.getMethod(name)?.invoke(null) }.getOrNull()
}

internal fun Context.activity(): Activity? =
    generateSequence(this) { current -> (current as? ContextWrapper)?.baseContext?.takeUnless { it === current } }
        .filterIsInstance<Activity>().firstOrNull()

internal fun View.isType(name: String): Boolean =
    generateSequence(javaClass as Class<*>) { it.superclass }.any { it.name == name }

internal fun View.idName(): String? = if (id == View.NO_ID || id == 0) null
    else runCatching { resources.getResourceEntryName(id) }.getOrNull()

internal fun View.parents(): Sequence<View> = generateSequence(this) { it.parent as? View }
internal fun View.hasParent(type: String) = parents().any { it.isType(type) }

internal fun View.tree(skip: (View) -> Boolean = { false }): Sequence<View> = sequence {
    val pending = ArrayDeque<View>()
    pending.add(this@tree)
    while (pending.isNotEmpty()) {
        val view = pending.removeLast()
        if (view is OverlayLayer || view is QqNavigationLayer) continue
        yield(view)
        if (view is ViewGroup && !skip(view)) for (i in view.childCount - 1 downTo 0) pending.add(view.getChildAt(i))
    }
}

internal fun View.visibleOnScreen() = visibleBounds() != null

private fun View.visibleBounds(): Rect? =
    if (isShown && width > 0 && height > 0) Rect().takeIf(::getGlobalVisibleRect) else null

private const val RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"

private fun View.isChatList() = isType(QqPages.CHAT_LIST) || isType(RECYCLER_VIEW)

internal fun View.label(): String = contentDescription?.toString()?.trim()?.takeIf(String::isNotEmpty)
    ?: (this as? TextView)?.text?.toString()?.trim().orEmpty()

internal fun View.icon(key: String, slot: CompoundIcon? = null): IconTarget? {
    if (this is ImageView) return IconTarget(key, this)
    if (this is TextView) {
        val compound = slot ?: compoundDrawablesRelative.indexOfFirst { it != null }
            .takeIf { it >= 0 }?.let { CompoundIcon.entries[it] }
        return compound?.let { IconTarget(key, this, it) }
    }
    return null
}

internal class QqViewSignals(activity: Activity) {
    val content = activity.window.decorView.findViewById<ViewGroup>(android.R.id.content)
    val views = content?.tree { it.isType(QqFinders.SWIPE) ||
        it.javaClass.name.endsWith(".GuildBlockContainer") || it.javaClass.name.endsWith(".AppShortcutBarScrollView")
    }?.toList().orEmpty()

    private fun type(name: String) = views.firstOrNull { it.isType(name) }
    val drawer = views.firstOrNull {
        (it.isType(QqPages.DRAWER) || it.isType(QqPages.DRAWER_LEGACY)) && it.visibleOnScreen()
    } as? ViewGroup
    val tab = (views.firstOrNull { it.isType(QqPages.TAB_LAYOUT) && it.isShown } ?: type(QqPages.TAB_LAYOUT) ?: type(QqPages.TAB_HOST)) as? ViewGroup
    val send = views.firstOrNull { it.isType("${QqFinders.AIO}.input.AIOInputSendBtn") && it.isShown }
    val edit = views.firstOrNull { it is EditText && it.isType(QqPages.CHAT_EDIT) && it.isShown } as? EditText
    val chatRoot = views.firstOrNull { it.javaClass.name.startsWith(QqPages.CHAT_ROOT) && it.isShown } as? ViewGroup
    val chatTitle = type(QqPages.CHAT_TITLE) as? ViewGroup
    val homeList = type(QqPages.HOME_LIST) as? ViewGroup
    val homeSearch = views.firstOrNull { it.isType(QqFinders.SEARCH_BAR) && it.isShown } as? ViewGroup
    val homeTitle = type(QqPages.TOP_TITLE) as? ViewGroup
    val homeAvatar = homeTitle?.tree()?.firstOrNull { it.idName() == "conversation_head" || it.isQqAvatarImage() }
    private val homeRoot by lazy {
        (type("${QqFinders.MOBILE}.activity.recent.cur.DragFrameLayout")
            ?: type(QqPages.TAB_FRAME) ?: type(QqPages.TAB_HOST)) as? ViewGroup
    }
    val drawerList = drawer?.tree()?.firstOrNull {
        it is ScrollView || it.isType(RECYCLER_VIEW)
    } as? ViewGroup
    val drawerHeader = drawer?.tree()?.firstOrNull { it.isType(QqPages.DRAWER_STATUS) }?.parent as? ViewGroup
    private val listBackdrop = type(QqFinders.LIST_BG)
    val twoLevel = type(QqFinders.TWO_LEVEL_HEADER) as? ViewGroup
    val hongBaoRefresh = homeList?.parents()?.firstOrNull { it.isType(QqPages.HONG_BAO_REFRESH) } as? ViewGroup
    val refreshHeaders by lazy {
        (hongBaoRefresh ?: twoLevel)?.tree { it === homeList || it.isType(QqPages.HOME_LIST) }?.filter {
            it.isType(QqPages.PULL_REFRESH_HEADER) || it.isType(QqPages.ANIM_REFRESH_HEADER)
        }?.toList().orEmpty()
    }
    val loginRoot = type(QqPages.LOGIN_ROOT) as? ViewGroup
    val loginButton = views.firstOrNull {
        it.isShown && (it.isType(QqPages.LOGIN_ANIM_BUTTON) ||
            (it is TextView && it !is EditText && it.label() in setOf("登录", "登 录", "Log in", "Login")) ||
            it.idName() in setOf("login", "login_btn", "login_button"))
    }
    val loginLogo = views.filterIsInstance<ImageView>().firstOrNull {
        it.isShown && (it.idName() in setOf("login_logo", "qq_logo", "login_qq_logo") ||
            it.label() in setOf("QQ", "QQ标志") ||
            it.parents().drop(3).firstOrNull()?.isType(QqPages.LOGIN_ROOT) == true)
    }
    val loginFields = views.filter {
        it.isShown && (it.isType(QqPages.LOGIN_ACCOUNT_FIELD) || it.isType(QqPages.LOGIN_PASSWORD_FIELD))
    }
    val twoLevelOpen: Boolean
        get() {
            val root = content ?: return false
            val area = twoLevel?.visibleBounds() ?: return false
            return area.height() > root.height / 4
        }
    val activeSplash = views.filterIsInstance<ViewGroup>().firstOrNull {
        it.isType(QqFinders.SPLASH_WIDGET) && it.visibleOnScreen() &&
            it.parents().all { parent -> parent.alpha > 0f }
    }
    val contactsPager = type(QqFinders.CONTACTS_PAGER) as? ViewGroup
    val contactsHeader = contactsPager?.parents()?.firstOrNull {
        it.isType("${QqFinders.MOBILE}.activity.contacts.base.HeaderScrollView")
    } as? ViewGroup
    val contactTopCard = contactsHeader?.tree()?.firstOrNull { it.idName() == "b7z" }
    private val contactsRefresh = contactsHeader?.parents()?.firstOrNull {
        it.isType("${QqFinders.MOBILE}.activity.contacts.pullrefresh.CommonRefreshLayout")
    }
    // The full-page image is a sibling of the branch containing the refresh layout.
    val contactBackdrops = contactsRefresh?.parents()?.drop(2)?.firstOrNull()?.tree()
        ?.filterIsInstance<ImageView>()?.filter { it.idName() in setOf("p40", "b8b", "b8c") }?.toList().orEmpty()
    val contactsList = contactsPager?.tree()?.firstOrNull {
        it.visibleOnScreen() && (it.isType(RECYCLER_VIEW) || it is android.widget.AbsListView)
    } as? ViewGroup
    val secondaryList = views.filterIsInstance<ViewGroup>().firstOrNull {
        it.isType(RECYCLER_VIEW) && it.visibleOnScreen()
    }
    val notificationList = views.filterIsInstance<ViewGroup>().firstOrNull(View::isQqNotificationList)
    private val notificationBackdrop = (notificationList?.parent as? ViewGroup)?.let { root ->
        (0 until root.childCount).map(root::getChildAt).firstOrNull {
            it !== notificationList && (it.idName() in setOf("gm7", "nfa") || it.isType(QqFinders.BLUR))
        }
    }
    val notificationContainer = (notificationBackdrop?.parent as? ViewGroup) ?: notificationList
    val inputIcons = views.firstOrNull {
        (it.isType(QqPages.INPUT_ICONS) || it.isType("${QqFinders.MOBILE}.activity.aio.panel.PanelIconLinearLayout")) && it.isShown
    } as? ViewGroup
    val panel = type(QqPages.MORE_PANEL) as? ViewGroup
    private val chatContainer = chatRoot ?: content
    private val messageLists by lazy { chatContainer?.let(::chatMessageLists).orEmpty() }
    val chatList by lazy {
        val visible = messageLists.filter(View::visibleOnScreen)
        val list = visible.firstOrNull { it.isType(QqPages.CHAT_LIST) } ?: visible.firstOrNull()
        (list?.messageViewport() ?: list) as? ViewGroup
    }
    val inputBar by lazy { chatInputBar(chatContainer, edit, inputIcons, messageLists, send) }
    val blurWrappers by lazy { views.filter { it.isType(QqFinders.BLUR) } }
    val secondaryNav = type(QqPages.SECONDARY_NAV)
    val isGroupAssistant = secondaryNav?.tree()?.any { it.label().contains("群助手设置") } == true

    fun pageAvatars(page: String): List<View> = when (page) {
        "main" -> listOfNotNull(homeAvatar)
        "chat" -> chatTitle?.tree()?.filterIsInstance<ImageView>()?.filter(View::isQqAvatarImage)?.toList().orEmpty()
        "drawer" -> drawer?.tree()?.filterIsInstance<ImageView>()?.filter(View::isQqAvatarImage)?.take(1)?.toList().orEmpty()
        else -> emptyList()
    }

    val channelRoot = views.firstOrNull {
        it.javaClass.name.endsWith(".GuildMainFrameLayout") && it.visibleOnScreen()
    }

    fun tabKey(fragment: String?): String? {
        val tag = (tab as? TabHost)?.currentTabTag ?: QqReflect.call(tab, "getCurrentTabTag") as? String
        return if (channelRoot != null) "channel" else QqPages.tab(tag, fragment) ?: tab?.tree()?.filter { it.isSelected }?.firstNotNullOfOrNull {
            QqPages.tab(it.label()) ?: (it as? ViewGroup)?.tree()?.firstNotNullOfOrNull { child -> QqPages.tab(child.label()) }
        }
    }

    fun bindings(
        page: String,
        configuredIcons: Set<String> = emptySet(),
        homeArtwork: Boolean = false,
        homeTitleArea: View? = null,
        kmeerModule: String? = null,
    ): PageBindings {
        val list = when (page) {
            "main" -> homeList
            "chat" -> chatList
            "drawer" -> drawerList
            "contacts" -> contactsList ?: contactsPager
            "settings", "secondary" -> views.firstOrNull {
                it.isShown && (it is android.widget.AbsListView || it.isType("androidx.recyclerview.widget.RecyclerView"))
            } as? ViewGroup
            else -> null
        }
        val root = when (page) {
            "main" -> if (homeArtwork) {
                sharedHomeBackground(homeRoot, content, listOfNotNull(homeList, homeTitleArea ?: homeTitle, twoLevel))
            } else homeRoot
            "contacts", "discover", "channel" -> homeRoot
            "chat" -> chatRoot?.parent as? ViewGroup ?: chatRoot
            "drawer" -> drawer
            "splash" -> activeSplash
            "login" -> loginRoot
            else -> null
        }
        return PageBindings(
            icons = QqIcons.page(this, page, configuredIcons, kmeerModule),
            listContainer = list,
            headerContainer = when (page) {
                "main" -> homeTitleArea as? ViewGroup ?: homeTitle
                "chat" -> chatTitle
                "drawer" -> drawerHeader
                else -> null
            },
            scroll = list?.let { QqScrollSource(it, canStartAtBottom = page == "chat") },
            chatInput = edit.takeIf { page == "chat" },
            showOnlyCurrentWallpaper = true,
            showDecoration = if (page == "chat" && kmeerModule in setOf("amai", "rrine")) ::qqChatDecorationVisible else null,
            backgroundContainer = root?.takeIf { it.isAttachedToWindow },
            transparentViews = when (page) {
                "main" -> listOfNotNull(hongBaoRefresh) + refreshHeaders + if (homeArtwork) {
                    (listOfNotNull(listBackdrop) + listOfNotNull(homeTitle, homeTitleArea, homeList)
                        .flatMap { it.parents().takeWhile { parent -> parent !== root }.toList() } +
                        twoLevelBackgrounds(twoLevel)).distinct()
                } else twoLevelBackgrounds(twoLevel)
                "channel" -> if (kmeerModule != null) channelBackdropViews(channelRoot) else listOfNotNull(channelRoot)
                "chat" -> (listOfNotNull(chatRoot, notificationList, notificationBackdrop) +
                    chatList?.parents()?.takeWhile { it !== (root ?: content) }?.filterIsInstance<ViewGroup>().orEmpty() +
                    listOfNotNull(chatList)).distinct()
                "contacts" -> listOfNotNull(contactsHeader, contactsPager) + contactBackdrops
                "secondary" -> (listOfNotNull(secondaryList, secondaryNav) +
                    secondaryList?.parents()?.takeWhile { it !== content }?.drop(1).orEmpty()).distinct()
                "login" -> listOfNotNull(loginRoot)
                "drawer" -> drawer?.tree()?.filter { it is android.widget.FrameLayout && it !== drawer &&
                    it.layoutParams?.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                    it.layoutParams?.height == ViewGroup.LayoutParams.MATCH_PARENT }?.take(2)?.toList().orEmpty()
                else -> emptyList()
            },
        )
    }
}

// Bundle assets are content-addressed. Recognize ChatFG's unbounded NinePatch at its
// recorded 66dp top inset, which covers QQ's messages when used as a front sprite.
private fun qqChatDecorationVisible(decoration: io.github.kazewwk.kmeext.theme.model.Decoration): Boolean =
    decoration.layer != io.github.kazewwk.kmeext.theme.model.ParticleLayer.FRONT ||
        decoration.scale != io.github.kazewwk.kmeext.theme.model.ScaleMode.STRETCH ||
        decoration.height != null || decoration.inset?.top != 66f ||
        decoration.src.normal?.paths.orEmpty().none { it.endsWith(".9.png", true) }

private fun chatMessageLists(root: ViewGroup): List<View> =
    root.tree { it.isChatList() || it.isQqNotificationList() || it.isType(QqPages.MORE_PANEL) }
        .filter(View::isChatList).toList()

internal fun View.isQqNotificationList() =
    isType(QqPages.NOTIFICATION_LIST) || isType(QqPages.NOTIFICATION_LIST_LEGACY)

private fun View.messageViewport(): View =
    if (isType(QqPages.CHAT_LIST)) {
        tree().firstOrNull { it.isType(RECYCLER_VIEW) && it.visibleOnScreen() } ?: this
    } else this

internal fun chatInputBar(
    root: ViewGroup?,
    edit: EditText?,
    icons: ViewGroup?,
    messageLists: List<View> = root?.let(::chatMessageLists).orEmpty(),
    send: View? = null,
): View? {
    if (root == null || root.height == 0 || edit == null) return null
    val editor = edit.visibleBounds() ?: return null
    val viewport = messageLists.mapNotNull { it.messageViewport().visibleBounds() }
    if (viewport.isEmpty()) return null
    val rootBounds = root.visibleBounds() ?: return null
    val shortcutAncestors = icons?.parents()?.drop(1)?.toSet().orEmpty()
    val sendAncestors = send?.takeIf(View::visibleOnScreen)?.parents()?.drop(1)?.toSet().orEmpty()

    val candidates = edit.parents().drop(1).takeWhile { it !== root }.filterIsInstance<ViewGroup>()
        .mapNotNull { candidate ->
            val bounds = candidate.visibleBounds() ?: return@mapNotNull null
            if (candidate.height * 100L > root.height * 35L ||
                bounds.width() * 4 < rootBounds.width() * 3 ||
                candidate.tree().any(View::isChatList)) return@mapNotNull null
            candidate to bounds
        }.toList()
    if (edit.parents().none { it === root }) return null
    // Keep the common wrapper when QQ actually provides one and it is below the list.
    candidates.firstOrNull { (candidate, bounds) ->
        candidate in shortcutAncestors && viewport.none { Rect.intersects(bounds, it) }
    }?.let { return it.first }
    // In 17090 the 60×36dp Send button and editor share the input row. The shortcut
    // strip can be a sibling and the message viewport can extend under both.
    return candidates.firstOrNull { (candidate, bounds) ->
        candidate in sendAncestors && bounds.top >= rootBounds.centerY() &&
            bounds.contains(editor) && viewport.all { it.top < bounds.top }
    }?.first
}

internal fun ThemeModel.hasHomeArtwork(home: io.github.kazewwk.kmeext.theme.model.SurfaceStyle = surface("main")): Boolean {
    fun Background.containsArtwork(): Boolean = when (this) {
        is Background.Image, is Background.Animated, is Background.Video, is Background.Slideshow -> true
        is Background.Layers -> layers.any { it.containsArtwork() }
        else -> false
    }
    val background = home.background ?: return false
    return home.transparent == true && background != Background.None &&
        (background.containsArtwork() || decorations["main"].orEmpty().isNotEmpty())
}

private fun sharedHomeBackground(home: ViewGroup?, content: ViewGroup?, foreground: List<View>): ViewGroup? {
    if (home == null) return content
    val branches = foreground.map { it.parents().drop(1).toSet() }
    return home.parents().takeWhile { it !== content }.filterIsInstance<ViewGroup>()
        .firstOrNull { parent -> branches.all { parent in it } } ?: content
}

/** dt5's full-height rail and content frame are behind the channel controls. */
private fun channelBackdropViews(root: View?): List<View> {
    root ?: return emptyList()
    return root.tree().filter { view ->
        if (view === root) return@filter true
        if (view.javaClass.simpleName in setOf("GuildDragFrameLayout", "GuildRoundRectLayout")) return@filter true
        view is ViewGroup && !view.isClickable && view.layoutParams?.height == ViewGroup.LayoutParams.MATCH_PARENT &&
            view.parents().drop(1).take(2).any { it === root }
    }.toList()
}

private fun twoLevelBackgrounds(panel: ViewGroup?): List<View> {
    panel ?: return emptyList()
    // QQ has used nested full-size refresh and mini-app surfaces. Keep the cards and controls.
    fun backdrop(child: View): Boolean {
        val params = child.layoutParams
        return child.isType(QqPages.PULL_REFRESH_HEADER) || child.isType(QqPages.ANIM_REFRESH_HEADER) ||
            params?.width == ViewGroup.LayoutParams.MATCH_PARENT &&
            params.height == ViewGroup.LayoutParams.MATCH_PARENT
    }
    return panel.tree { it !== panel && !backdrop(it) }.filter { it === panel || backdrop(it) }.toList()
}


internal fun View.isQqAvatarImage(): Boolean =
    this is ImageView && (isType("${QqFinders.MOBILE}.proavatar.QQProAvatarView") ||
        javaClass.simpleName.endsWith("AvatarImageView") || idName() in setOf("conversation_head", "avatar"))
