package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import io.github.kazewwk.kmeext.adapter.qq.messages.QqAntiRevoke
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.FeatureGate
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.FinderSpec
import io.github.kazewwk.kmeext.engine.FinderType
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.engine.HostMode
import io.github.kazewwk.kmeext.engine.PageAvatarSource
import io.github.kazewwk.kmeext.engine.PageBindings
import io.github.kazewwk.kmeext.engine.TransparencyPolicy
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import java.io.File
import java.lang.reflect.Executable
import java.util.WeakHashMap

class QqAdapter : HostAdapter, PageAvatarSource {
    override val packageName = QqFinders.PACKAGE
    override val pages = QqPages.rules
    override val transparency = QqPages.transparency
    override val colors get() = QqColors.spec
    override val finderSetVersion = QqFinders.VERSION
    override val finders = QqFinders.queries.map { query ->
        val kind = when {
            query.constructor -> FinderType.CONSTRUCTOR
            query.field -> FinderType.FIELD
            else -> FinderType.METHOD
        }
        FinderSpec(query.key, kind, query.allowFailure, query.title) { query.candidates(this) }
    }
    private var runtime: QqRuntime? = null

    @Suppress("DEPRECATION")
    override fun patchFingerprint(app: Application): String {
        val info = app.packageManager.getPackageInfo(packageName, 0)
        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return QqFingerprint.calculate(version, File(app.applicationInfo.sourceDir), File(app.applicationInfo.dataDir))
    }

    override fun usesNativePage(page: String, theme: ThemeView): Boolean =
        page == "channel" && theme.model.layout["main"]?.kmeerModule != null

    override fun surface(activity: Activity, page: String, theme: ThemeView, conversation: String?): SurfaceStyle {
        if (usesNativePage(page, theme)) return SurfaceStyle()
        val forward = page == "secondary" && activity.javaClass.name == QqPages.FORWARD_HISTORY
        val qzsPage = page == "secondary" && (forward ||
            (runtime?.isGroupAssistant(activity) ?: QqViewSignals(activity).isGroupAssistant))
        val kmeer = theme.model.layout["main"]?.kmeerModule != null
        return theme.qqDefaultTransparency(page, when (page) {
            "contacts" -> theme.qqContactsSurface()
            "drawer" -> theme.qqKmeerDrawerSurface()
            "secondary" -> theme.qqSecondarySurface().let { surface ->
                if (qzsPage && kmeer)
                    theme.qqQzsStatusBar(surface) else surface
            }
            "login" -> {
                val login = theme.qqLoginSurface()
                val signals = runtime?.signals(activity) ?: QqViewSignals(activity)
                val recognized = signals.loginRoot != null || signals.loginButton != null
                if (recognized && login.background != null && login.background != Background.None) {
                    login.copy(transparent = login.transparent ?: true)
                } else SurfaceStyle()
            }
            "channel" -> theme.qqChannelSurface()
            "chat" -> super.surface(activity, page, theme, conversation)
                .qqChatBackground(theme, runtime?.ctx?.kmeerLab?.overrides ?: KmeerLab())
            else -> super.surface(activity, page, theme, conversation)
        }).let { theme.qqWallpaperGeometry(it, page) }.qqLabBlur(
            page, runtime?.ctx?.kmeerLab?.overrides?.blur, qzsPage,
            kmeer = kmeer, defaultOtherBlur = true.takeIf { forward && kmeer },
        )
    }

    override fun isDark(activity: Activity) =
        QqColors.nightTheme(activity.classLoader) ?: super.isDark(activity)

    override fun hostMode(activity: Activity): HostMode {
        val loader = activity.classLoader
        return when {
            runtime?.elderly() == true -> HostMode.ELDERLY
            QqReflect.static(loader, QQ_THEME, "isNowSimpleUI") == true -> HostMode.SIMPLE
            QqReflect.static(loader, QQ_THEME, "isNowEffectTheme") == true -> HostMode.DYNAMIC_THEME
            QqReflect.static(loader, QQ_THEME, "isNowThemeIsSuperTheme") == true -> HostMode.SUPER_THEME
            else -> HostMode.DEFAULT
        }
    }

