package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AtomicFile
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.DecorationLayerView
import io.github.kazewwk.kmeext.render.ParallaxWallpaperView
import io.github.kazewwk.kmeext.render.ParticleLayerView
import io.github.kazewwk.kmeext.render.TouchEffectLayer
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.RenderLog
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.BurstTrigger
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.util.WeakHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class EngineContext internal constructor(
    val app: Application,
    val hostClassLoader: ClassLoader,
    val backend: HookBackend,
    val hooks: SafeHook,
    val features: FeatureGate,
    val themes: ThemeRuntime,
    val pages: PageTracker,
    val colors: ColorMapper,
    val fonts: FontController,
    val status: StatusReporter,
    private val window: (Activity) -> WindowDecorator?,
    private val refresh: (Activity) -> Unit,
    private val voice: (Boolean) -> Unit,
    private val foreground: () -> Activity?,
) {
    private var hookRegistration: MutableList<AutoCloseable>? = null

    val kmeerLab: KmeerLabView get() = themes.current?.kmeerLabView ?: KmeerLabView.DEFAULT

    fun theme(activity: Activity): ThemeView? = window(activity)?.themeView()
    /** See [WindowDecorator.panelWallpaper]. */
    fun panelWallpaper(activity: Activity, page: String): BackgroundLayerView? = window(activity)?.panelWallpaper(page)
    fun decorate(activity: Activity) = refresh(activity)
    fun foregroundActivity(): Activity? = foreground()

    fun hook(member: Executable, feature: Feature, callbacks: HookCallbacks) =
        hook(member, feature.key, callbacks)

    fun hook(member: Executable, feature: String, callbacks: HookCallbacks): AutoCloseable =
        hooks.install(member, feature, callbacks).also { hookRegistration?.add(it) }

    /** Call on the UI thread from the corresponding host binding hook, including restoration on recycle. */
    fun style(activity: Activity, feature: Feature, apply: (WindowStylers) -> Unit) {
        hooks.run(feature) { window(activity)?.stylers?.let(apply) }
    }

    fun message(activity: Activity, text: CharSequence, received: Boolean) {
        hooks.run(Feature.BACKGROUND) { window(activity)?.message(text, received) }
    }

    fun touchBurst(activity: Activity, trigger: BurstTrigger, screenX: Float, screenY: Float) {
        hooks.run(Feature.TOUCH) { window(activity)?.burst(trigger, screenX, screenY) }
    }

    fun swipe(activity: Activity, direction: Int) {
        hooks.run(Feature.BACKGROUND) { window(activity)?.swipe(direction) }
    }

    fun font(view: TextView, target: String) = hooks.run(Feature.FONT) { fonts.apply(view, target) }
    fun voiceMessagePlaying(playing: Boolean) = voice(playing)

    internal fun install(adapter: HostAdapter, results: FinderResults): List<AutoCloseable> {
        val next = mutableListOf<AutoCloseable>()
        hookRegistration = next
        try {
            adapter.installHostHooks(this, results)
            return next
        } catch (error: Throwable) {
            next.asReversed().forEach { runCatching(it::close) }
            throw error
        } finally {
            hookRegistration = null
        }
    }
}

object Engine {
    const val KMEEXT_VERSION = "0.1.0"

    /** Package-ready callbacks happen before Application exists. Pass null to bind during Application.attach. */
    fun start(adapter: HostAdapter, app: Application?, backend: HookBackend) {
        if (adapter.packageName !in NoopAdapter.targets) return
        val engine = HostEngine(adapter, backend)
        engine.installFrameworkHooks()
        if (app != null) engine.attach(app)
    }
}

