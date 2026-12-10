package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt
import io.github.kazewwk.kmeext.render.*
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.render.bitmap.BitmapLoader
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.FadeUnit
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.BarStyle
import io.github.kazewwk.kmeext.theme.model.BurstTrigger
import io.github.kazewwk.kmeext.theme.model.MessageScope
import io.github.kazewwk.kmeext.theme.model.ParticleLayer
import io.github.kazewwk.kmeext.theme.model.SpecialBackground
import io.github.kazewwk.kmeext.theme.model.SpecialBackgroundTrigger as ThemeSpecialBackgroundTrigger
import io.github.kazewwk.kmeext.theme.model.SpecialDisplay
import io.github.kazewwk.kmeext.theme.model.SpecialKeywordEdit
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor

class OverlayLayer(context: android.content.Context) : FrameLayout(context), EngineLayer {
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        val params = child.layoutParams as LayoutParams
        if (width > 0 && height > 0 && params.width == LayoutParams.MATCH_PARENT &&
            params.height == LayoutParams.MATCH_PARENT
        ) {
            // Layers mounted after traversal can draw immediately. The next normal traversal still sizes them.
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            child.layout(0, 0, width, height)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
}

/** The title material spans the status inset and blends into the first row. */
private class WechatTopSurface(context: android.content.Context) : View(context) {
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val fade = 14 * resources.displayMetrics.density
        mask.shader = LinearGradient(0f, (h - fade).coerceAtLeast(0f), 0f, h.toFloat().coerceAtLeast(1f),
            -1, 0x00ffffff, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.draw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        canvas.restoreToCount(layer)
    }
}

/** Blend the bottom of the tab surface into an opaque theme color behind system gestures. */
private class WechatGestureSurface(context: android.content.Context, private val color: Int) : View(context) {
    private val paint = Paint()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val fade = minOf(8 * resources.displayMetrics.density, h.coerceAtLeast(1).toFloat())
        paint.shader = LinearGradient(0f, 0f, 0f, fade, color and 0x00ffffff, color, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}

class WindowStylers internal constructor(
    val bubble: BubbleStyler,
    val avatar: AvatarStyler,
    val bars: BarStyler,
    val components: ComponentStyler,
    val icons: IconStyler,
    private val visuals: VisualStyles,
) {
    /** Applies a theme slot to a host-specific view with the window's normal restore lifecycle. */
    fun background(view: View, value: Background?, radius: Float = 0f,
                   insets: io.github.kazewwk.kmeext.theme.model.Insets? = null, behindContent: Boolean = false,
                   fitFixedRegions: Boolean = false) =
        visuals.background(view, value, radius, insets, behindContent = behindContent, fitFixedRegions = fitFixedRegions)

    fun drawable(view: View, value: Background?, radius: Float = 0f, fitFixedRegions: Boolean = false) =
        value?.let { visuals.drawable(view, it, radius, fitFixedRegions) }

    fun backgroundDrawable(view: View, drawable: Drawable) = visuals.setDrawable(view, drawable)

    fun text(view: TextView, color: io.github.kazewwk.kmeext.theme.model.StateValue<io.github.kazewwk.kmeext.theme.model.ThemeColor>) =
        visuals.text(view, color)

    fun kmeerText(view: TextView, color: io.github.kazewwk.kmeext.theme.model.StateValue<io.github.kazewwk.kmeext.theme.model.ThemeColor>,
                  hint: Boolean = false, onBubble: Boolean = false,
                  minimumRatio: Double? = null, shadowOpacity: Int = SOFT_CONTRAST_SHADOW_OPACITY,
                  fallbackShade: Pair<View, ThemeColor>? = null) =
        visuals.kmeerText(view, color, hint, onBubble, minimumRatio, shadowOpacity, fallbackShade)

    fun refreshTextContrast() = visuals.refreshTextContrast()

    var hasScene: Boolean = false
        internal set
    internal var wechatBackdrop: ViewGroup? = null
    val chromeBackdrop: View? get() = wechatBackdrop

    /** Render bindings supply colors resolved against their painted backdrop. */
    fun chromeForeground(view: View, color: Int, hint: Boolean = false) {
        when (view) {
            is TextView -> if (hint) {
                val original = view.hintTextColors
                visuals.remember(view, "hintColor") { (it as TextView).setHintTextColor(original) }
                view.setHintTextColor(color)
            } else {
                val original = view.textColors
                visuals.remember(view, "textColor") { (it as TextView).setTextColor(original) }
                view.setTextColor(color)
            }
            is android.widget.ImageView -> visuals.tint(view, android.content.res.ColorStateList.valueOf(color))
        }
    }

    fun wechatTitleBacking(title: View, statusOnly: Boolean = false): View? {
        val host = wechatBackdrop?.takeIf { hasScene } ?: return null
        val surface = WechatTopSurface(title.context)
        val root = title.rootView
        val observer = root.viewTreeObserver
        val origin = IntArray(2)
        val target = IntArray(2)
        val params = FrameLayout.LayoutParams(-1, 0)
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            host.getLocationInWindow(origin)
            title.getLocationInWindow(target)
            val density = title.resources.displayMetrics.density
            val fade = (14 * density).roundToInt()
            val bottom = if (statusOnly) {
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    title.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top
                        ?.takeIf { it > 0 } ?: (24 * density).roundToInt()
                } else {
                    @Suppress("DEPRECATION")
                    title.rootWindowInsets?.stableInsetTop?.takeIf { it > 0 } ?: (24 * density).roundToInt()
                }
            } else target[1] + title.height
            val height = (bottom - origin[1] + fade).coerceIn(0, host.height)
            if (params.height != height) {
                params.height = height
                surface.layoutParams = params
            }
            if (height > 0 && host.width > 0) {
                surface.measure(View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                surface.layout(0, 0, host.width, height)
            }
        }
        // Rebinding can retain the decoration views while replacing the chrome.
        // Keep the same order used when the window mounts both for the first time.
        val artwork = (0 until host.childCount).firstOrNull { host.getChildAt(it) is DecorationLayerView }
        host.addView(surface, artwork ?: host.childCount, params)
        observer.addOnGlobalLayoutListener(listener)
        listener.onGlobalLayout()
        onVisualRestore(title, "wechatTitleBacking") {
            val current = if (observer.isAlive) observer else root.viewTreeObserver
            current.removeOnGlobalLayoutListener(listener)
            visuals.restore(surface)
            host.removeView(surface)
        }
        return surface
    }

    fun wechatGestureBacking(bar: View) {
        val host = wechatBackdrop?.takeIf { hasScene } ?: return
        val color = bars.wechatTabSurfaceTint()?.or(0xff000000.toInt()) ?: return
        val surface = WechatGestureSurface(bar.context, color)
        val root = bar.rootView
        val observer = root.viewTreeObserver
        val hostPosition = IntArray(2)
        val windowPosition = IntArray(2)
        val barPosition = IntArray(2)
        val params = FrameLayout.LayoutParams(-1, 0)
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            host.getLocationInWindow(hostPosition)
            root.getLocationInWindow(windowPosition)
            bar.getLocationInWindow(barPosition)
            val windowBottom = windowPosition[1] + root.height
            val bottom = (windowBottom - hostPosition[1]).coerceIn(0, host.height)
            val inset = root.navigationBottomInset().takeIf { it > 0 }
                ?: (windowBottom - barPosition[1] - bar.height).coerceIn(0, bar.height)
            val fade = (8 * root.resources.displayMetrics.density).roundToInt()
            val height = if (inset > 0) minOf(bottom, inset + fade) else 0
            val top = bottom - height
            if (params.topMargin != top || params.height != height) {
                params.topMargin = top
                params.height = height
                surface.layoutParams = params
            }
            surface.visibility = if (height > 0) View.VISIBLE else View.GONE
            if (height > 0 && host.width > 0) {
                surface.measure(View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                surface.layout(0, top, host.width, bottom)
            }
        }
        host.addView(surface, params)
        observer.addOnGlobalLayoutListener(listener)
        listener.onGlobalLayout()
        onVisualRestore(bar, "wechatGestureBacking") {
            (if (observer.isAlive) observer else root.viewTreeObserver).removeOnGlobalLayoutListener(listener)
            host.removeView(surface)
        }
    }