    override fun transparencyPolicy(mode: HostMode) = when (mode) {
        HostMode.SIMPLE, HostMode.ELDERLY, HostMode.DYNAMIC_THEME -> TransparencyPolicy.DISABLE
        HostMode.SUPER_THEME -> TransparencyPolicy.PREFER_KMEEXT
        HostMode.DEFAULT -> TransparencyPolicy.ALLOW
    }

    override fun pageAvatars(activity: Activity, page: String): List<View> =
        (runtime?.signals(activity) ?: QqViewSignals(activity)).pageAvatars(page)

    override fun pageBindings(activity: Activity, page: String): PageBindings =
        runtime?.windowBindings(activity, page) ?: QqViewSignals(activity).bindings(page)

    override fun sourceName(view: View): String? {
        val drawable = (view as? ImageView)?.drawable ?: view.background
        val id = QqReflect.call(drawable, "getResId") as? Int ?: return null
        return QqColors.resourceName(view.resources, id)
    }

    override fun fontTarget(activity: Activity, page: String, view: android.widget.TextView): String? = when {
        view.isType(QqPages.CHAT_EDIT) -> "input"
        view.hasParent(QqPages.CHAT_TITLE) || view.hasParent(QqPages.TOP_TITLE) -> "title"
        view.hasParent(QqFinders.SWIPE) -> "list"
        view.isType("${QqFinders.NT}.aio.widget.AIOMsgTextView") -> "chat"
        else -> null
    }

    override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
        val active = runtime ?: QqRuntime(this).also { runtime = it }
        active.install(ctx, found)
    }

    override fun stylePage(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        when (page) {
            "chat" -> runtime?.styleChatPage(activity)
            "main", "contacts", "discover", "channel", "drawer", "secondary", "login" ->
                runtime?.styleNavigationPage(activity, page)
        }
    }

    override fun onThemeChanged(ctx: EngineContext) {
        runtime?.themeChanged()
    }

    internal companion object {
        const val QQ_THEME = "${QqFinders.MOBILE}.utils.QQTheme"
    }
}

/** Least time between two home header rebinds while nothing else on the page changes (see QqRuntime.update). */
private const val NAVIGATION_MS = 200L

/** Least time between two wallpaper contrast passes over the home rows while they scroll. */
private const val CONTRAST_MS = 100L

internal class QqRuntime(private val adapter: QqAdapter) {
    lateinit var ctx: EngineContext
        private set
    private lateinit var found: FinderResults
    private var registered = false
    private val watches = WeakHashMap<Activity, Watch>()
    /** Activities styled at least once and not yet destroyed, including paused ones no longer in [watches]. */
    private val styled = java.util.Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val themeStale = java.util.Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val bootstrap = QqChrome(this)
    private val miniApps = QqMiniApps(this)
    private val rows = QqRows(this)
    private val kmeerLayout = QqKmeerLayout(this)
    private val bubbles = QqBubbles(this)
    private val chatLab = QqChatLab(this)
    private val antiRevoke = QqAntiRevoke(this)
    private val colorHooks = QqColors.Hooks(this)
    private var loadAssets: QqAssets? = null

    private data class NavigationTextPosition(
        val list: View, val y: Int, val height: Int, val scroll: Int, val first: View?, val firstY: Float?,
        val twoLevelOpen: Boolean,
    )

    private class Watch(
        val decor: View,
        val listener: ViewTreeObserver.OnGlobalLayoutListener,
        val preDraw: ViewTreeObserver.OnPreDrawListener,
        val refreshNavigationText: Runnable,
    ) {
        var signals: QqViewSignals? = null
        var theme: ThemeView? = null
        var layoutTheme: ThemeView? = null
        var layoutPage: String? = null
        var anchor: List<View?> = emptyList()
        var icons: List<io.github.kazewwk.kmeext.engine.IconTarget> = emptyList()
        var sendIconMode = false
        var imeVisible = false
        var pending = false
        var forced = false
        var twoLevelOpen = false
        var refreshHeaderOffset = 0
        var navigationTextPosition: NavigationTextPosition? = null
        var shownPage: String? = null
        var drawerSliding = false
        var navigationAt = 0L
        var contrastAt = 0L
        val run = Runnable {
            pending = false
            runUpdate(this)
        }
        val trailingNavigation = Runnable { requestUpdate() }
        lateinit var requestUpdate: () -> Unit
        lateinit var runUpdate: (Watch) -> Unit
    }