private class HostEngine(private val adapter: HostAdapter, private val framework: HookBackend) {
    private val backend = object : HookBackend by framework {
        override fun log(message: String, error: Throwable?) = reportLog(message, error)
    }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Kmeext theme").apply { isDaemon = true } }
    private val background = Executors.newSingleThreadExecutor { Thread(it, "Kmeext adaptation").apply { isDaemon = true } }
    private val reporting = Executors.newSingleThreadExecutor { Thread(it, "Kmeext status").apply { isDaemon = true } }
    private val gate = FeatureGate()
    private val safe = SafeHook(backend, gate, onTrip = { feature ->
        main.post {
            log("Kmeext disabled feature $feature after repeated failures")
            refreshWindows(force = true)
        }
    })
    private val sources = ImageSources(adapter)
    private val colors = ColorMapper(adapter.colors)
    private val pages = PageTracker(adapter.pages)
    private val windows = WeakHashMap<Activity, WindowDecorator>()
    private val attached = AtomicBoolean()
    private var foreground = WeakReference<Activity>(null)
    private var lastForegroundLayers = emptyList<StatusReporter.Layer>()
    private var fontAssets: RenderAssets? = null
    private var listening: AutoCloseable? = null
    private var queryRegistration: AutoCloseable? = null
    private var hostContext: EngineContext? = null
    private var hostHooks = emptyList<AutoCloseable>()
    private var adaptationAttempted = false
    private var adaptationPointer: String? = null
    private var adaptationGeneration = 0L
    private var appCreated = false
    private lateinit var app: Application
    private lateinit var runtime: ThemeRuntime
    private lateinit var provider: HostProvider
    private lateinit var files: HostFiles
    private lateinit var safeMode: SafeMode
    private lateinit var status: StatusReporter
    private lateinit var governor: HostRenderGovernor
    private lateinit var fonts: FontController
    private lateinit var media: MediaScheduler
    private var versionCode = 0L
    private var appliedCleanupSeq: Long? = null

    private val reread = Runnable { safe.isolate("config") { readSettings() } }
    private val stable = Runnable { safe.isolate("boot-marker") { scheduleStability() } }
    private val releaseMedia = Runnable { safe.isolate("media") { media.tick(); scheduleMedia() } }
    private val heartbeat = object : Runnable {
        override fun run() {
            safe.isolate("config") { readSettings() }
            safe.isolate("media") { media.tick(); scheduleMedia() }
            safe.isolate("window") {
                foreground.get()?.takeIf { !it.isDestroyed }?.let { activity ->
                    val mode = adapter.hostMode(activity)
                    status.setHostMode(mode, adapter.transparencyPolicy(mode) == TransparencyPolicy.DISABLE)
                }
            }
            status.heartbeat(versionCode, runtime.current?.version, gate.mode)
            main.postDelayed(this, 10_000)
        }
    }