    /** Paint artwork on top of a bar fill while retaining its restore lifecycle. */
    fun layerOnBackground(view: View, artwork: Drawable, key: String = "layeredBackground") {
        val original = view.background
        if (original == null) {
            backgroundDrawable(view, artwork)
            return
        }
        val combined = android.graphics.drawable.LayerDrawable(arrayOf(original, artwork))
        combined.paddingMode = android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK
        val installed = InstalledVisualBackground.isInstalled(view)
        visuals.remember(view, key) {
            if (it.background === combined) {
                TransparencyController.setVisualBackground(it, original)
                if (installed) InstalledVisualBackground.mark(it, original)
            }
            InstalledVisualBackground.clear(it, combined)
        }
        TransparencyController.setVisualBackground(view, combined)
        if (installed) InstalledVisualBackground.mark(view, combined)
        original.callback = combined
        artwork.callback = combined
    }

    fun tint(view: View, colors: android.content.res.ColorStateList) = visuals.tint(view, colors)

    fun hint(view: android.widget.TextView, colors: io.github.kazewwk.kmeext.theme.model.StateValue<io.github.kazewwk.kmeext.theme.model.ThemeColor>,
             minimumRatio: Double? = null) = visuals.hint(view, colors, minimumRatio = minimumRatio)

    fun readableIconTint(
        view: android.widget.ImageView, colors: io.github.kazewwk.kmeext.theme.model.StateValue<ThemeColor>,
        sourceColor: ThemeColor? = null, backdrop: Int? = null,
    ) = visuals.readableIconTint(view, colors, sourceColor, backdrop)

    fun paintedColor(view: View, excluding: View? = null) = visuals.paintedColor(view, excluding)

    fun onVisualRestore(view: View, key: String, action: (View) -> Unit) =
        visuals.remember(view, key, action)

    /** Drawable bounds only. Keep the bubble's text padding and its original stateful drawable. */
    fun insetBubble(view: View, insets: io.github.kazewwk.kmeext.theme.model.Insets) {
        if (!InstalledVisualBackground.isInstalled(view)) return
        val original = view.background ?: return
        val density = view.resources.displayMetrics.density
        val wrapper = android.graphics.drawable.InsetDrawable(original,
            (insets.left * density).roundToInt(), (insets.top * density).roundToInt(),
            (insets.right * density).roundToInt(), (insets.bottom * density).roundToInt())
        visuals.remember(view, "bubbleDrawableInset") {
            if (it.background === wrapper) TransparencyController.setVisualBackground(it, original)
        }
        TransparencyController.setVisualBackground(view, wrapper)
        // Reattach the wrapped drawable after View replaced its previous callback.
        original.callback = wrapper
    }