    fun install(context: EngineContext, results: FinderResults) {
        ctx = context
        found = results
        colorHooks.install()
        rows.install()
        bubbles.install()
        chatLab.install()
        antiRevoke.install()
        kmeerLayout.install()
        bootstrap.install()
        miniApps.install()
        if (!registered) {
            val callbacks = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, state: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) = observe(activity)
                override fun onActivityPaused(activity: Activity) { stopObserving(activity) }
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) = detach(activity)
            }
            ctx.app.registerActivityLifecycleCallbacks(callbacks)
            registered = true
        }
        ctx.foregroundActivity()?.let { observe(it); schedule(it, true) }
    }

    fun method(key: String) = found.method("qq.$key")
    fun constructor(key: String) = found.constructor("qq.$key")
    fun field(key: String) = found.field("qq.$key")

    fun hook(member: Executable?, feature: Feature, callbacks: HookCallbacks) {
        if (member != null) ctx.hook(member, feature, callbacks)
    }

    fun hook(key: String, feature: Feature, callbacks: HookCallbacks) = hook(method(key), feature, callbacks)
    fun after(key: String, feature: Feature, action: (HookCall, Any?) -> Unit) =
        hook(key, feature, HookCallbacks(after = { call, value -> action(call, value); value }))

    fun named(owner: String, name: String, vararg params: Class<*>): java.lang.reflect.Method? =
        QqReflect.load(ctx.hostClassLoader, owner)?.let { type ->
            QqReflect.methods(type, name).firstOrNull { it.declaringClass == type && it.parameterTypes.contentEquals(params) }
        }

    fun elderly() = method("skin.elderly")?.let { runCatching { it.invoke(null) }.getOrNull() } == true

    fun theme(context: Context?): ThemeView? = activity(context)?.let(ctx::theme)
    fun colorTheme(context: Context? = null) = theme(context)?.model

    fun activity(context: Context? = null): Activity? = context?.activity() ?: ctx.foregroundActivity()

    fun assets(): QqAssets? {
        val snapshot = ctx.themes.current ?: return null
        return loadAssets?.takeIf { it.snapshot === snapshot } ?: QqAssets(ctx.app, snapshot).also { loadAssets = it }
    }

    fun image(view: View, asset: io.github.kazewwk.kmeext.theme.model.AssetRef): BitmapDrawable? =
        assets()?.let { images -> images.render.bitmap(images.resolve(asset))?.let { BitmapDrawable(view.resources, it) } }

    fun windowBindings(activity: Activity, page: String): PageBindings {
        // WindowDecorator has restored its previous layout and is about to record the next one.
        val watch = watches[activity]
        val theme = ctx.theme(activity)
        if (watch?.layoutPage != page || watch.layoutTheme !== theme) {
            kmeerLayout.pageChanged(activity, watch?.let { it.layoutPage.takeIf { _ -> it.layoutTheme === theme } }, page,
                signals(activity))
            if (watch != null) {
                watch.layoutPage = page
                watch.layoutTheme = theme
            }
        }
        return bindings(activity, page)
    }

    fun bindings(activity: Activity, page: String): PageBindings {
        val theme = ctx.theme(activity)
        val signal = signals(activity)
        val binding = signal.bindings(page, theme?.model?.icons.orEmpty().keys,
            homeArtwork = page == "main" && hasHomeArtwork(activity), homeTitleArea = bootstrap.homeTitleArea(activity),
            kmeerModule = theme?.model?.layout?.get("main")?.kmeerModule)
        val tab = signal.tab?.takeIf { theme != null && ctx.features.allows(Feature.BAR) &&
            page in setOf("main", "contacts", "discover", "channel") }
        // Lock only the native paint layers; the native tab controls keep their hit targets.
        val surfaces = if (tab == null) binding.transparentViews
            else binding.transparentViews + listOfNotNull(tab, tab.qqNativeTabBacking())
        // The Kmeer preset defines an absolute spacer. Keep the engine from also adding headerHeight.
        val kmeerChat = page == "chat" &&
            (theme?.model?.layout?.get("chat")?.kmeerModule ?: theme?.model?.layout?.get("main")?.kmeerModule) != null
        val list = binding.listContainer.takeUnless { page == "main" || theme?.qqLayoutPreset(page) != null }
        val kmeerHome = page == "main" && theme?.model?.layout?.get("main")?.kmeerModule != null
        val drawerMount = if (page == "drawer" && theme?.qqDrawerModule() in QQ_REPLACEMENT_DRAWERS &&
            ctx.features.allows(Feature.LAYOUT) && allowsWallpaper(activity)) signal.drawer?.qqDrawerMount()?.findViewWithTag<QqKmeerDrawerView>("kmeext-drawer")?.wallpaperHost else null
        return binding.copy(
            listContainer = list.takeIf { drawerMount == null },
            ownsListFade = kmeerChat,
            headerContainer = binding.headerContainer.takeUnless { kmeerHome || drawerMount != null },
            backgroundContainer = drawerMount ?: binding.backgroundContainer,
            transparentViews = if (drawerMount != null) emptyList() else surfaces,
            showDecoration = when {
                drawerMount != null -> { _ -> false }
                kmeerHome -> { _ -> !signal.twoLevelOpen }
                else -> binding.showDecoration
            },
            positionDecoration = if (kmeerHome && theme != null) {
                { parent, decoration -> positionHomeDecoration(activity, theme, parent, decoration) }
            } else null,
        )
    }

    fun homeSearchChanged(list: ViewGroup, search: View?) = kmeerLayout.searchChanged(list, search)

    fun hasHomeFold(activity: Activity) = kmeerLayout.hasHomeFold(activity)

    fun signals(activity: Activity) = watches[activity]?.signals ?: QqViewSignals(activity)

    fun styleNavigationPage(activity: Activity, page: String) {
        val signals = QqViewSignals(activity)
        bootstrap.apply(activity, page, signals)
        if (page == "main") applyHomeRows(signals)
    }

    private fun applyHomeRows(signals: QqViewSignals) {
        signals.homeList?.tree { it.isType(QqFinders.SWIPE) }
            ?.filter { it.isType(QqFinders.SWIPE) }?.forEach(rows::apply)
    }

    fun styleChatPage(activity: Activity) {
        val signals = signals(activity)
        bootstrap.apply(activity, "chat", signals)
        chatLab.apply(activity, signals)
        bubbles.rebindVisible(signals.chatList)
        val theme = ctx.theme(activity) ?: return
        if ((theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule) == null) return
        val list = signals.chatList ?: return
        ctx.style(activity, Feature.COMPONENTS) { styler ->
            val observer = list.viewTreeObserver
            val refresh = Runnable(styler::refreshTextContrast)
            val scroll = ViewTreeObserver.OnScrollChangedListener {
                list.removeCallbacks(refresh)
                list.postDelayed(refresh, 100)
            }
            val firstDraw = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (list.isLayoutRequested) return true
                    list.viewTreeObserver.removeOnPreDrawListener(this)
                    refresh.run()
                    return true
                }
            }
            observer.addOnPreDrawListener(firstDraw)
            observer.addOnScrollChangedListener(scroll)
            styler.onVisualRestore(list, "qq:chat-text-scroll") {
                it.removeCallbacks(refresh)
                val activeObserver = if (observer.isAlive) observer else it.viewTreeObserver
                activeObserver.removeOnScrollChangedListener(scroll)
                activeObserver.removeOnPreDrawListener(firstDraw)
            }
        }
    }

    fun allowsWallpaper(activity: Activity): Boolean =
        adapter.transparencyPolicy(adapter.hostMode(activity)) != TransparencyPolicy.DISABLE

    fun hasHomeArtwork(activity: Activity): Boolean =
        ctx.features.allows(Feature.BACKGROUND) && ctx.features.allows(Feature.TRANSPARENCY) &&
            allowsWallpaper(activity) && ctx.theme(activity)?.let { theme ->
                theme.model.hasHomeArtwork(adapter.surface(activity, "main", theme, null))
            } == true

    fun themeChanged() {
        antiRevoke.refresh()
        colorHooks.refresh()
        for (activity in styled.toList()) {
            rows.restoreCustom(activity)
            bootstrap.restoreContacts(activity)
            // A paused page keeps its styling (see stopObserving); bring it up to date when it resumes.
            if (activity in watches) refreshTheme(activity) else themeStale += activity
        }
    }

    private fun refreshTheme(activity: Activity) {
        schedule(activity, true)
        activity.window.decorView.post {
            val list = watches[activity]?.signals?.homeList ?: return@post
            val adapter = QqReflect.call(list, "getAdapter") ?: return@post
            if (QqReflect.call(list, "isComputingLayout") != true) QqReflect.call(adapter, "notifyDataSetChanged")
        }
    }

    fun schedule(context: Context?, force: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val activity = activity(context) ?: return
        if (activity.isDestroyed || activity.isFinishing) return
        val watch = watches[activity] ?: return
        watch.forced = watch.forced || force
        if (watch.pending) return
        watch.pending = true
        watch.decor.post(watch.run)
    }

    private fun observe(activity: Activity) {
        if (activity in watches || activity.packageName != adapter.packageName) return
        antiRevoke.refresh()
        val decor = activity.window.decorView
        val listener = ViewTreeObserver.OnGlobalLayoutListener { schedule(activity) }
        val refreshNavigationText = Runnable {
            watches[activity]?.contrastAt = SystemClock.uptimeMillis()
            ctx.style(activity, Feature.COMPONENTS) { it.refreshTextContrast() }
        }
        val preDraw = ViewTreeObserver.OnPreDrawListener {
            var draw = true
            // Glass installation finishes asynchronously after its first capture.
            watches[activity]?.let { watch ->
                // QQ swaps tabs and slides its drawer in without a new activity. The update posted from the layout pass
                // would only run after this frame, which would show the next page in QQ's own look for a few frames.
                // Restyle now and redraw instead. The shown page is recorded first, so this cancels one frame at most.
                val shown = watch.signals?.shownPage()
                if (shown != watch.shownPage) {
                    val switched = watch.shownPage != null && shown != null
                    watch.shownPage = shown
                    if (switched) {
                        ctx.hooks.run(Feature.ADAPTATION) { update(activity, watch) }
                        draw = false
                    }
                }
                // The drawer slides by translation, so no layout pass reports it. Bind the Kmeer drawer on the first
                // frame it shows; a new layer needs a layout pass, so this frame is redrawn.
                val sliding = watch.signals?.slidingDrawer() != null
                if (sliding != watch.drawerSliding) {
                    watch.drawerSliding = sliding
                    val signals = watch.signals
                    if (sliding && signals != null) ctx.hooks.run(Feature.ADAPTATION) {
                        if (bootstrap.preloadDrawer(activity, signals)) draw = false
                    }
                }
                watch.signals?.let { signals ->
                    ctx.hooks.run(Feature.ADAPTATION) {
                        colorHooks.syncBlur(activity, signals)
                        bootstrap.syncHomeHeader(activity)
                        updateNavigationTextPosition(watch, signals)
                    }
                    if (watch.layoutPage == "chat") {
                        val imeVisible = signals.chatList?.rootWindowInsets.qqImeVisible()
                        if (watch.imeVisible != imeVisible) {
                            watch.imeVisible = imeVisible
                            schedule(activity)
                        }
                    } else watch.imeVisible = false
                    if (watch.twoLevelOpen != signals.twoLevelOpen ||
                        watch.refreshHeaderOffset != signals.refreshHeaderOffset) schedule(activity)
                }
            }
            draw
        }
        val watch = Watch(decor, listener, preDraw, refreshNavigationText)
        watch.runUpdate = { current ->
            if (watches[activity] === current) ctx.hooks.run(Feature.ADAPTATION) { update(activity, current) }
        }
        watch.requestUpdate = { schedule(activity) }
        watches[activity] = watch
        decor.viewTreeObserver.addOnGlobalLayoutListener(listener)
        decor.viewTreeObserver.addOnPreDrawListener(preDraw)
        schedule(activity)
        styled += activity
        if (themeStale.remove(activity)) refreshTheme(activity)
    }

    private fun updateNavigationTextPosition(watch: Watch, signals: QqViewSignals) {
        val list = when (watch.layoutPage) {
            "main" -> signals.homeList
            "contacts" -> signals.contactsList ?: signals.contactsPager
            else -> null
        }?.takeIf { watch.theme?.model?.layout?.get("main")?.kmeerModule != null }
        val position = list?.let {
            val first = it.getChildAt(0)
            NavigationTextPosition(it, it.qqWindowY(), it.height, it.scrollY, first, first?.y,
                watch.layoutPage == "main" && signals.twoLevelOpen)
        }
        if (position == watch.navigationTextPosition) return
        watch.navigationTextPosition = position
        watch.decor.removeCallbacks(watch.refreshNavigationText)
        if (position == null) return
        // Let the mini-app viewport settle before resampling the wallpaper behind the rows. Resampling every row costs
        // several milliseconds, so while the list scrolls it runs at most every CONTRAST_MS, and once more when it stops.
        val since = SystemClock.uptimeMillis() - watch.contrastAt
        val delay = if (position.twoLevelOpen) 100L else (CONTRAST_MS - since).coerceAtLeast(0L)
        if (delay > 0L) watch.decor.postDelayed(watch.refreshNavigationText, delay)
        else watch.refreshNavigationText.run()
    }

    /**
     * A paused activity stays styled. QQ still shows it under the next activity's opening animation, behind
     * translucent pages and through its own closing animation, so restoring it here flashed QQ's own look.
     * Resuming observes it again and re-checks everything; [detach] restores it when it is destroyed.
     */
    private fun stopObserving(activity: Activity) {
        val watch = watches.remove(activity) ?: return
        watch.decor.removeCallbacks(watch.run)
        watch.decor.removeCallbacks(watch.trailingNavigation)
        watch.decor.viewTreeObserver.removeOnGlobalLayoutListener(watch.listener)
        watch.decor.viewTreeObserver.removeOnPreDrawListener(watch.preDraw)
        watch.decor.removeCallbacks(watch.refreshNavigationText)
    }

    private fun detach(activity: Activity) {
        stopObserving(activity)
        styled -= activity
        themeStale -= activity
        rows.restoreCustom(activity)
        bootstrap.restoreSplash(activity)
        bootstrap.restoreNavigation(activity)
        bootstrap.restoreContacts(activity)
        kmeerLayout.restore(activity, releaseControls = true)
        colorHooks.restoreBlur(activity)
    }

    private fun update(activity: Activity, watch: Watch) {
        val signals = QqViewSignals(activity)
        watch.signals = signals
        val twoLevelOpen = signals.twoLevelOpen
        val twoLevelChanged = watch.twoLevelOpen != twoLevelOpen
        watch.twoLevelOpen = twoLevelOpen
        watch.refreshHeaderOffset = signals.refreshHeaderOffset
        val fragments = visibleFragments(activity)
        val fragment = fragments.firstOrNull()
        val fragmentName = fragment?.javaClass?.name
        val login = fragments.firstOrNull { candidate ->
            val name = candidate.javaClass.name
            name.startsWith("${QqFinders.MOBILE}.login.") || name.endsWith("LoginFragment")
        }
        val name = when {
            login != null -> login.javaClass.name
            signals.activeSplash != null -> QqPages.STARTUP
            signals.isGroupAssistant -> QqPages.GROUP_ASSISTANT
            signals.chatRoot != null || signals.edit != null -> QqPages.CHAT_VISIBLE
            signals.tab != null || signals.homeList != null || fragmentName?.endsWith(".MainFragment") == true -> QqPages.HOME
            else -> fragmentName
        }
        val tab = if (signals.drawer != null) QqPages.DRAWER_VISIBLE else signals.tabKey(fragmentName)
        val page = adapter.pages.match(activity.javaClass.name, name, tab)
        val conversation = if (page == "chat") conversationKey(activity, fragments, signals.edit) else null
        val previous = ctx.pages.page(activity)
        ctx.pages.identify(activity, name, tab, conversation)
        val tracked = ctx.pages.page(activity)
        val binding = bindings(activity, tracked.key)
        val anchor = listOf(binding.backgroundContainer, binding.listContainer, binding.headerContainer, binding.chatInput,
            signals.activeSplash, signals.homeList.takeIf { tracked.key == "main" }, signals.contactsPager,
            signals.notificationContainer?.takeIf(View::visibleOnScreen), signals.inputBar, signals.send, signals.inputIcons,
            signals.loginButton, signals.loginLogo, signals.twoLevel) +
            signals.refreshHeaders.filter(View::isShown).flatMap { it.tree().toList() } +
            signals.twoLevel?.tree()?.toList().orEmpty() +
            binding.transparentViews + signals.inputIcons?.tree()?.filterIsInstance<android.widget.ImageView>().orEmpty()
        val sendIconMode = (signals.send as? android.widget.TextView)?.hasQqSendIcon() == true
        val changed = watch.forced || twoLevelChanged || watch.anchor != anchor || watch.icons != binding.icons ||
            watch.sendIconMode != sendIconMode || watch.theme !== ctx.theme(activity)
        watch.sendIconMode = sendIconMode
        watch.forced = false
        watch.anchor = anchor
        watch.icons = binding.icons
        if (tracked == previous && changed) ctx.decorate(activity)
        watch.theme = ctx.theme(activity)
        val activeTheme = watch.theme.takeUnless { tracked.excluded }
        miniApps.sync(activity, tracked.key, signals.twoLevelOpen)
        kmeerLayout.apply(activity, tracked.key, signals, activeTheme)
        // A scrolling list lays out on every frame, and each layout updates. Rebinding the home header took a third
        // of QQ's main thread while the list scrolled, so with nothing else changed it runs at most every
        // NAVIGATION_MS, and once more after the last skipped update.
        val now = SystemClock.uptimeMillis()
        val wait = watch.navigationAt + NAVIGATION_MS - now
        watch.decor.removeCallbacks(watch.trailingNavigation)
        if (changed || tracked != previous || wait <= 0L) {
            watch.navigationAt = now
            bootstrap.homeNavigation(activity, tracked.key, signals)
        } else watch.decor.postDelayed(watch.trailingNavigation, wait)
        if (changed || tracked != previous) {
            if (tracked.key != "chat") bootstrap.apply(activity, tracked.key, signals)
            else bootstrap.restoreContacts(activity)
            if (tracked.key == "main") applyHomeRows(signals)
        }
    }

    fun isGroupAssistant(activity: Activity): Boolean =
        signals(activity).isGroupAssistant || visibleFragments(activity).any { "TroopAssistant" in it.javaClass.name }

    private fun visibleFragments(activity: Activity): List<Any> {
        val public = QqReflect.call(activity, "getFragment")
        if (public != null) return listOf(public)
        fun visible(manager: Any?, depth: Int): List<Any> {
            if (depth >= 4) return emptyList()
            val fragments = (QqReflect.call(manager, "getFragments") as? List<*>) ?: return emptyList()
            return fragments.asReversed().filterNotNull().filter { QqReflect.call(it, "isVisible") == true }.flatMap {
                listOf(it) + visible(QqReflect.call(it, "getChildFragmentManager"), depth + 1)
            }
        }
        return visible(QqReflect.call(activity, "getSupportFragmentManager"), 0)
    }

    private fun conversationKey(activity: Activity, fragments: List<Any>, input: View?): String? {
        val contact = fragments.firstNotNullOfOrNull { QqReflect.call(it, "getAIOContact") }
            ?: QqReflect.call(activity, "getAIOContact")
        val peer = contact?.toString()?.substringAfter(", peerUid='", "")?.substringBefore("', guildId='")
            ?.takeIf(String::isNotBlank)
        val extras = activity.intent?.extras
        val uin = (extras?.getString("uin") ?: extras?.getLong("uin")?.takeIf { it > 0 }?.toString())
            ?.takeIf { it.isNotBlank() && it != "0" }
        return when {
            uin != null -> "qq:$uin"
            peer != null -> "qq:$peer"
            contact != null -> "qq:contact-${contact.hashCode()}"
            input != null -> "qq:view-${System.identityHashCode(input)}"
            else -> null
        }
    }
}

internal class QqAssets(context: Context, val snapshot: io.github.kazewwk.kmeext.engine.ThemeRuntime.Snapshot) {
    val render = io.github.kazewwk.kmeext.render.RenderAssets(context, snapshot.assets)
    val resolve = io.github.kazewwk.kmeext.engine.AssetResolver.forContext(context, render.source)
}