    fun installFrameworkHooks() {
        val activity = Activity::class.java
        val application = Application::class.java
        safe.infrastructure(ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java), HookCallbacks(after = { call, result ->
            (call.receiver as? Application)?.let(::attach)
            result
        }))
        safe.infrastructure(application.getDeclaredMethod("attach", Context::class.java), HookCallbacks(after = { call, result ->
            (call.receiver as? Application)?.let(::attach)
            result
        }))
        safe.infrastructure(Instrumentation::class.java.getMethod("callApplicationOnCreate", application), HookCallbacks(after = { call, result ->
            val created = call.args[0] as Application
            if (created.packageName == adapter.packageName) {
                attach(created)
                if (!appCreated) {
                    appCreated = true
                    stageB(created)
                }
            }
            result
        }))
        safe.infrastructure(activity.getMethod("onContentChanged"), HookCallbacks(after = { call, result ->
            if (::app.isInitialized) decorate(call.receiver as Activity)
            result
        }))
        safe.infrastructure(activity.getMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType),
            HookCallbacks(after = { call, result ->
                if (::app.isInitialized) {
                    val host = call.receiver as Activity
                    main.post { if (!host.isDestroyed) decorate(host) }
                }
                result
            }))
        installWindowHooks()
        safe.install(activity.getMethod("dispatchTouchEvent", MotionEvent::class.java), Feature.TOUCH, HookCallbacks(before = { call ->
            windows[call.receiver as Activity]?.dispatch(call.args[0] as MotionEvent)
        }))
        colors.install(safe) { resources ->
            val dark = foreground.get()?.let(adapter::isDark)
                ?: (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            if (::runtime.isInitialized) runtime.current?.view(dark)?.model else null
        }
        TransparencyController.install(safe)
        sources.install(safe)
    }

    private fun installWindowHooks() {
        val phoneWindow = runCatching { Class.forName("com.android.internal.policy.PhoneWindow") }.getOrNull() ?: return
        phoneWindow.declaredMethods.filter { it.name == "setContentView" || it.name == "addContentView" }
            .forEach { member ->
                safe.infrastructure(member, HookCallbacks(after = { call, result ->
                    if (::runtime.isInitialized) {
                        val window = call.receiver as android.view.Window
                        val owner = window.callback as? Activity ?: window.context.activity()
                        if (owner != null) decorate(owner)
                    }
                    result
                }))
            }
    }

    private fun Context.activity(): Activity? {
        var context = this
        while (context is ContextWrapper) {
            if (context is Activity) return context
            val next = context.baseContext ?: return null
            if (next === context) return null
            context = next
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun attach(application: Application) {
        if (application.packageName != adapter.packageName || !attached.compareAndSet(false, true)) return
        app = application
        provider = HostProvider(app)
        backend.config.attach(app, provider)
        status = StatusReporter(provider, app.packageName, reporting)
        RenderLog.sink = RenderLog.Sink { level, tag, message, error ->
            val severity = when (level) {
                RenderLog.DEBUG -> "debug"
                RenderLog.INFO -> "info"
                RenderLog.ERROR -> "error"
                else -> "warn"
            }
            reportLog(message, error, severity, tag)
        }
        versionCode = runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        }.getOrDefault(0)
        val fetched = fetchSettings()
        val settings = fetched ?: EngineSettings()
        gate.settings = settings
        files = HostFiles(app)
        safe.isolate("host-files") {
            files.start(fetched?.cleanupSeq, settings.bundle != null)
            appliedCleanupSeq = fetched?.cleanupSeq
        }
        val manualFile by lazy { app.getExternalFilesDir(null)?.parentFile?.resolve("kmeext_safe_mode") }
        safeMode = SafeMode(app, files::directory) {
            if (gate.settings.bundle != null) manualFile else null
        }
        if (appliedCleanupSeq != null) gate.mode = startSafeMode(settings)
        RenderLog.verbose = settings.verbose
        governor = HostRenderGovernor(app, settings.render)
        governor.setForeground(false)
        governor.setSafeMode(gate.mode == SafeMode.Level.DISABLED)
        val audio = app.getSystemService(AudioManager::class.java)
        val focus = if (audio != null) HostAudioFocus(audio) { gained -> main.post { media.onFocusChanged(gained) } }
            else object : MediaScheduler.AudioFocus {
                override val callActive = false
                override fun request() = false
                override fun abandon() {}
            }
        media = MediaScheduler(SystemClock::uptimeMillis, focus)
        media.setForeground(false)
        fonts = FontController(app)
        fonts.install(safe)
        runtime = ThemeRuntime(backend.config, NoopAdapter.targets.getValue(adapter.packageName), worker,
            Executor { main.post(it) }, ::log)
        runtime.trace = { if (gate.settings.verbose) reportLog(it, level = "debug", tag = "Bundle") }
        runtime.subscribe { snapshot ->
            fontAssets = snapshot?.let { RenderAssets(app, it.assets) }
            updateFonts()
            if (snapshot == null) {
                stopDecorating()
            } else {
                reportLog("Kmeext loaded theme bundle #${snapshot.version}", level = "info", tag = "Bundle")
                refreshWindows(force = false)
                hostContext?.let { context -> safe.run(Feature.ADAPTATION) { adapter.onThemeChanged(context) } }
                if (appCreated && !adaptationAttempted) stageB(app)
            }
            status.heartbeat(versionCode, snapshot?.version, gate.mode)
        }
        pages.subscribe { activity, _ -> safe.isolate("window") { decorate(activity) } }
        app.registerActivityLifecycleCallbacks(lifecycle)
        status.heartbeat(versionCode, null, gate.mode)
        updateHostQuery(fetched?.hostQueryEnabled == true)
        reportSafeMode()
        if (appliedCleanupSeq != null && gate.mode != SafeMode.Level.DISABLED) runtime.loadInitial(settings)
        startListening()
        main.post(heartbeat)
    }

    private fun startSafeMode(settings: EngineSettings) = runCatching {
        safeMode.start(settings.safeModeResetSeq)
    }.getOrElse {
        log("Kmeext could not initialize the boot marker", it)
        SafeMode.Level.NORMAL
    }

    private fun fetchSettings(): EngineSettings? = try {
        backend.config.settings()
    } catch (error: Exception) {
        if (!reportedConfigFailure) {
            reportedConfigFailure = true
            log("Kmeext configuration unavailable in this process", error)
        }
        null
    }

    private var reportedConfigFailure = false

    private fun startListening() {
        if (listening != null) return
        listening = runCatching {
            backend.config.listen {
                main.removeCallbacks(reread)
                main.post(reread)
            }
        }.getOrNull()
    }

    private fun readSettings() {
        val previous = gate.settings
        val before = gate.mode
        val fetched = fetchSettings()
        val next = fetched ?: previous
        gate.settings = next
        val previouslyApplied = appliedCleanupSeq
        if (fetched != null && next.cleanupSeq != previouslyApplied) {
            if (previouslyApplied == null) {
                files.start(next.cleanupSeq, next.bundle != null)
            } else {
                safeMode.clear(next.safeModeResetSeq)
                if (runtime.current == null) stopDecorating()
                runtime.clear()
                files.cleanup(next.cleanupSeq)
            }
            appliedCleanupSeq = next.cleanupSeq
        }
        gate.mode = when {
            appliedCleanupSeq == null -> before
            previouslyApplied == null -> startSafeMode(next)
            else -> runCatching { safeMode.refresh(next.safeModeResetSeq) }.getOrDefault(before)
        }
        if (fetched != null) reportedConfigFailure = false
        if (fetched != null) {
            if (listening == null) startListening()
            updateHostQuery(fetched.hostQueryEnabled)
        }
        RenderLog.verbose = next.verbose
        governor.updateSettings(next.render)
        governor.setSafeMode(gate.mode == SafeMode.Level.DISABLED)
        if (gate.mode != before) reportSafeMode()
        if (gate.mode == SafeMode.Level.DISABLED) runtime.clear()
        else if (fetched != null) runtime.reload(next)
        val refresh = previous.reloadSeq != next.reloadSeq
        val featuresChanged = before != gate.mode || previous.disabled != next.disabled
        if (featuresChanged || refresh) {
            updateFonts()
            refreshWindows(force = true)
        }
        if (featuresChanged || refresh) hostContext?.let { context -> safe.isolate("host-theme") { adapter.onThemeChanged(context) } }
        if (appCreated && gate.allows(Feature.ADAPTATION) && (!adaptationAttempted || adaptationPointer != next.adaptation || refresh)) {
            stageB(app, ignoreLocal = adaptationPointer != null && next.adaptation == null)
        }
    }

    private fun stageB(application: Application, ignoreLocal: Boolean = false) {
        if (runtime.current == null || !gate.allows(Feature.ADAPTATION)) return
        val loader = adapter.hostClassLoader(application)
        val context = EngineContext(app, loader, backend, safe, gate, runtime, pages, colors, fonts, status,
            windows::get, { decorate(it, force = true) }, { value -> main.post { media.setVoiceActive(value) } }, { foreground.get() })
        hostContext = context
        adaptationAttempted = true
        adaptationPointer = gate.settings.adaptation
        val request = ++adaptationGeneration
        val specs = adapter.finders
        if (specs.isEmpty()) {
            installHost(context, FinderResults(emptyMap(), emptyMap(), emptySet(), specs))
            return
        }
        val identity = AdaptationIdentity.of(application, adapter, Engine.KMEEXT_VERSION)
        val local = files.adaptation
        val remote = adaptationPointer?.let { name -> runCatching {
            backend.config.openAdaptation(name)?.let(AdaptationCache::read)
        }.getOrNull() }
        val cached = sequenceOf(remote, if (ignoreLocal) null else readLocal(local)).filterNotNull().firstOrNull { it.validFor(identity, specs) }
        if (cached != null) {
            val found = cached.restore(specs, loader)
            installHost(context, found)
            status.adaptReport(cached, found)
            if (found.invalidDescriptors.isEmpty()) return
        }
        background.execute {
            try {
                System.loadLibrary("dexkit")
                val matches = DexKitBridge.create(loader, true).use { bridge ->
                    FinderRunner.run(bridge, specs) { key, error -> log("Kmeext finder $key failed", error) }
                }
                val fixed = AdaptationCache(identity, matches)
                val found = fixed.restore(specs, loader)
                main.post {
                    if (request == adaptationGeneration && runtime.current != null && gate.allows(Feature.ADAPTATION)) {
                        installHost(context, found)
                        status.adaptReport(fixed, found)
                        runCatching { fixed.write(local) }.onFailure { log("Kmeext could not save adaptation cache", it) }
                    }
                }
            } catch (error: Throwable) {
                log("Kmeext adaptation scan failed", error)
            }
        }
    }

    private fun readLocal(file: File) = runCatching { AdaptationCache.decode(AtomicFile(file).readFully().decodeToString()) }.getOrNull()

    private fun installHost(context: EngineContext, results: FinderResults) {
        safe.run(Feature.ADAPTATION) {
            reportLog("Kmeext ${adapter.packageName} located ${results.keys.size} hook targets", level = "info", tag = "Adapter")
            if (results.requiredFailures.isNotEmpty()) log("Kmeext required finders unavailable: ${results.requiredFailures.joinToString()}")
            val next = context.install(adapter, results)
            hostHooks.asReversed().forEach { runCatching(it::close) }
            hostHooks = next
            refreshWindows(force = true)
        }
    }

    private fun updateFonts() {
        val snapshot = runtime.current
        val dark = foreground.get()?.let(adapter::isDark)
            ?: (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        val font = snapshot?.view(dark)?.model?.tokens?.font?.takeIf { gate.allows(Feature.FONT) }
        safe.isolate(Feature.FONT.key) { fonts.update(font, fontAssets) }
    }

    private fun decorate(activity: Activity, force: Boolean = false) {
        if (!::runtime.isInitialized || activity.packageName != adapter.packageName || activity.isDestroyed) return
        val snapshot = runtime.current
        val page = pages.page(activity)
        if (foreground.get() === activity) {
            val diagnostic = diagnosticPage(activity, page)
            if (status.setPage(diagnostic) && snapshot != null && diagnostic.dark != null) {
                snapshot.view(diagnostic.dark).issues.takeLast(12).forEach { status.skip("${it.location} ${it.message}") }
            }
            when {
                gate.mode == SafeMode.Level.DISABLED -> status.skip("Theme: safe mode disabled styling")
                snapshot == null -> status.skip("Theme: no loaded snapshot")
                page.excluded || page.key in adapter.transparency.excluded -> status.skip("Theme: page excluded")
            }
        }
        if (snapshot == null && activity !in windows) return
        val eligible = snapshot != null && gate.mode != SafeMode.Level.DISABLED && activity in started && page.visible &&
            !page.excluded && page.key !in adapter.transparency.excluded &&
            activity.window.decorView.findViewById<ViewGroup>(android.R.id.content) != null
        if (eligible) safe.isolate("boot-marker") { safeMode.decorating() }
        windows.getOrPut(activity) {
            WindowDecorator(activity, adapter, gate, safe, governor, fonts, media, ::scheduleMedia, main, sources::name, { log(it) })
        }.update(snapshot, page, force)
        if (eligible) scheduleStability()
    }

    private fun stopDecorating() {
        adaptationGeneration++
        adaptationAttempted = false
        adaptationPointer = null
        val context = hostContext
        hostContext = null
        hostHooks.asReversed().forEach { runCatching(it::close) }
        hostHooks = emptyList()
        windows.values.toList().forEach { safe.isolate("window") { it.close() } }
        windows.clear()
        context?.let { safe.isolate("host-theme") { adapter.onThemeChanged(it) } }
        safe.isolate("boot-marker") { safeMode.stopDecorating() }
        main.removeCallbacks(stable)
        status.clearAdaptation()
        if (foreground.get() == null) {
            status.setPage(null)
            lastForegroundLayers = emptyList()
        }
        scheduleMedia()
    }

    private fun scheduleStability() {
        main.removeCallbacks(stable)
        safeMode.visible(started.isNotEmpty())?.let { main.postDelayed(stable, it) }
    }

    private fun reportSafeMode() {
        val mode = gate.mode
        if (mode != SafeMode.Level.NORMAL) log("Kmeext safe mode entered: ${mode.name}")
        status.safeMode(mode)
        if (started.isNotEmpty()) showSafeModeNotice()
    }

    private fun showSafeModeNotice() {
        if (gate.settings.bundle == null) return
        safe.isolate("boot-marker") {
            if (safeMode.takeNotice()) Toast.makeText(
                app, "Kmeext 检测到连续启动异常，已暂停主题。可在 Kmeext 设置中解除安全模式。", Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun refreshWindows(force: Boolean) {
        val all = (windows.keys.toList() + started.keys).distinct()
        all.forEach { activity -> safe.isolate("window") { decorate(activity, force) } }
    }

    private fun scheduleMedia() {
        main.removeCallbacks(releaseMedia)
        val delay = media.nextReleaseDelay()
        val next = if (media.needsAudioMonitor) minOf(delay ?: 500, 500) else delay
        next?.let { main.postDelayed(releaseMedia, it) }
    }

    private fun updateHostQuery(enabled: Boolean) = safe.isolate("host-query") {
        if (enabled && queryRegistration == null) {
            queryRegistration = HostQuery.register(app, ::querySnapshot)
        } else if (!enabled) {
            queryRegistration?.close()
            queryRegistration = null
        }
    }

    private fun diagnosticPage(activity: Activity, page: PageTracker.Page = pages.page(activity)): StatusReporter.DiagnosticPage {
        val snapshot = runtime.current
        val selected = snapshot?.takeIf {
            !page.excluded && page.key !in adapter.transparency.excluded && gate.mode != SafeMode.Level.DISABLED
        }?.view(adapter.isDark(activity))
        val mode = adapter.hostMode(activity)
        return StatusReporter.DiagnosticPage(page.key, selected?.dark, snapshot?.version, mode,
            adapter.transparencyPolicy(mode) == TransparencyPolicy.DISABLE)
    }

    private fun querySnapshot(): Bundle {
        val activity = foreground.get()?.takeIf { it in started && !it.isDestroyed }
        if (activity != null) status.setPage(diagnosticPage(activity))
        val layers = activity?.window?.peekDecorView()?.let(::diagnosticLayers) ?: lastForegroundLayers
        return status.snapshot(layers, foreground = activity != null)
    }

    private fun diagnosticLayers(root: View): List<StatusReporter.Layer> {
        val layers = linkedMapOf(
            "overlay" to mutableListOf<View>(),
            "background" to mutableListOf(),
            "wallpaper" to mutableListOf(),
            "particles" to mutableListOf(),
            "decorations" to mutableListOf(),
            "touch" to mutableListOf(),
        )
        val stack = ArrayDeque<View>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            val key = when (view) {
                is OverlayLayer -> "overlay"
                is BackgroundLayerView -> "background"
                is ParallaxWallpaperView -> "wallpaper"
                is ParticleLayerView -> "particles"
                is DecorationLayerView -> "decorations"
                is TouchEffectLayer -> "touch"
                else -> null
            }
            if (key != null) layers.getValue(key).add(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) stack.add(view.getChildAt(index))
        }
        return layers.flatMap { (key, views) ->
            if (views.isEmpty()) listOf(StatusReporter.Layer(key, false, 0, 0))
            else views.take(4).map { StatusReporter.Layer(key, it.isAttachedToWindow, it.width, it.height) }
        }
    }

    private fun log(message: String, error: Throwable? = null) = backend.log(message, error)

    private fun reportLog(
        message: String,
        error: Throwable? = null,
        level: String = if (error == null) "warn" else "error",
        tag: String = "Kmeext",
    ) {
        runCatching { framework.log(if (tag == "Kmeext") message else "$tag: $message", error) }
        if (!::status.isInitialized) return
        status.log(message, level, tag)
    }

    private val started = WeakHashMap<Activity, Boolean>()
    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = safe.isolate("window") { decorate(activity) }
        override fun onActivityStarted(activity: Activity) = safe.isolate("window") {
            val enteringForeground = started.isEmpty()
            started[activity] = true
            foreground = WeakReference(activity)
            if (enteringForeground) {
                val reconnected = provider.onForeground()
                safe.isolate("config") { readSettings() }
                if (reconnected) status.resendState()
                showSafeModeNotice()
            }
            governor.setForeground(true)
            media.setForeground(true)
            pages.visible(activity, true)
            decorate(activity)
            safe.isolate("boot-marker") { scheduleStability() }
            updateFonts()
        }

        override fun onActivityResumed(activity: Activity) = safe.isolate("window") {
            foreground = WeakReference(activity)
            decorate(activity)
            updateFonts()
        }

        override fun onActivityPaused(activity: Activity) {
            if (foreground.get() === activity) {
                lastForegroundLayers = activity.window.peekDecorView()?.let(::diagnosticLayers).orEmpty()
            }
        }
        override fun onActivityStopped(activity: Activity) = safe.isolate("window") {
            started.remove(activity)
            if (foreground.get() === activity) {
                val next = started.keys.firstOrNull()
                foreground = WeakReference(next)
                if (next != null) status.setPage(diagnosticPage(next))
            }
            pages.visible(activity, false)
            governor.setForeground(started.isNotEmpty())
            media.setForeground(started.isNotEmpty())
            safe.isolate("boot-marker") { scheduleStability() }
            scheduleMedia()
        }

        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) = safe.isolate("window") {
            windows.remove(activity)?.close()
            pages.destroy(activity)
        }
    }
}