    /** Rounds a raster bubble without changing its stretch guides or the host's padding. */
    fun clipBubble(view: View, radiusDp: Float, insets: io.github.kazewwk.kmeext.theme.model.Insets? = null) {
        if (!InstalledVisualBackground.isInstalled(view)) return
        val original = view.background ?: return
        val radius = radiusDp * view.resources.displayMetrics.density
        val wrapper = object : android.graphics.drawable.DrawableWrapper(original) {
            private val path = android.graphics.Path()

            override fun onBoundsChange(bounds: android.graphics.Rect) {
                super.onBoundsChange(bounds)
                path.rewind()
                val area = android.graphics.RectF(bounds)
                if (insets != null) {
                    val density = view.resources.displayMetrics.density
                    area.set(area.left + insets.left * density, area.top + insets.top * density,
                        area.right - insets.right * density, area.bottom - insets.bottom * density)
                    original.setBounds(area.left.roundToInt(), area.top.roundToInt(),
                        area.right.roundToInt(), area.bottom.roundToInt())
                }
                path.addRoundRect(area, radius, radius, android.graphics.Path.Direction.CW)
            }

            override fun draw(canvas: android.graphics.Canvas) {
                val save = canvas.save()
                canvas.clipPath(path)
                super.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
        visuals.remember(view, "bubbleClip") {
            if (it.background === wrapper) TransparencyController.setVisualBackground(it, original)
        }
        TransparencyController.setVisualBackground(view, wrapper)
        original.callback = wrapper
    }

}

interface SpecialKeywordSource {
    fun keywordEdits(activity: Activity, conversation: String): Map<Int, SpecialKeywordEdit>
}

class WindowDecorator internal constructor(
    private val activity: Activity,
    private val adapter: HostAdapter,
    private val gate: FeatureGate,
    private val safe: SafeHook,
    private val governor: HostRenderGovernor,
    private val fonts: FontController,
    private val media: MediaScheduler,
    private val scheduleMedia: () -> Unit,
    private val handler: Handler,
    private val sourceName: (View) -> String?,
    private val log: (String) -> Unit,
) : AutoCloseable {
    private val back = OverlayLayer(activity)
    private val front = OverlayLayer(activity)
    private val overlayBackground = OverlayLayer(activity).apply { alpha = MAX_OVERLAY_ALPHA }
    private val transparency = TransparencyController(adapter.transparency, sourceName)
    private val layout = LayoutTuner(log)
    private val wechat = adapter.packageName == "com.tencent.mm"
    private val wechatDiagnostics = mutableMapOf<String, Long>()
    private var root: ViewGroup? = null
    private var restoreSurface: (() -> Unit)? = null
    private var restoreBars: (() -> Unit)? = null
    private var theme: ThemeView? = null
    private var generation: ThemeRuntime.Snapshot? = null
    private var page = PageTracker.Page("global", false, false, false, null)
    private var mode = TransparencyController.Mode.OFF
    private var styles: VisualStyles? = null
    private var assets: RenderAssets? = null
    private var wechatAssets: WechatWallpaperAssets? = null
    private var mapper = SpecMapper()
    private var rules: RuleEngine? = null
    private var scroll: AutoCloseable? = null
    private var input: AutoCloseable? = null
    private var listensForInput = false
    private var progress = 0f
    private var signals: PageBindings = PageBindings()
    private var touch: TouchEffects? = null
    private var burst: TouchEffectLayer? = null
    private var wallpaper: ParallaxWallpaperView? = null
    private var wallpaperScene: BackgroundLayerView? = null
    private var particleSpecs = emptyList<Pair<ParticleLayer, ParticleSpec>>()
    private val particles = mutableListOf<ParticleLayerView>()
    private var decorationSpecs = emptyMap<ParticleLayer, List<DecorationSpec>>()
    private val decorations = linkedMapOf<ParticleLayer, DecorationLayerView>()
    // The page the decorations above belong to, and the decorations of the page shown before it, kept for a return.
    private var decorationPage: String? = null
    private var parkedDecorations: ParkedDecorations? = null
    private var wallpaperSpec: WallpaperSpec? = null
    private var burstSpec: TouchBurstSpec? = null
    private val scenes = linkedMapOf<String, Scene>()
    private var activeScene: Scene? = null
    private var specialScene: Scene? = null
    private var persistentScene: Scene? = null
    private var swapsBackground = false
    private var windowShown = false
    private var everShown = false
    private var transition: android.animation.Animator? = null
    private val fading = mutableSetOf<Scene>()
    private val special = ThemeSpecialBackgroundTrigger(::delay, ::showSpecial)
    private var budget = governor.budget
    private val budgetHandle = governor.subscribe { if (it != budget) { budget = it; applyBudget() } }
    private val fontViews = java.util.Collections.newSetFromMap(java.util.WeakHashMap<TextView, Boolean>())
    private var lastFontScan = -120L
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        safe.isolate("window") {
            refreshDecorations()
            activeScene?.view?.refreshDarkeningOpening()
            updateVisibility(prioritize = true)
        }
        scanFonts()
    }
    private var lastModeWarning: HostMode? = null

    var stylers: WindowStylers? = null
        private set

    private var mountedParent: ViewGroup? = null
    private var forcePending = false
    private val forcedUpdate = Runnable {
        forcePending = false
        safe.isolate("window") { updatePage(generation, page, force = true) }
    }

    fun update(snapshot: ThemeRuntime.Snapshot?, tracked: PageTracker.Page, force: Boolean = false) {
        val decor = activity.window.decorView
        val selected = snapshot?.view(adapter.isDark(activity))
        if (force && stylers != null && snapshot === generation && selected === theme &&
            tracked.copy(visible = page.visible) == page && root === decor.findViewById<ViewGroup>(android.R.id.content)
        ) {
            page = tracked
            if (!forcePending) {
                forcePending = true
                decor.postOnAnimation(forcedUpdate)
            }
            return
        }
        updatePage(snapshot, tracked, force)
    }

    private fun updatePage(snapshot: ThemeRuntime.Snapshot?, tracked: PageTracker.Page, force: Boolean) {
        val content = activity.window.decorView.findViewById<ViewGroup>(android.R.id.content)
        if (content !== root) {
            clearContent()
            root = content
        }
        val dark = adapter.isDark(activity)
        val selected = snapshot?.view(dark)
        if (wechat) when {
            snapshot == null -> reportWechat("snapshot", "no installed snapshot")
            selected?.app?.key != "wechat" -> reportWechat("snapshot", "selected view is not WeChat")
            !tracked.recognized -> reportWechat("page", "activity has no recognized page")
            else -> reportWechat("selection", "bundle ${snapshot.version}, ${if (dark) "dark" else "light"}, page=${tracked.key}",
                verbose = true)
        }
        val next = selected?.takeUnless {
            tracked.excluded || tracked.key in adapter.transparency.excluded || gate.mode == SafeMode.Level.DISABLED ||
                adapter.usesNativePage(tracked.key, it)
        }
        val pageChanged = next !== theme || tracked.copy(visible = page.visible) != page
        val appearanceChanged = force || pageChanged
        page = tracked
        val mounted = mountedParent
        val detached = mounted == null || back.parent !== mounted || front.parent !== mounted
        if (appearanceChanged || snapshot !== generation || next != null && (stylers == null || detached)) {
            cancelForcedUpdate()
            val newSnapshot = snapshot !== generation
            if (newSnapshot) {
                clearScenes()
                clearLayers()
                generation = snapshot
                wechatAssets = snapshot?.takeIf { wechat }?.let { current ->
                    WechatWallpaperAssets(activity, current.assets) {
                        if (generation === current && root != null && activeScene != null && !swapsBackground) {
                            update(current, page, force = true)
                        }
                    }
                }
                assets = snapshot?.let { RenderAssets(activity, wechatAssets ?: it.assets) }
                mapper = assets?.let { SpecMapper(AssetResolver.forContext(activity, it.source)) } ?: SpecMapper()
            }
            theme = next
            buildPage(animate = !wechat || pageChanged || newSnapshot)
        }
        updateVisibility(prioritize = true)
    }

    private fun buildPage(animate: Boolean) {
        clearStyling()
        val model = theme?.model ?: run { clearScenes(); clearLayers(); unmount(); return }
        val content = root ?: return reportWechat("mount", "android content container unavailable")
        val renderAssets = assets ?: return reportWechat("mount", "bundle assets unavailable")
        val surface = adapter.surface(activity, page.key, theme!!, page.conversation)
        val hostMode = adapter.hostMode(activity)
        val policy = adapter.transparencyPolicy(hostMode)
        if (policy == TransparencyPolicy.DISABLE && hostMode != HostMode.DEFAULT && hostMode != lastModeWarning) {
            lastModeWarning = hostMode
            log("Kmeext transparency disabled in host mode ${hostMode.name}")
        }
        mode = transparency.mode(page, surface.transparent == true && gate.allows(Feature.TRANSPARENCY), policy)
        if (!gate.allows(Feature.TRANSPARENCY) && mode == TransparencyController.Mode.OVERLAY) mode = TransparencyController.Mode.OFF
        val background = surface.background.takeIf { gate.allows(Feature.BACKGROUND) && mode != TransparencyController.Mode.OFF }
        signals = adapter.pageBindings(activity, page.key)
        val parent = signals.backgroundContainer ?: content
        mount(parent)
        val wechatChat = wechat && page.key == "chat"
        val wechatFade = wechat && (wechatChat || page.key == "main")
        val declaredLayout = model.layout[page.key] ?: if (wechatFade) LayoutSpec() else null
        val layoutSpec = declaredLayout?.takeIf { gate.allows(Feature.LAYOUT) }?.let { spec ->
            if (!wechat) spec else {
                val light = generation?.light?.model ?: model
                val geometry = spec.copy(headerClipTop = null, listOffset = null,
                    listInset = spec.listInset.takeUnless {
                        wechatChat || page.key == "main" &&
                            (light.usesKmeerWechatLayout() || light.components.listItem?.card != null)
                    })
                if (wechatFade) resolveWechatFade(geometry, generation?.kmeerLabView?.overrides?.fade,
                    wechatChat, activity.resources.displayMetrics.density) else geometry
            }
        }
        layoutSpec?.let { layout.apply(signals, it, pageAvatars(), wechatFade) }

        if (background != null && background != Background.None) {
            if (mode == TransparencyController.Mode.BACKGROUND) {
                safe.run(Feature.TRANSPARENCY) {
                    transparency.apply(signals.backgroundContainer ?: activity.window.decorView, page.key, signals.transparentViews)
                    if (wechat) {
                        // The backing belongs below the animated scene and outside the
                        // host ancestor chain, so text sampling can see the wallpaper.
                        val native = if (theme?.dark == true) 0xff111111.toInt() else 0xffededed.toInt()
                        val token = model.color("background") ?: model.color("surface")
                        back.setBackgroundColor(token?.argb?.takeIf { it ushr 24 == 255 } ?: native)
                    }
                }
            } else if (mode == TransparencyController.Mode.SURFACE) {
                val original: Drawable? = parent.background
                TransparencyController.setVisualBackground(parent, null)
                restoreSurface = { TransparencyController.setVisualBackground(parent, original) }
            }
        }
        val overlay = mode == TransparencyController.Mode.OVERLAY
        val darkSurface = theme?.takeIf { it.dark }?.darkPanelColor(generation?.light)
        if (darkSurface != null && background != null && background != Background.None &&
            mode != TransparencyController.Mode.OFF && !overlay) {
            back.setBackgroundColor(darkSurface)
        }
        activeScene = scene(page.key, background, surface.dim, overlay)
        persistentScene = scene("chat-persistent", surface.persistentBackground.takeIf {
            page.key == "chat" && gate.allows(Feature.BACKGROUND) && mode != TransparencyController.Mode.OFF
        }, null, overlay, if (overlay) overlayBackground.childCount else back.childCount)
        if (wechat && activeScene == null) {
            reportWechat("scene", "no renderable background on ${page.key} (mode=$mode)", verbose = true)
        }
        activeScene?.view?.let {
            it.animate().cancel()
            it.alpha = if (swapsBackground) 0f else 1f
            it.setScrollProgress(progress)
        }
        val live = model.effects.liveWallpaper
            ?.takeIf {
                surface.liveWallpaper != false && gate.allows(Feature.BACKGROUND) && mode != TransparencyController.Mode.OFF
            }
            ?.let(mapper::wallpaper)
        if (live != wallpaperSpec) {
            wallpaperScene?.setAdaptiveParallax(null)
            wallpaper?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
            wallpaperSpec = live
            wallpaper = live?.let { spec -> ParallaxWallpaperView(activity, renderAssets).also { it.setWallpaper(spec) } }
        }
        val adaptiveScene = activeScene?.takeIf {
            !overlay && wallpaper != null && it.spec.adaptiveDarkening != null
        }?.view
        if (wallpaperScene !== adaptiveScene) {
            wallpaperScene?.setAdaptiveParallax(null)
            wallpaperScene = adaptiveScene
        }
        if (adaptiveScene != null) {
            adaptiveScene.setAdaptiveParallax(wallpaper)
        } else {
            val target = if (overlay) overlayBackground else back
            wallpaper?.takeUnless { it.parent === target }?.let {
                (it.parent as? ViewGroup)?.removeView(it)
                target.addView(it, full())
            }
        }

        wallpaper?.let {
            it.animate().cancel()
            it.alpha = if (swapsBackground) 0f else 1f
            it.setScrollProgress(progress)
        }

        val backdrop = { specialScene?.view ?: activeScene?.view }
        val visual = VisualStyles(renderAssets, mapper, backdrop) { safe.failed(Feature.GLASS.key, it) }
        if (activeScene != null) visual.paintedBackdrop = { back.takeUnless { mode == TransparencyController.Mode.OVERLAY } }
        styles = visual
        visual.budget = gatedBudget()
        stylers = WindowStylers(BubbleStyler(visual, model, dark = theme?.dark == true,
            wechatGeometry = generation?.light?.model.takeIf { wechat && theme?.dark == true }), AvatarStyler(io.github.kazewwk.kmeext.render.AvatarStyler(renderAssets),
            model.components.avatar, mapper), BarStyler(visual, model, backdrop.takeIf { wechat }),
            ComponentStyler(visual, model), IconStyler(renderAssets), visual)
            .also {
                it.hasScene = activeScene != null && mode == TransparencyController.Mode.BACKGROUND
                if (wechat) {
                    it.wechatBackdrop = back
                    if (it.hasScene) it.bars.prepareWechatSurface(darkSurface)
                }
            }
        stylers?.let { safe.run(Feature.ADAPTATION) { adapter.stylePage(activity, page.key, it, gate) } }
        if (gate.allows(Feature.ICONS)) {
            val icons = IconStyler.mapping(model)
            signals.icons.forEach { target ->
                safe.run(Feature.ICONS) {
                    if (!stylers!!.icons.apply(target, icons, preserveArtworkColors = !wechat && page.key == "chat") && icons[target.key] != null &&
                        icons[target.key] != io.github.kazewwk.kmeext.theme.model.IconSpec.None) {
                        log("Kmeext icon target unavailable: ${target.key}")
                    }
                }
            }
        }
        if (gate.allows(Feature.RULES)) {
            val ruleStyles = VisualStyles(renderAssets, mapper, { activeScene?.view }, { safe.failed(Feature.GLASS.key, it) })
            ruleStyles.budget = gatedBudget()
            rules = RuleEngine(ruleStyles, sourceName, { safe.run(Feature.RULES, it) }).also {
                it.bind(activity.window.decorView, page.key, theme!!.rules, model)
            }
        }
        val nextParticles = model.effects.particles.filter {
            gate.allows(Feature.PARTICLES) && (it.surfaces.isEmpty() || page.key in it.surfaces)
        }.map { it.layer to mapper.particles(it, budget) }
        if (particleSpecs != nextParticles) {
            clearParticles()
            particleSpecs = nextParticles
            for ((layer, spec) in nextParticles) {
                val view = ParticleLayerView(activity, spec, renderAssets)
                view.setTag(0x76656c0a, true) // Theme decoration layer
                (if (layer == ParticleLayer.FRONT) front else back).addView(view, full())
                particles += view
            }
        }
        refreshDecorations()
        val touchSpec = model.effects.touch?.takeIf { gate.allows(Feature.TOUCH) }
        val nextBurst = touchSpec?.burst?.takeIf { it.surfaces.isEmpty() || page.key in it.surfaces }?.let { mapper.burst(it, budget) }
        if (nextBurst != burstSpec) {
            burst?.let { it.release(); front.removeView(it) }
            burstSpec = nextBurst
            burst = nextBurst?.let { TouchEffectLayer(activity, it, renderAssets).also { layer ->
                layer.setTag(0x76656c0a, true) // Theme decoration layer
                front.addView(layer, full())
            } }
        }
        touchSpec?.let { spec ->
            touch = TouchEffects(parent, burst, spec, mapper) { direction -> if (page.key == "main") activeScene?.view?.onSwipe(direction) }
        }
        val installed = stylers
        parent.doOnFirstFrame {
            if (stylers === installed) safe.isolate("window") {
                val current = adapter.pageBindings(activity, page.key)
                if (wechat && activeScene != null) {
                    val view = activeScene?.view
                    val mounted = back.parent === parent && front.parent === parent
                    when {
                        !mounted || view?.parent == null -> reportWechat("mount", "scene is detached on ${page.key}")
                        parent.width == 0 || parent.height == 0 || view.width == 0 || view.height == 0 ->
                            reportWechat("size", "scene has empty bounds on ${page.key}")
                        else -> reportWechat("size", "scene ${view.width}x${view.height}, mode=$mode, page=${page.key}",
                            verbose = true)
                    }
                    if (mode == TransparencyController.Mode.BACKGROUND) {
                        val scrubRoot = current.backgroundContainer ?: activity.window.decorView
                        transparency.apply(scrubRoot, page.key, current.transparentViews)
                        val count = transparency.lockedCount
                        reportWechat("transparency", "cleared $count bound containers on ${page.key}", verbose = count > 0)
                    }
                }
                if (layoutSpec != null) safe.run(Feature.LAYOUT) {
                    layout.apply(current, layoutSpec, pageAvatars(), wechatFade)
                }
                if (current.scroll != signals.scroll) bindScroll(current.scroll)
                if (listensForInput && current.chatInput !== signals.chatInput) bindInput(current.chatInput)
                signals = current
                activeScene?.takeIf { it.spec.adaptiveDarkening != null }
                    ?.view?.setDarkeningList(current.listContainer)
            }
        }
        if (gate.allows(Feature.BAR)) applySystemBars(activity.window, surface, model)
        val conversation = page.conversation
        if (page.key == "chat" && conversation != null && mode != TransparencyController.Mode.OFF &&
            gate.allows(Feature.BACKGROUND)
        ) {
            val keywordEdits = (adapter as? SpecialKeywordSource)?.keywordEdits(activity, conversation).orEmpty()
            special.enter(conversation, surface, keywordEdits)
            listensForInput = surface.specialEnabled && surface.special.any {
                it.scope == MessageScope.ANY || it.scope == MessageScope.INPUT
            }
            if (listensForInput) bindInput(signals.chatInput)
        } else special.leave()
        bindScroll(signals.scroll)
        applyBudget()
        scanFonts()
        // The transition starts the whole wallpaper container from nothing. On a tab switch inside a visible window that
        // dims the page through the window colour, so it plays only when the window shows its first page.
        val swapping = windowShown && scenes.values.any { it.visible && it !== activeScene && it !== persistentScene }
        model.effects.transition?.takeIf { animate && !swapping && gate.allows(Feature.TRANSITION) && budget.fps > 0 }?.let { spec ->
            val view = if (wechat) activeScene?.view else if (overlay) front else back
            view?.doOnFirstFrame {
                if (theme?.model === model) transition = EnterTransitions.play(view, mapper.transition(spec))
            }
        }
    }

    private fun refreshDecorations() {
        val parent = mountedParent ?: return
        val model = theme?.model ?: return
        val renderAssets = assets ?: return
        if (decorationPage != page.key) swapDecorations(page.key)
        val header = model.layout[page.key]?.takeIf { gate.allows(Feature.LAYOUT) }?.headerHeight
            ?.coerceIn(LayoutSpec.HEADER_HEIGHT)?.let { value ->
                if (wechat) layout.nativeHeaderHeight(signals.headerContainer, value) else value
            }
        fun behindWechatChat(decoration: io.github.kazewwk.kmeext.theme.model.Decoration) =
            wechat && page.key == "chat" && decoration.width == null && decoration.height == null &&
                (model.usesKmeerWechatLayout() ||
                    decoration.scale == io.github.kazewwk.kmeext.theme.model.ScaleMode.STRETCH)
        val qqChatModule = (model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule)
            .takeIf { !wechat && page.key == "chat" }
        val next = if (gate.allows(Feature.DECORATIONS)) {
            model.decorationsFor(page.key)
                .filter { signals.showDecoration?.invoke(it) != false }
                .mapNotNull { decoration ->
                    val custom = signals.positionDecoration.takeIf { decoration.kmeerHomeCard != null }
                    val placed = if (custom != null) custom(parent, decoration) ?: return@mapNotNull null else decoration
                    val spec = mapper.decoration(placed) ?: return@mapNotNull null
                    val fillsQqChat = qqChatModule != null && placed.width == null && placed.height == null
                    val isWechatChatBackdrop = behindWechatChat(placed)
                    val tone = theme?.takeIf { it.dark }?.darkPanelColor(generation?.light)
                    val fitted = when {
                        fillsQqChat -> {
                            val inset = if (qqChatModule == "breeze" && spec.insetDp == io.github.kazewwk.kmeext.render.Insets()) {
                                io.github.kazewwk.kmeext.render.Insets(7f, 0f, 7f, 70f)
                            } else spec.insetDp
                            spec.copy(fillBounds = true, colorMultiplier = tone ?: spec.colorMultiplier, insetDp = inset,
                                imageOpacity = if (tone != null) .42f else spec.imageOpacity)
                        }
                        custom != null -> spec
                        else -> layout.headerDecoration(parent, header, spec)?.let {
                            if (isWechatChatBackdrop && tone != null) it.copy(colorMultiplier = tone) else it
                        } ?: return@mapNotNull null
                    }
                    val layer = if (isWechatChatBackdrop || fillsQqChat) ParticleLayer.BACK else placed.layer
                    Triple(layer, fitted, placed.paintOrder)
                }.sortedBy { it.third }.groupBy({ it.first }, { it.second })
                .filterValues { it.isNotEmpty() }
        } else emptyMap()
        val chatArtworkAlpha = if (wechat && page.key == "chat" && theme?.dark == true) 0.16f else 1f
        decorations[ParticleLayer.BACK]?.alpha = chatArtworkAlpha
        if (next == decorationSpecs) return
        (decorations.keys - next.keys).forEach { key -> decorations.remove(key)?.let(::removeDecoration) }
        for ((layer, specs) in next) {
            if (specs == decorationSpecs[layer]) continue
            val view = decorations[layer]?.also { it.setDecorations(specs) }
                ?: DecorationLayerView(activity, renderAssets) {
                    if (layer == ParticleLayer.BACK && (page.key == "chat" || !wechat && page.key == "main")) {
                        styles?.paintedBackdropChanged()
                    }
                }.also {
                    it.setDecorations(specs)
                    it.setTag(0x76656c0a, true) // Theme decoration layer
                    (if (layer == ParticleLayer.FRONT) front else back).addView(it, full())
                    decorations[layer] = it
                }
            if (layer == ParticleLayer.BACK) view.alpha = chatArtworkAlpha
            view.setScrollProgress(progress)
        }
        decorationSpecs = next
    }

    private fun removeDecoration(view: DecorationLayerView) {
        view.release()
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private class ParkedDecorations(
        val page: String, val specs: Map<ParticleLayer, List<DecorationSpec>>, val views: Map<ParticleLayer, DecorationLayerView>,
    )

    /**
     * Parks the decorations of the page being left and takes back those of the page returned to. QQ's drawer is a page
     * of the home window: rebuilt on the way back, the home card decoded its art again and the home showed without it
     * for frames. One page is kept, so a window holds at most two pages of decorations.
     */
    private fun swapDecorations(next: String) {
        val previous = parkedDecorations
        val returning = previous?.takeIf { it.page == next }
        val leaving = decorationPage
        if (leaving != null && decorations.isNotEmpty()) {
            if (previous != null && previous !== returning) previous.views.values.forEach(::removeDecoration)
            decorations.values.forEach(DecorationLayerView::park)
            parkedDecorations = ParkedDecorations(leaving, decorationSpecs, LinkedHashMap(decorations))
        } else if (returning != null) parkedDecorations = null
        decorations.clear()
        decorationSpecs = emptyMap()
        returning?.let {
            it.views.values.forEach(DecorationLayerView::unpark)
            decorations.putAll(it.views)
            decorationSpecs = it.specs
        }
        decorationPage = next
    }

    private fun scanFonts() {
        if (!fonts.active || !gate.allows(Feature.FONT) || theme == null) return
        val current = SystemClock.uptimeMillis()
        if (current - lastFontScan < 120) return
        lastFontScan = current
        val decor = root ?: return
        safe.run(Feature.FONT) {
            val present = hashSetOf<TextView>()
            visitViews(decor) { view, _ ->
                if (view is TextView) {
                    val target = adapter.fontTarget(activity, page.key, view)
                        ?: if (adapter is NoopAdapter) genericFontTarget(view) else null
                    if (target != null) {
                        fonts.apply(view, target)
                        present += view
                    }
                }
            }
            fontViews.filterNot(present::contains).forEach(fonts::restore)
            fontViews.retainAll(present)
            fontViews.addAll(present)
        }
    }

    private fun genericFontTarget(view: TextView): String {
        if (view is android.widget.EditText) return "input"
        if (entryName(view.resources, view.id) in setOf("title", "action_bar_title") ||
            android.os.Build.VERSION.SDK_INT >= 28 && view.isAccessibilityHeading) return "title"
        var ancestor = view.parent
        while (ancestor is View) {
            if (ancestor is android.widget.AdapterView<*> ||
                generateSequence<Class<*>>(ancestor.javaClass) { it.superclass }.any { it.simpleName == "RecyclerView" }) return "list"
            ancestor = ancestor.parent
        }
        return if (page.key == "chat") "chat" else "default"
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(window: Window, surface: SurfaceStyle, model: io.github.kazewwk.kmeext.theme.model.ThemeModel) {
        val decor = window.decorView
        val oldFlags = decor.systemUiVisibility
        val oldStatus = window.statusBarColor
        val oldNav = window.navigationBarColor
        val oldDivider = if (android.os.Build.VERSION.SDK_INT >= 28) window.navigationBarDividerColor else 0
        val oldNavContrast = android.os.Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
        val oldStatusContrast = android.os.Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced
        val edgeToEdge = wechat && stylers?.hasScene == true
        val status = model.components.statusBar
        val nav = model.components.navBar
        fun color(value: Background?) = (mapper.background(value).spec as? BackgroundSpec.Color)?.color
        if (edgeToEdge) {
            decor.systemUiVisibility = decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            window.statusBarColor = 0
            window.navigationBarColor = 0
            if (android.os.Build.VERSION.SDK_INT >= 28) window.navigationBarDividerColor = 0
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
        } else {
            (surface.statusBar?.color?.normal?.argb ?: color(status?.background))?.let { window.statusBarColor = it }
            color(nav?.background)?.let { window.navigationBarColor = it }
        }
        fun setFlag(flag: Int, value: BarStyle?) {
            val darkIcons = when (value) {
                BarStyle.DARK -> true
                BarStyle.LIGHT -> false
                BarStyle.AUTO -> !adapter.isDark(activity)
                null -> return
            }
            decor.systemUiVisibility = if (darkIcons) decor.systemUiVisibility or flag else decor.systemUiVisibility and flag.inv()
        }
        val auto = BarStyle.AUTO.takeIf { edgeToEdge }
        setFlag(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, surface.statusBar?.icons ?: status?.style ?: auto)
        setFlag(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR, nav?.style ?: auto)
        // Restore puts back only what this call changed, and only where the host has not changed it since. Every page
        // build restores and then applies again; a whole old snapshot undid what the host had set in between. QQ sets
        // its own layout flags and bar colours while its drawer opens, and the restored ones showed a black status bar,
        // the page pushed down below it and a black navigation bar until QQ set them again.
        val appliedStatus = window.statusBarColor
        val appliedNav = window.navigationBarColor
        val appliedFlags = decor.systemUiVisibility
        val changedFlags = appliedFlags xor oldFlags
        restoreBars = {
            if (window.statusBarColor == appliedStatus) window.statusBarColor = oldStatus
            if (window.navigationBarColor == appliedNav) window.navigationBarColor = oldNav
            val current = decor.systemUiVisibility
            val ours = changedFlags and (current xor appliedFlags).inv()
            if (ours != 0) decor.systemUiVisibility = (current and ours.inv()) or (oldFlags and ours)
            if (edgeToEdge && android.os.Build.VERSION.SDK_INT >= 28 && window.navigationBarDividerColor == 0) {
                window.navigationBarDividerColor = oldDivider
            }
            if (edgeToEdge && android.os.Build.VERSION.SDK_INT >= 29) {
                if (!window.isNavigationBarContrastEnforced) window.isNavigationBarContrastEnforced = oldNavContrast
                if (!window.isStatusBarContrastEnforced) window.isStatusBarContrastEnforced = oldStatusContrast
            }
        }
    }

    private fun mount(parent: ViewGroup) {
        if (mountedParent !== parent) {
            unmount()
            mountedParent = parent
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        }
        if (back.parent !== parent) parent.addView(back, 0, full())
        if (front.parent !== parent) parent.addView(front, full())
        if (overlayBackground.parent !== front) front.addView(overlayBackground, 0, full())
    }

    private fun unmount() {
        mountedParent?.let {
            it.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            it.removeView(front)
            it.removeView(back)
        }
        mountedParent = null
    }

    private fun pageWallpaper(value: Background?): BackgroundLayer {
        val layer = mapper.background(value)
        val qqModule = darkQqChatModule()
        if (qqModule != null) {
            return layer.copy(shortImageEdgeFadeDp = 32f, extendShortSolidImage = qqModule == "ocha")
        }
        val wx = wechatAssets ?: return layer
        val pictures = assets ?: return layer
        val kmeer = theme?.model?.usesKmeerWechatLayout() == true
        val metrics = activity.resources.displayMetrics
        val decor = activity.window.decorView
        val width = decor.width.takeIf { it > 0 } ?: metrics.widthPixels
        val height = decor.height.takeIf { it > 0 } ?: metrics.heightPixels
        return wx.place(layer, pictures, width, height, kmeer)
    }

    private fun BackgroundLayer.withWallpaperDim(dim: Float?): BackgroundLayer {
        val selected = theme?.takeIf { it.dark } ?: return copy(wallpaperDim = dim ?: 0f)
        val tint = selected.darkPanelColor(generation?.light)
        return withDarkWallpaper(tint).copy(wallpaperTint = tint, adaptiveDarkening = WallpaperDarkening.Limits.THEMED)
    }

    private fun BackgroundLayer.withDarkWallpaper(tint: Int): BackgroundLayer {
        if (foreground && spec !is BackgroundSpec.Image || (spec as? BackgroundSpec.Image)?.particleScale != null) return this
        val dark = when (val value = spec) {
            is BackgroundSpec.Color -> BackgroundSpec.Color(tint and 0x00ffffff or (value.color and 0xff000000.toInt()))
            is BackgroundSpec.Image -> value.copy(dim = 0f)
            is BackgroundSpec.Layers -> value.copy(layers = value.layers.map { it.withDarkWallpaper(tint) })
            else -> value
        }
        // Static wall artwork belongs below the veil. Particle layers retain their own z-order.
        val ceiling = if (dark is BackgroundSpec.Image && timing.enter != LayerEnter.NONE) darkArtworkCeiling(tint) else null
        return copy(spec = dark, foreground = false, imageColorCeiling = ceiling)
    }

    private fun darkQqChatModule(): String? {
        val selected = theme ?: return null
        if (wechat || page.key != "chat" || !selected.dark) return null
        val layout = selected.model.layout
        return layout["chat"]?.kmeerModule ?: layout["main"]?.kmeerModule
    }

    private fun scene(key: String, value: Background?, dim: Float?, overlay: Boolean, index: Int = 0): Scene? {
        val mapped = pageWallpaper(value)
        if (mapped.spec == BackgroundSpec.None) {
            if (key == "chat-persistent") scenes.remove(key)?.let(::dispose)
            return null
        }
        val layer = mapped.withWallpaperDim(dim)
        val previous = scenes[key]
        if (previous != null && previous.spec == layer && previous.overlay == overlay) {
            if (layer.adaptiveDarkening != null) {
                previous.view.setDarkeningList(signals.listContainer)
            }
            return previous
        }
        previous?.let(::dispose)
        val new = Scene(layer, overlay, index)
        scenes[key] = new
        return new
    }

    private inner class Scene(val spec: BackgroundLayer, val overlay: Boolean, index: Int = 0) : MediaScheduler.Layer {
        val view = BackgroundLayerView(activity, checkNotNull(assets))
        var visible = false
            private set
        private var playback = MediaScheduler.State.PAUSED
        private var released = false
        private val moving = spec.spec.hasMedia()

        init {
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            view.setBackgroundLayer(spec)
            if (spec.adaptiveDarkening != null) {
                view.setDarkeningList(signals.listContainer)
            }
            view.setScrollProgress(progress)
            val host = if (overlay) overlayBackground else back
            host.addView(view, index.coerceAtMost(host.childCount), full())
            if (moving) media.register(this, spec.spec.volume())
            updateBudget()
        }

        fun visibility(show: Boolean, area: Long, instant: Boolean = false) {
            if (show != visible) {
                visible = show
                if (show) {
                    if (released) {
                        released = false
                        view.setBackgroundLayer(spec)
                    }
                    view.onVisible(instant)
                } else {
                    view.onHidden()
                }
            }
            if (moving) {
                val frame = gatedBudget()
                media.visibility(this, area.takeIf { show } ?: 0, spec.spec.canPlay(frame), frame.video)
            }
        }

        fun updateBudget() {
            val frame = gatedBudget()
            view.applyBudget(if (moving && playback != MediaScheduler.State.PLAYING) frame.copy(video = false, animated = false) else frame)
        }

        override fun playback(state: MediaScheduler.State, muted: Boolean) {
            playback = state
            view.setMutedByHost(muted)
            updateBudget()
            if (state == MediaScheduler.State.RELEASED) {
                view.releaseVideoDecoders()
                if (!visible && !released) {
                    view.setBackgroundSpec(BackgroundSpec.None)
                    released = true
                }
            }
        }

        fun close() {
            view.animate().cancel()
            if (moving) media.remove(this)
            view.release()
            (view.parent as? ViewGroup)?.removeView(view)
        }
    }

    private fun pageAvatars(): List<View> =
        (adapter as? PageAvatarSource)?.pageAvatars(activity, page.key).orEmpty()

    private fun bindScroll(source: ScrollSource?) {
        scroll?.close()
        setScrollProgress(0f)
        scroll = source?.subscribe { value -> safe.isolate("scroll") { setScrollProgress(value) } }
    }

    private fun setScrollProgress(value: Float) {
        progress = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        activeScene?.view?.let {
            it.setScrollProgress(progress)
            it.refreshDarkeningOpening()
        }
        specialScene?.view?.setScrollProgress(progress)
        wallpaper?.setScrollProgress(progress)
        decorations.values.forEach { it.setScrollProgress(progress) }
    }

    private fun bindInput(view: android.widget.EditText?) {
        input?.close()
        input = null
        if (view == null) return
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                safe.run(Feature.BACKGROUND) { special.input(s ?: "") }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        }
        view.addTextChangedListener(watcher)
        input = AutoCloseable { view.removeTextChangedListener(watcher) }
        safe.run(Feature.BACKGROUND) { special.input(view.text) }
    }

    private fun showSpecial(rule: SpecialBackground?) {
        val old = specialScene
        specialScene = rule?.let {
            val layer = pageWallpaper(it.background).takeUnless { mapped -> mapped.spec == BackgroundSpec.None }
                ?: return@let null
            val fade = LayerTiming(enter = LayerEnter.FADE, enterDurationMs = 800, showMs = 800, hideMs = 200)
            val overlay = mode == TransparencyController.Mode.OVERLAY
            val host = if (overlay) overlayBackground else back
            val index = maxOf(host.indexOfChild(activeScene?.view), host.indexOfChild(wallpaper)) + 1
            Scene(layer.withWallpaperDim(it.dim).copy(timing = fade), overlay, index)
        }
        if (old != null) {
            old.visibility(false, 0)
            fading += old
            delay(215) { if (fading.remove(old)) dispose(old) }
        }
        val swap = specialScene != null && rule?.display == SpecialDisplay.SWAP
        if (swapsBackground != swap) {
            swapsBackground = swap
            listOfNotNull(activeScene?.view, wallpaper).forEach { base ->
                base.animate().cancel()
                base.animate().alpha(if (swap) 0f else 1f).setDuration(if (swap) 200 else 800).start()
            }
        }
        updateVisibility()
        val current = styles
        delay(820) {
            if (styles === current) current?.refreshTextContrast()
        }
    }

    fun message(text: CharSequence, received: Boolean): Boolean =
        page.key == "chat" && page.visible && gate.allows(Feature.BACKGROUND) && special.message(text, received)

    fun dispatch(event: MotionEvent) { touch?.dispatch(event) }
    fun burst(trigger: BurstTrigger, x: Float, y: Float) { touch?.burst(trigger, x, y) }
    fun swipe(direction: Int) { activeScene?.view?.onSwipe(direction) }
    fun wallpaper(): BackgroundLayerView? = specialScene?.view ?: activeScene?.view

    /**
     * A still copy of [key]'s wallpaper, owned and released by the caller. QQ's drawer slides in over the home, which
     * stays the page until the drawer has slid in; the drawer shows this copy until the engine mounts its own scene.
     * The copy is mapped and dimmed as that scene is. Video and animation stay off, so it adds no playback.
     */
    fun panelWallpaper(key: String): BackgroundLayerView? {
        val current = theme ?: return null
        val renderAssets = assets ?: return null
        if (!gate.allows(Feature.BACKGROUND)) return null
        val surface = adapter.surface(activity, key, current, null)
        val mapped = pageWallpaper(surface.background)
        if (mapped.spec == BackgroundSpec.None) return null
        return BackgroundLayerView(activity, renderAssets).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setBackgroundLayer(mapped.withWallpaperDim(surface.dim))
            applyBudget(gatedBudget().copy(video = false, animated = false))
            onVisible(instant = true)
        }
    }
    internal fun themeView(): ThemeView? = theme

    private fun updateVisibility(prioritize: Boolean = false) {
        val parent = mountedParent ?: return
        if (prioritize) {
            if (back.parent === parent && parent.indexOfChild(back) != 0) {
                // Keep the visual subtree attached when the host inserts a new child before it.
                (0 until parent.childCount).map(parent::getChildAt).filter { it !== back && it !== front }
                    .forEach(View::bringToFront)
            }
            if (front.parent === parent && parent.indexOfChild(front) != parent.childCount - 1) front.bringToFront()
        }
        val screenOn = activity.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
        val show = page.visible && parent.windowVisibility == View.VISIBLE && theme != null &&
            gate.mode != SafeMode.Level.DISABLED && screenOn
        val area = if (show) parent.width.toLong() * parent.height else 0
        if (show && activeScene != null) {
            for ((key, visibleArea) in signals.visibleLayers) {
                if (key != page.key && visibleArea > 0 && key in MEDIA_PAGES && gate.allows(Feature.BACKGROUND) &&
                    mode != TransparencyController.Mode.OFF) {
                    val extra = theme?.model?.surface(key)
                    scene(key, extra?.background, extra?.dim, mode == TransparencyController.Mode.OVERLAY)
                }
            }
        }
        // A tab switch inside this window swaps one full-screen scene for another, and coming back to this window
        // (from a chat, say) should show it as it was left. Fading in from nothing would show the host window behind
        // the scenes for most of the fade, so in both cases the scenes appear at once. The first show keeps the
        // theme's entrance animation.
        val returning = show && !windowShown && everShown
        windowShown = show
        if (show) everShown = true
        val swap = show && scenes.values.any { it.visible && it !== activeScene && it !== persistentScene }
        for ((key, scene) in scenes) {
            val visibleArea = when {
                !show -> 0
                scene === activeScene || scene === persistentScene -> area
                else -> signals.visibleLayers[key] ?: 0
            }
            val visible = show && (scene === activeScene || scene === persistentScene || visibleArea > 0)
            if (signals.showOnlyCurrentWallpaper) scene.view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            scene.visibility(visible, if (swapsBackground && scene !== persistentScene) 0 else visibleArea,
                instant = returning || swap && scene === activeScene)
        }
        specialScene?.visibility(show, area, instant = returning)
        if (show) {
            wallpaper?.onVisible()
            particles.forEach { it.onVisible() }
            decorations.values.forEach { it.onVisible() }
        } else {
            wallpaper?.onHidden()
            particles.forEach { it.onHidden() }
            decorations.values.forEach { it.onHidden() }
            burst?.clear()
        }
        scheduleMedia()
    }

    private fun gatedBudget() = budget.copy(
        glassTier = if (gate.allows(Feature.GLASS)) budget.glassTier else GlassTier.L0,
        video = budget.video && gate.allows(Feature.VIDEO),
        particles = budget.particles && gate.allows(Feature.PARTICLES),
    )

    private fun applyBudget() {
        val frame = gatedBudget()
        scenes.values.forEach { it.updateBudget() }
        specialScene?.updateBudget()
        styles?.budget = frame
        stylers?.bars?.applyNativeBudget(frame)
        particles.forEach { it.applyBudget(frame) }
        wallpaper?.applyBudget(frame)
        burst?.applyBudget(frame)
        updateVisibility()
    }

    private fun clearStyling() {
        fontViews.toList().forEach(fonts::restore)
        fontViews.clear()
        lastFontScan = -120
        transition?.cancel()
        transition = null
        scroll?.close()
        scroll = null
        input?.close()
        input = null
        listensForInput = false
        progress = 0f
        touch?.close()
        touch = null
        rules?.clear()
        rules = null
        stylers?.avatar?.restoreAll()
        stylers?.icons?.restoreAll()
        styles?.restoreAll()
        styles = null
        stylers = null
        layout.restoreAll()
        transparency.restoreAll()
        back.background = null
        restoreSurface?.invoke()
        restoreSurface = null
        restoreBars?.invoke()
        restoreBars = null
    }

    private fun clearParticles() {
        particles.forEach { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
        particles.clear()
        particleSpecs = emptyList()
    }

    private fun clearLayers() {
        wallpaperScene?.setAdaptiveParallax(null)
        wallpaperScene = null
        wallpaper?.let { it.release(); (it.parent as? ViewGroup)?.removeView(it) }
        wallpaper = null
        wallpaperSpec = null
        clearParticles()
        decorations.values.forEach(::removeDecoration)
        decorations.clear()
        decorationSpecs = emptyMap()
        parkedDecorations?.views?.values?.forEach(::removeDecoration)
        parkedDecorations = null
        decorationPage = null
        burst?.let { it.release(); front.removeView(it) }
        burst = null
        burstSpec = null
    }

    private fun cancelForcedUpdate() {
        if (!forcePending) return
        activity.window.decorView.removeCallbacks(forcedUpdate)
        forcePending = false
    }

    private fun dispose(scene: Scene) { scene.close(); scheduleMedia() }

    private fun clearScenes() {
        // Scenes of a new snapshot or theme have not been shown yet; let their first show play the entrance.
        everShown = false
        special.leave()
        specialScene?.let(::dispose)
        specialScene = null
        swapsBackground = false
        fading.toList().forEach(::dispose)
        fading.clear()
        scenes.values.toList().forEach(::dispose)
        scenes.clear()
        activeScene = null
        persistentScene = null
    }

    private fun clearContent() { cancelForcedUpdate(); clearStyling(); clearScenes(); clearLayers(); unmount() }

    override fun close() {
        budgetHandle.close()
        clearContent()
        root = null
    }

    private fun reportWechat(stage: String, message: String, verbose: Boolean = false) {
        if (!wechat || verbose && !gate.settings.verbose) return
        val key = "$stage: ${page.key}: $verbose"
        val now = SystemClock.uptimeMillis()
        if (wechatDiagnostics[key]?.let { now - it < 10_000 } == true) return
        wechatDiagnostics[key] = now
        log("Kmeext WeChat $stage: $message")
    }

    private fun delay(ms: Long, action: () -> Unit): AutoCloseable {
        val task = Runnable { safe.isolate("window", action) }
        handler.postDelayed(task, ms)
        return AutoCloseable { handler.removeCallbacks(task) }
    }

    companion object {
        const val MAX_OVERLAY_ALPHA = .6f
        private val MEDIA_PAGES = setOf("main", "chat", "drawer")
        private fun full() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }
}

/** Prepares fitted WeChat wallpaper variants on the renderer's decode worker. */
private class WechatWallpaperAssets(
    context: android.content.Context,
    private val source: AssetSource,
    private val onReady: () -> Unit,
) : AssetSource by source {
    private data class Geometry(val size: Long, val variant: String? = null)
    private val loader = BitmapLoader.forContext(context, source)
    private val geometry = mutableMapOf<String, Geometry>()
    private val pending = mutableSetOf<String>()
    private val variants = ConcurrentHashMap<String, ByteArray>()

    override fun exists(path: String) = variants.containsKey(path) || source.exists(path)
    override fun open(path: String) = variants[path]?.inputStream() ?: source.open(path)
    override fun openFd(path: String) = if (variants.containsKey(path)) null else source.openFd(path)

    fun place(layer: BackgroundLayer, assets: RenderAssets, width: Int, height: Int, kmeer: Boolean): BackgroundLayer {
        return when (val spec = layer.spec) {
            is BackgroundSpec.Layers -> layer.copy(spec = spec.copy(layers = spec.layers.map { child ->
                val image = child.spec as? BackgroundSpec.Image
                // Keep authored overlays such as a centered glow at their intended size.
                if (!kmeer && image?.placement?.scale == ScaleMode.INSIDE) child
                else place(child, assets, width, height, kmeer)
            }))
            is BackgroundSpec.Image -> {
                if (layer.foreground) {
                    // Module accents such as Ocha's top glow are artwork, not a full-screen bitmap fill.
                    return if (kmeer && spec.placement.scale == ScaleMode.STRETCH)
                        layer.copy(spec = spec.copy(placement = Placement(ScaleMode.INSIDE, Alignment.TOP)))
                    else layer
                }
                val path = assets.path(spec.asset) ?: return layer
                // The converter encodes Kmeer modes 0/1/4 as scroll plus a short-image anchor.
                val canScroll = kmeer && spec.placement.scale == ScaleMode.SCROLL && spec.placement.shortImageAnchor != null
                val info = if (kmeer) geometry[path] ?: prepare(path) else null
                val long = info?.size?.let { size ->
                    DecodeMath.height(size).toLong() * width > DecodeMath.width(size).toLong() * height
                } == true
                val placement = if (canScroll && long) spec.placement else Placement(ScaleMode.CROP)
                val asset = info?.variant?.let { AssetRef(path = it) } ?: spec.asset
                layer.copy(spec = spec.copy(asset = asset, placement = placement))
            }
            else -> layer
        }
    }

    private fun prepare(path: String): Geometry? {
        if (pending.add(path)) RenderThreads.io.execute {
            val info = runCatching { preparePicture(path) }.getOrElse { Geometry(0) }
            RenderThreads.main.post {
                geometry[path] = info
                pending.remove(path)
                if (info.size > 0) onReady()
            }
        }
        return null
    }

    private fun preparePicture(path: String): Geometry {
        val size = loader.bounds(path) ?: return Geometry(0)
        val sample = loader.decode(path, 48, 120, FitMode.FIT) ?: return Geometry(size)
        val hasMatte = try { artworkRows(sample) < sample.height } finally { sample.recycle() }
        if (!hasMatte) return Geometry(size)

        // Reframe the original artwork using its actual pixels. A preview is only a cheap
        // way to screen for exports with an extended, flat footer.
        val bitmap = loader.decode(path, 0, 0, FitMode.NATIVE) ?: return Geometry(size)
        try {
            val rows = artworkRows(bitmap)
            if (rows == bitmap.height) return Geometry(size)
            val artwork = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, rows)
            try {
                val output = ByteArrayOutputStream()
                if (!artwork.compress(Bitmap.CompressFormat.PNG, 100, output)) return Geometry(size)
                val key = "wechat-artwork/$path.png"
                variants[key] = output.toByteArray()
                return Geometry(DecodeMath.pack(artwork.width, artwork.height), key)
            } finally {
                artwork.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun artworkRows(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        val reference = bitmap.getPixel(width / 2, height - 1)
        fun same(pixel: Int): Boolean = (0..24 step 8).all { shift ->
            kotlin.math.abs((pixel ushr shift and 255) - (reference ushr shift and 255)) <= 5
        }
        var first = height
        val pixels = IntArray(width)
        // Ignore the narrow export gutter, which can carry a transparent edge even
        // when the matte extends across the entire illustrated region.
        val gutter = (width / 100).coerceAtLeast(1).coerceAtMost((width - 1) / 2)
        while (first > 0) {
            bitmap.getPixels(pixels, 0, width, 0, first - 1, width, 1)
            if ((gutter until width - gutter).any { !same(pixels[it]) }) break
            first--
        }
        // Require a substantial, uniform terminal region and a substantial illustrated area.
        return if (first in height / 4..height * 3 / 4 && first > 0) first else height
    }
}

private fun BackgroundSpec.hasMedia(): Boolean = when (this) {
    is BackgroundSpec.Animated, is BackgroundSpec.Video -> true
    is BackgroundSpec.Layers -> layers.any { it.spec.hasMedia() }
    else -> false
}

private fun BackgroundSpec.canPlay(budget: RenderBudget): Boolean = when (this) {
    is BackgroundSpec.Animated -> budget.animated
    is BackgroundSpec.Video -> budget.video
    is BackgroundSpec.Layers -> layers.any { it.spec.canPlay(budget) }
    else -> false
}

private fun BackgroundSpec.volume(): Float = when (this) {
    is BackgroundSpec.Video -> volume
    is BackgroundSpec.Layers -> layers.maxOfOrNull { it.spec.volume() } ?: 0f
    else -> 0f
}

private fun View.doOnFirstFrame(action: () -> Unit) {
    val observer = viewTreeObserver
    observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            viewTreeObserver.removeOnPreDrawListener(this)
            action()
            return true
        }
    })
}

/** Converted WeChat compatibility layouts carry the original pixel-based fade distances. */
fun io.github.kazewwk.kmeext.theme.model.ThemeModel.usesKmeerWechatLayout(): Boolean =
    layout.values.any { it.kmeerModule != null || it.fadeUnit == FadeUnit.PX }
