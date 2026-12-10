package io.github.kazewwk.kmeext.adapter.qq

import android.app.Application
import android.app.Instrumentation
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.mobileqq.activity.SplashActivity
import com.tencent.mobileqq.activity.contacts.base.HeaderScrollView
import com.tencent.mobileqq.activity.contacts.base.tabs.ContactsViewPager
import com.tencent.mobileqq.activity.home.view.TitleAreaHeadLayout
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.mobileqq.aio.input.edit.AIOEditText
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import com.tencent.mobileqq.widget.QQSettingMeFloatingViewV3
import com.tencent.mobileqq.widget.QQTabLayout
import com.tencent.qqnt.aio.shortcutbar.PanelIconLinearLayout
import com.tencent.qqnt.chats.view.ClipSkinnableRecycleView
import com.tencent.qqnt.chats.view.QQChatListTwoLevelHeader
import io.github.kazewwk.kmeext.engine.AssetResolver
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.Engine
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.FinderSpec
import io.github.kazewwk.kmeext.engine.HookBackend
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.engine.OverlayLayer
import io.github.kazewwk.kmeext.engine.PageAvatarSource
import io.github.kazewwk.kmeext.engine.SpecMapper
import io.github.kazewwk.kmeext.render.BackgroundLayer
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.BackgroundSpec
import io.github.kazewwk.kmeext.render.DecorationLayerView
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.RenderQuality
import io.github.kazewwk.kmeext.render.RenderSettings
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ResolvedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = QqLiveChatTest.QqApplication::class, qualifiers = "w420dp-h960dp",
    shadows = [QqBenchFileDescriptor::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QqKmeerAssemblyTest {
    @get:Rule val temp = TemporaryFolder()

    private val themes = generateSequence(File(".").canonicalFile) { it.parentFile }.map { it.resolve("themes") }
        .first(File::isDirectory)
    private val modules = setOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine")

    @Before fun paceFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @Test fun sevenBuiltInBasesAssembleAllFourQqPagesWithTheirAssets() {
        withBases { bases ->
            val resolver = ThemeResolver(InMemoryThemeRepository(bases))
            Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                for (module in modules) host.check(resolver.resolve("kmeer.compat.$module"), media = false)
                assertTrue("no built-in base decorated its home page", host.decoratedHomes > 0)
                println("QQ assembly verified for ${modules.size} built-in bases and four pages per base")
            }
        }
    }

    @Test fun bothReleaseSamplesAssembleWithThemeAssetsAndMediaLifecycle() {
        val prepared = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        assumeTrue("Set KMEEXT_KMEER_SAMPLES for release samples", prepared != null)
        val files = checkNotNull(prepared)
        withBases { bases ->
            Host(temp.root, ThemeResolver(InMemoryThemeRepository(bases)).resolve("kmeer.compat.hana")).use { host ->
                for ((module, variant) in listOf("hana" to "[有漂浮]", "scarlet" to "[动态3]")) {
                    val candidates = files.resolve(module).listFiles(File::isDirectory).orEmpty()
                        .map { LoadedTheme.load(it.toPath()) }
                    try {
                        val child = candidates.single { variant in it.manifest.name.get() }
                        val theme = ThemeResolver(InMemoryThemeRepository(bases + child)).resolve(child)
                        host.check(theme, media = true)
                        println("QQ assembly verified for ${child.manifest.name.get()}")
                    } finally { candidates.forEach { it.source.close() } }
                }
            }
        }
    }

    private fun withBases(block: (List<LoadedTheme>) -> Unit) {
        val bases = (modules.map { "kmeer.compat.$it" } + "kmeext.base.glass").map {
            LoadedTheme.load(themes.resolve(it).toPath())
        }
        try { block(bases) } finally { bases.forEach { it.source.close() } }
    }

    private class Host(private val directory: File, initial: ResolvedTheme) : AutoCloseable {
        private val app = RuntimeEnvironment.getApplication()
        private val qq = QqAdapter()
        private val backend = Backend(directory)
        private lateinit var ctx: EngineContext
        private val controller = Robolectric.buildActivity(SplashActivity::class.java)
        private val activity: SplashActivity
        private var version = 1L
        var decoratedHomes = 0

        init {
            val warmup = directory.resolve("initial.kxbundle")
            BundleWriter.write(initial, warmup.toPath(), app = HostTarget.QQ, bundleVersion = version)
            backend.settings = settings(warmup)
            val testAdapter = object : HostAdapter by qq, PageAvatarSource by qq {
                override val finders = emptyList<FinderSpec>()
                override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
                    this@Host.ctx = ctx
                    qq.installHostHooks(ctx, found)
                }
            }
            Engine.start(testAdapter, app, backend)
            val create = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
            backend.hooks.getValue(create).after!!.invoke(HookCall(null, arrayOf(app)), null)
            activity = controller.create().start().resume().visible().get()
        }

        fun check(resolved: ResolvedTheme, media: Boolean) {
            val name = resolved.sources.last().id
            version++
            val bundle = directory.resolve("qq-test-$version.kxbundle")
            BundleWriter.write(resolved, bundle.toPath(), app = HostTarget.QQ, bundleVersion = version)
            backend.settings = settings(bundle)
            ctx.themes.loadInitial(backend.settings)
            val snapshot = checkNotNull(ctx.themes.current)
            val expected = snapshot.view(false)
            val assets = RenderAssets(activity, snapshot.assets)
            val resolver = AssetResolver.forContext(activity, assets.source)
            val mapper = SpecMapper(resolver)

            val home = FrameLayout(activity)
            val drag = DragFrameLayout(activity)
            home.place(drag, 780, 0)
            val homeList = ClipSkinnableRecycleView(activity)
            drag.place(homeList, 570, 65)
            val title = TitleAreaHeadLayout(activity)
            drag.place(title, 65, 0)
            val searchIcon = expected.model.icons["titleBar.search"]
            val homeIcon = title.makeIcon("搜索")
            val tab = QQTabLayout(activity)
            drag.place(tab, 68, 700)
            val twoLevel = QQChatListTwoLevelHeader(activity).apply { visibility = View.INVISIBLE }
            home.place(twoLevel, 400, 0)
            twoLevel.addView(View(activity).apply { setBackgroundColor(Color.BLUE) }, FrameLayout.LayoutParams(-1, -1))
            activity.setContentView(home)
            settle("main")
            val homeScene = assertScene(name, "main", mapper, home, drag)
            searchIcon?.let { assertIcon(name, homeIcon, "titleBar.search", it, assets, resolver) }
            assertTrue(QqViewSignals(activity).homeTitle === title)
            assertEquals(View.VISIBLE, title.visibility) // This fixture has no native avatar or add listener.
            assertNull(qq.pageBindings(activity, "main").headerContainer)
            // A visit to the drawer keeps the home's decorations; rebuilt, they decoded again and the home showed without them.
            // The home list keeps its layout under the drawer; restored there, it came back in QQ's own place for a frame.
            fun listLayout() = (homeList.layoutParams as ViewGroup.MarginLayoutParams).let {
                listOf(it.topMargin, it.bottomMargin, it.height, homeList.paddingTop, homeList.paddingBottom, homeList.translationY.toInt())
            }
            val homeLayout = listLayout()
            val homeDecorations = decorationLayers()
            val visit = QQSettingMeFloatingViewV3(activity)
            home.place(visit, 750, 0)
            settle("drawer")
            assertEquals("$name home list under the drawer", homeLayout, listLayout())
            home.removeView(visit)
            settle("main")
            assertEquals("$name home decorations after the drawer", homeDecorations, decorationLayers())
            if (homeDecorations.isNotEmpty()) decoratedHomes++
            if (media) {
                twoLevel.visibility = View.VISIBLE
                settle("main")
                assertScene(name, "main", mapper, home, twoLevel)
                assertNull(twoLevel.getChildAt(0).background)
                val power = shadowOf(activity.getSystemService(PowerManager::class.java)!!)
                power.setIsInteractive(false)
                activity.window.decorView.viewTreeObserver.dispatchOnGlobalLayout()
                assertFalse(ReflectionHelpers.getField<Boolean>(homeScene, "active"))
                power.setIsInteractive(true)
                activity.window.decorView.viewTreeObserver.dispatchOnGlobalLayout()
                assertTrue(ReflectionHelpers.getField<Boolean>(homeScene, "active"))
                twoLevel.visibility = View.INVISIBLE
            }

            val contacts = HeaderScrollView(activity)
            drag.place(contacts, 560, 75)
            val pager = ContactsViewPager(activity)
            contacts.place(pager, 500, 55)
            pager.place(RecyclerView(activity), 440, 30)
            val contactIcon = contacts.makeIcon("新朋友")
            tab.currentTabTag = "contacts"
            settle("contacts")
            assertScene(name, "contacts", mapper, drag, contacts)
            assertIcon(name, contactIcon, "contacts.newFriend", expected.model.icons.getValue("contacts.newFriend"), assets, resolver)

            val drawer = QQSettingMeFloatingViewV3(activity)
            home.place(drawer, 750, 0)
            val drawerIcon = drawer.makeIcon("设置")
            settle("drawer")
            val drawerScene = assertScene(name, "drawer", mapper, drawer, drawerIcon)
            assertIcon(name, drawerIcon, "drawer.settings", expected.model.icons.getValue("drawer.settings"), assets, resolver)

            val backgroundHost = FrameLayout(activity)
            val chat = FitSystemWindowVB(activity)
            backgroundHost.place(chat, 740, 0)
            chat.place(AIOTitleRelativeLayout(activity), 62, 0)
            val rows = AIORefreshLayout(activity)
            chat.place(rows, 500, 62)
            rows.place(RecyclerView(activity), 500, 0)
            val composer = FrameLayout(activity)
            chat.place(composer, 112, 562)
            val edit = AIOEditText(activity)
            composer.place(edit, 56, 0)
            val shortcuts = PanelIconLinearLayout(activity)
            composer.place(shortcuts, 56, 56)
            val chatIcon = shortcuts.makeIcon("表情")
            val nativeChatIcon = chatIcon.drawable
            activity.setContentView(backgroundHost)
            settle("chat")
            assertScene(name, "chat", mapper, backgroundHost, chat)
            assertIcon(name, chatIcon, "input.emoji", expected.model.icons.getValue("input.emoji"), assets, resolver,
                nativeFallback = nativeChatIcon)
            // WindowDecorator may keep the hidden scene for decoder reuse.
            assertFalse(ReflectionHelpers.getField<Boolean>(drawerScene, "active"))
            if (media) {
                val surface = qq.surface(activity, "chat", expected, ctx.pages.page(activity).conversation)
                val special = surface.special.firstOrNull()
                val keyword = special?.keywords?.firstOrNull()
                if (surface.specialEnabled && special != null && keyword != null) {
                    val before = backgroundHost.scenes().toSet()
                    edit.setText(keyword)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
                    val specialScene = backgroundHost.scenes().firstOrNull { it !in before }
                    assertNotNull("$name did not attach the special background", specialScene)
                    val tree = ReflectionHelpers.getField<Any>(specialScene!!, "tree")
                    assertEquals(mapper.background(special.background).spec,
                        ReflectionHelpers.getField<BackgroundLayer>(tree, "layer").spec)
                }
                activity.setContentView(home)
                tab.currentTabTag = "conversation"
                home.removeView(drawer)
                settle("main")
                assertFalse(backgroundHost.isAttachedToWindow)
            }
            // Let the next publish release this snapshot. The common test rule removes the small
            // bundles and converted samples after the last window is destroyed.
        }

        private fun settings(file: File) = EngineSettings(file.name, bundleVersion = version,
            render = RenderSettings(quality = RenderQuality.LOW))

        private fun assertScene(name: String, page: String, mapper: SpecMapper, mount: ViewGroup, content: View): BackgroundLayerView {
            val theme = checkNotNull(ctx.theme(activity))
            val surface = qq.surface(activity, page, theme, ctx.pages.page(activity).conversation)
            val expected = mapper.background(surface.background).spec
            assertTrue("$name $page did not bind a background", expected != BackgroundSpec.None)
            assertTrue("$name $page background order in ${mount.javaClass.simpleName}: " +
                (0 until mount.childCount).map { mount.getChildAt(it).javaClass.simpleName } +
                ", bound to ${qq.pageBindings(activity, page).backgroundContainer?.javaClass?.simpleName}, transparent=${surface.transparent}",
                mount.getChildAt(0) is OverlayLayer)
            assertTrue("$name $page native content above the background", mount.indexOfChild(content) > 0)
            val candidates = mount.getChildAt(0).scenes().toList()
            val scene = candidates.firstOrNull { ReflectionHelpers.getField<Boolean>(it, "active") } ?: candidates.first()
            val tree = checkNotNull(ReflectionHelpers.getField<Any?>(scene, "tree"))
            val actual = ReflectionHelpers.getField<BackgroundLayer>(tree, "layer").spec
            val actualSource = if ((surface.dim ?: 0f) > 0f) (actual as BackgroundSpec.Layers).layers.first().spec else actual
            assertEquals("$name $page background material", expected, actualSource)
            return scene
        }

        private fun assertIcon(name: String, view: ImageView, key: String, icon: IconSpec, assets: RenderAssets,
                               resolve: (io.github.kazewwk.kmeext.theme.model.AssetRef) -> io.github.kazewwk.kmeext.render.asset.AssetRef,
                               nativeFallback: android.graphics.drawable.Drawable? = null) {
            val artwork = (icon.forState(VisualState.NORMAL) as IconSpec.Image).src
            val expected = checkNotNull(assets.bitmap(resolve(artwork))) { "$name $key missing bitmap" }
            if (nativeFallback != null && view.drawable === nativeFallback) {
                assertTrue(view.visibleOnScreen())
                return
            }
            val actual = view.drawable?.current as? BitmapDrawable
            assertNotNull("$name $key was not installed on its native view", actual)
            assertTrue("$name $key uses the wrong material", expected.sameAs(actual!!.bitmap))
        }

        // View.tree() skips the engine's layers, which hold the decorations.
        private fun decorationLayers(): List<DecorationLayerView> {
            fun View.all(): Sequence<View> = sequence {
                yield(this@all)
                if (this@all is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).all())
            }
            return activity.window.decorView.all().filterIsInstance<DecorationLayerView>().filter(View::isShown).toList()
        }

        private fun settle(page: String) {
            repeat(3) {
                val decor = activity.window.decorView
                decor.measure(View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, 420, 840)
                decor.viewTreeObserver.dispatchOnGlobalLayout()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            }
            assertEquals(page, ctx.pages.page(activity).key)
        }

        override fun close() {
            controller.pause().stop().destroy()
            if (::ctx.isInitialized) ctx.themes.close()
        }

        private fun FrameLayout.place(child: View, height: Int, top: Int) {
            addView(child, FrameLayout.LayoutParams(-1, height).apply { topMargin = top })
        }

        private fun FrameLayout.makeIcon(label: String): ImageView = ImageView(context).apply {
            contentDescription = label
            setImageDrawable(ColorDrawable(Color.GREEN))
            addViewTo(this@makeIcon)
        }

        private fun ImageView.addViewTo(host: FrameLayout) = host.addView(this, FrameLayout.LayoutParams(40, 40))

        private fun View.scenes(): Sequence<BackgroundLayerView> = sequence {
            if (this@scenes is BackgroundLayerView) yield(this@scenes)
            if (this@scenes is ViewGroup) for (index in 0 until childCount) yieldAll(getChildAt(index).scenes())
        }
    }

    private class Backend(private val files: File) : HookBackend {
        val hooks = mutableMapOf<Executable, HookCallbacks>()
        var settings = EngineSettings()
        override val config = object : ConfigSource {
            override fun settings() = this@Backend.settings
            override fun openBundle(name: String) = QqBenchFileDescriptor.open(files.resolve(name))
            override fun openAdaptation(name: String): ParcelFileDescriptor? = null
            override fun listen(onChanged: () -> Unit) = AutoCloseable {}
        }

        override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
            hooks[member] = callbacks
            return AutoCloseable { hooks.remove(member, callbacks) }
        }

        override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? =
            (member as Method).invoke(receiver, *args)

        override fun log(message: String, error: Throwable?) {
            if (error != null) throw AssertionError(message, error)
        }
    }
}
