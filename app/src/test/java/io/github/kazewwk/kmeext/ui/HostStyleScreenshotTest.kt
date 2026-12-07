package io.github.kazewwk.kmeext.ui

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.mm.ui.chatting.view.MMChattingListView
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import com.tencent.qqnt.chats.view.ClipSkinnableRecycleView
import com.tencent.qqnt.widget.SwipeMenuLayout
import io.github.kazewwk.kmeext.adapter.qq.QqAdapter
import io.github.kazewwk.kmeext.adapter.wechat.WechatAdapter
import io.github.kazewwk.kmeext.engine.*
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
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
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HostStyleScreenshotTest.HostApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostStyleScreenshotTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun qqMikuList() = render("qq-list-miku-light", "初音", "无漂浮", dark = false, chat = false)
    @Test fun qqMikuChat() = render("qq-chat-miku-light", "初音", "无漂浮", dark = false, chat = true)
    @Test fun wechatMikuChat() = render("wechat-chat-miku-dark", "初音", "无漂浮", dark = true, chat = true)
    @Test fun qqMarisaChat() = render("qq-chat-marisa-dark", "魔理沙", null, dark = true, chat = true)

    private fun render(name: String, sample: String, variant: String?, dark: Boolean, chat: Boolean) {
        val samples = System.getenv("KMEEXT_KMEER_SAMPLES")
        val converted = System.getenv("KMEEXT_STYLE_VARIANTS")
        assumeTrue(!samples.isNullOrBlank() && !converted.isNullOrBlank())
        val directories = File(checkNotNull(converted)).listFiles().orEmpty()
        val input = directories.single { it.name.startsWith(sample) }
        val basisDirectory = directories.firstOrNull { it.name == "bases" } ?: File(converted)
        val bases = basisDirectory.listFiles().orEmpty().filter { it.name.startsWith("kmeer.compat.") }.ifEmpty {
            File("../themes").listFiles().orEmpty().filter { it.name.startsWith("kmeer.compat.") }
        }
        val variants = input.listFiles().orEmpty().filter(File::isDirectory).sortedBy(File::getName).map { LoadedTheme.load(it.toPath()) }
        val theme = variants.first { variant == null || it.manifest.name().contains(variant) }
        val themes = bases.map { LoadedTheme.load(it.toPath()) }
        val file = temp.root.resolve("b-1.kxbundle")
        try {
            BundleWriter.write(ThemeResolver(InMemoryThemeRepository(themes + theme)).resolve(theme), file.toPath(), bundleVersion = 1)
        } finally {
            (themes + variants).forEach { it.source.close() }
        }

        val page = if (chat) "chat" else "main"
        val native = if (name.startsWith("qq")) QqAdapter() else WechatAdapter()
        val wechat = native is WechatAdapter
        val app = RuntimeEnvironment.getApplication() as HostApplication
        app.host = native.packageName
        lateinit var engine: EngineContext
        val bind = Binding::class.java.getMethod("bind", View::class.java)
        val adapter = object : HostAdapter by native {
            override val finders = emptyList<FinderSpec>()
            override val pages = PageRules(listOf(PageRule(page)))
            override fun isDark(activity: Activity) = dark
            override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
                engine = ctx
                val descriptors = if (wechat) emptyMap() else mapOf(
                    "qq.list.itemLayout" to "L${Binding::class.java.name.replace('.', '/')};->bind(Landroid/view/View;)Landroid/view/View;",
                )
                val identity = AdaptationIdentity(packageName, 0, 0, 0, "", finderSetVersion, Engine.KMEEXT_VERSION)
                native.installHostHooks(ctx, AdaptationCache(identity, FinderMatches(descriptors, emptyMap()))
                    .restore(native.finders, ctx.hostClassLoader))
            }
        }
        val backend = Backend(file)
        Engine.start(adapter, app, backend)
        val created = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        backend.hooks.getValue(created).after!!.invoke(HookCall(null, arrayOf(app)), null)
        val controller = Robolectric.buildActivity(HostActivity::class.java).create()
        val activity = controller.get()
        val density = activity.resources.displayMetrics.density.toInt()
        fun dp(value: Int) = value * density
        val chrome = if (dark) Color.rgb(17, 17, 17) else Color.rgb(255, 245, 245)
        val nativeBackground = if (dark) Color.rgb(17, 17, 17) else Color.rgb(240, 240, 242)
        val root = FrameLayout(activity).also(activity::setContentView)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        val title = (if (wechat) Toolbar(activity) else AIOTitleRelativeLayout(activity)).apply {
            setBackgroundColor(chrome)
            addView(label(activity, if (chat) "    ‹    Weekend plans" else "    Messages", 16f, dark), -1, -1)
        }
        column.addView(title, -1, dp(56))
        val content = when {
            wechat -> MMChattingListView(activity)
            chat -> AIORefreshLayout(activity)
            else -> ClipSkinnableRecycleView(activity)
        }
        content.setBackgroundColor(nativeBackground)
        column.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        val messages = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (chat) setPadding(dp(12), dp(45), dp(12), 0)
        }
        content.addView(messages, FrameLayout.LayoutParams(-1, -1))
        val rows = mutableListOf<SwipeMenuLayout>()
        val peer = label(activity, "  Meet at the station?", 16f, dark)
        val self = label(activity, "  See you at three.  ", 16f, dark)
        listOf(peer, self).forEach { it.minHeight = dp(46) }
        if (chat) {
            messages.addView(label(activity, "14:26", 12f, dark).apply { gravity = Gravity.CENTER }, -1, dp(32))
            messages.addView(peer, LinearLayout.LayoutParams(dp(190), -2).apply { bottomMargin = dp(20) })
            messages.addView(self, LinearLayout.LayoutParams(dp(180), -2).apply { gravity = Gravity.END })
        } else for ((i, person) in listOf("Design group", "Weekend plans", "Sam", "Reading club", "Alex", "Priya").withIndex()) {
            val row = SwipeMenuLayout(activity)
            val avatar = AvatarImageView(activity).apply {
                setImageBitmap(Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(listOf(0xff7c778e, 0xff625286, 0xff287d81)[i % 3].toInt())
                })
            }
            row.addView(avatar, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER_VERTICAL).apply { leftMargin = dp(12) })
            row.addView(label(activity, person, 16f, dark), FrameLayout.LayoutParams(-1, dp(34)).apply { leftMargin = dp(70) })
            row.addView(label(activity, if (i == 0) "Pinned" else "See you there", 13f, dark).apply {
                if (i == 0) setPadding(dp(6), 0, dp(6), 0)
            }, FrameLayout.LayoutParams(-2, dp(if (i == 0) 20 else 28)).apply {
                leftMargin = dp(70); topMargin = dp(28)
            })
            messages.addView(row, -1, dp(68))
            rows += row
        }
        val navigation = label(activity, if (chat) "  ＋       Type a message                         Send" else "    Messages        Contacts        Discover         Me", 15f, dark)
        navigation.setBackgroundColor(chrome)
        navigation.isClickable = true
        column.addView(navigation, -1, dp(if (chat) 58 else 54))

        fun layout() = activity.window.decorView.run {
            measure(View.MeasureSpec.makeMeasureSpec(dp(411), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(891), View.MeasureSpec.EXACTLY))
            layout(0, 0, dp(411), dp(891))
        }
        try {
            controller.start().resume().visible()
            layout()
            shadowOf(Looper.getMainLooper()).idle()
            engine.decorate(activity)
            val phase = System.getenv("KMEEXT_STYLE_SHOT_PHASE") ?: "after"
            val decor = activity.window.decorView
            val looper = shadowOf(Looper.getMainLooper())
            assertNotNull(engine.theme(activity))
            // BackgroundLayerView decodes on the render I/O executor before posting pixels to main.
            // Wait for a varied patch inside the artwork so a blank frame cannot pass the sample.
            if (phase == "after" || !wechat) {
                val probe = Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)
                try {
                    var ready = false
                    repeat(100) {
                        if (ready) return@repeat
                        looper.idleFor(Duration.ofMillis(16))
                        layout()
                        val canvas = Canvas(probe)
                        canvas.scale(10f / dp(250), 14f / dp(370))
                        canvas.translate(-dp(80).toFloat(), -dp(75).toFloat())
                        decor.draw(canvas)
                        val pixels = IntArray(140)
                        probe.getPixels(pixels, 0, 10, 0, 0, 10, 14)
                        ready = pixels.distinct().size >= 16
                        if (!ready) Thread.sleep(20)
                    }
                    assertTrue("Wallpaper did not finish drawing for $name", ready)
                } finally {
                    probe.recycle()
                }
            } else {
                looper.idleFor(Duration.ofMillis(40))
                layout()
            }
            rows.forEach { backend.hooks.getValue(bind).after!!.invoke(HookCall(Binding(), arrayOf(it.getChildAt(0))), it.getChildAt(0)) }
            if (chat) engine.style(activity, Feature.BUBBLE) {
                it.bubble.apply(peer, false, peer)
                it.bubble.apply(self, true, self)
            }
            layout()
            shadowOf(Looper.getMainLooper()).idle()
            layout()
            assertTrue(navigation.isShown && navigation.isClickable)
            val output = System.getenv("KMEEXT_STYLE_SHOTS") ?: return
            val bitmap = Bitmap.createBitmap(dp(411), dp(891), Bitmap.Config.ARGB_8888)
            try {
                activity.window.decorView.draw(Canvas(bitmap))
                File(output, "$name-$phase.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
        } finally {
            controller.pause().stop().destroy()
            engine.themes.loadInitial(EngineSettings())
        }
    }

    private fun label(activity: Activity, label: String, size: Float, dark: Boolean) = TextView(activity).apply {
        text = label
        textSize = size
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(if (dark) Color.WHITE else Color.rgb(32, 33, 36))
    }

    class HostApplication : Application() {
        var host = "com.tencent.mobileqq"
        override fun getPackageName() = host
    }

    class HostActivity : Activity() {
        override fun onCreate(state: android.os.Bundle?) {
            setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            super.onCreate(state)
        }
        override fun getPackageName() = application.packageName
    }

    class AvatarImageView(context: android.content.Context) : ImageView(context)
    class Binding { fun bind(row: View): View = row }

    private class Backend(private val bundle: File) : HookBackend {
        val hooks = mutableMapOf<Executable, HookCallbacks>()
        override val config = object : ConfigSource {
            override fun settings() = EngineSettings(bundle = bundle.name, bundleVersion = 1)
            override fun openBundle(name: String) = ParcelFileDescriptor.open(bundle, ParcelFileDescriptor.MODE_READ_ONLY)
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
            if (error != null) System.err.println("$message: $error")
        }
    }
}
