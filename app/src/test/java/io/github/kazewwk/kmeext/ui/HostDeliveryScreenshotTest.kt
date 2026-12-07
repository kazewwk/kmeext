package io.github.kazewwk.kmeext.ui

import android.app.Application
import android.app.Instrumentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.tencent.mobileqq.activity.ChatActivity
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import io.github.kazewwk.kmeext.adapter.qq.QqAdapter
import io.github.kazewwk.kmeext.engine.AdaptationCache
import io.github.kazewwk.kmeext.engine.AdaptationIdentity
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.Engine
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.FinderMatches
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.FinderSpec
import io.github.kazewwk.kmeext.engine.HookBackend
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.HostAdapter
import androidx.compose.ui.graphics.Color as ComposeColor
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.fake.FakeKmeextManager
import io.github.kazewwk.kmeext.ui.studio.PanelContext
import io.github.kazewwk.kmeext.ui.studio.StudioState
import io.github.kazewwk.kmeext.ui.studio.hex
import io.github.kazewwk.kmeext.ui.studio.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.MixProfile
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import java.util.UUID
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
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = HostDeliveryScreenshotTest.QqApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostDeliveryScreenshotTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun qqLight() = render(dark = false)
    @Test fun qqDark() = render(dark = true)

    private fun render(dark: Boolean) {
        val bundle = temporary.newFile("b-1.kxbundle")
        val app = RuntimeEnvironment.getApplication()
        val surface = if (dark) "#161618" else "#F0F0F2"
        val nativeBubble = if (dark) "#5E334A" else "#F2C1D0"
        val ink = if (dark) "#EBE9ED" else "#17151B"
        val theme = LoadedTheme.load(MemoryThemeSource(mapOf(
            "manifest.json" to """{"format":1,"id":"fixture.chat","name":"Chat test","version":"1.0.0","kind":"base","targets":["qq"]}""".toByteArray(),
            "theme.json" to """
                {"surfaces":{"chat":{"transparent":true,"background":"$surface"}},
                 "components":{"bubble":{"self":{"background":"$nativeBubble","radius":14,"textColor":"#101010"},
                 "peer":{"background":"#FFF0F4","radius":14,"textColor":"#17151B"}}}}
            """.trimIndent().toByteArray(),
        )))
        val scope = CoroutineScope(Dispatchers.Main)
        val overrides = try {
            val state = StudioState(Json.parseToJsonElement("{}").jsonObject, FakeKmeextManager().scheme, scope)
            val editor = PanelContext(state, state.overrides, HostApp.QQ, { _, _ -> }, { _, _, _ -> })
            editor.setBubbleFill("self", json(hex(ComposeColor(0xFF30A46C))))
            state.overrides
        } finally {
            scope.cancel()
        }
        BundleWriter.write(ThemeResolver(InMemoryThemeRepository(listOf(theme))).resolve(
            MixProfile("Chat test", theme.id, overrides = overrides),
        ), bundle.toPath(), bundleVersion = 1)

        val backend = Backend(bundle)
        val qq = QqAdapter()
        val rowBind = RowBinder::class.java.getMethod("handleUIState")
        lateinit var engine: EngineContext
        val adapter = object : HostAdapter by qq {
            override val finders = emptyList<FinderSpec>()
            override fun isDark(activity: android.app.Activity) = dark
            override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
                engine = ctx
                val descriptors = mapOf("qq.bubble.bind" to rowBind, "qq.bubble.item" to RowBinder::class.java.getMethod("item"))
                    .mapValues { (_, method) -> method.descriptor() }
                val identity = AdaptationIdentity(packageName, 17090, 0, 0, "", finderSetVersion, Engine.KMEEXT_VERSION)
                qq.installHostHooks(ctx, AdaptationCache(identity, FinderMatches(descriptors, emptyMap())).restore(
                    qq.finders, ctx.hostClassLoader,
                ))
            }
        }
        Engine.start(adapter, app, backend)
        val created = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        backend.hooks.getValue(created).after!!.invoke(HookCall(null, arrayOf(app)), null)
        val controller = Robolectric.buildActivity(ChatActivity::class.java).create()
        val host = controller.get()
        fun dp(value: Int) = (host.resources.displayMetrics.density * value).roundToInt()
        fun text(value: String, color: String = ink, size: Float = 16f) = TextView(host).apply {
            text = value
            textSize = size
            setTextColor(Color.parseColor(color))
            gravity = Gravity.CENTER
        }
        val root = FrameLayout(host).apply { setBackgroundColor(Color.parseColor(surface)) }
        val stack = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stack, FrameLayout.LayoutParams(-1, -1))
        // QQ 17090 r/i/a71.xml uses a full-width 50dp title. r/i/f0a.xml
        // describes a full-width 56dp-minimum composer row with 8dp vertical padding.
        val title = AIOTitleRelativeLayout(host)
        title.addView(text("‹", size = 25f), android.widget.RelativeLayout.LayoutParams(dp(48), -1))
        title.addView(text("设计小组"), android.widget.RelativeLayout.LayoutParams(-1, -1).apply { marginStart = dp(48); marginEnd = dp(48) })
        title.addView(text("⋯", size = 22f), android.widget.RelativeLayout.LayoutParams(dp(48), -1).apply {
            addRule(android.widget.RelativeLayout.ALIGN_PARENT_END)
        })
        stack.addView(title, LinearLayout.LayoutParams(-1, dp(50)))
        val messages = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        stack.addView(messages, LinearLayout.LayoutParams(-1, 0, 1f))
        val composer = LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(text("＋", size = 22f), LinearLayout.LayoutParams(dp(46), -1))
            addView(text("输入消息").apply {
                background = fill(if (dark) "#27272B" else "#FFFFFF", dp(12))
            }, LinearLayout.LayoutParams(0, -1, 1f))
            addView(text("发送"), LinearLayout.LayoutParams(dp(56), -1))
        }
        stack.addView(composer, LinearLayout.LayoutParams(-1, dp(56)))
        messages.addView(text("10:42", size = 12f), LinearLayout.LayoutParams(-1, dp(40)))
        val bubbles = listOf(
            "周末去看展吗？" to false, "好呀，周六下午见！" to true,
            "那我发你集合地点。" to false, "收到，到时见。" to true,
        ).map { (message, self) ->
            val row = FrameLayout(host)
            val bubble = BubbleLayoutCompatPress(host).apply { background = fill(nativeBubble, dp(14)) }
            val label = AIOMsgTextView(host).apply {
                text = message
                gravity = Gravity.CENTER
                textSize = 16f
                setTextColor(Color.parseColor(ink))
            }
            bubble.addView(label, FrameLayout.LayoutParams(-1, -1))
            row.addView(bubble, FrameLayout.LayoutParams(dp(174), dp(44), if (self) Gravity.END else Gravity.START))
            messages.addView(row, LinearLayout.LayoutParams(-1, dp(62)))
            Triple(row, bubble, self)
        }
        host.setContentView(root)
        controller.start().resume().visible()
        val decor = host.window.decorView
        val width = dp(411)
        val height = dp(891)
        fun layout() {
            decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, width, height)
        }
        layout()
        shadowOf(Looper.getMainLooper()).idle()
        val bind = backend.hooks.getValue(rowBind).after!!
        for ((row, _, self) in bubbles) bind(HookCall(RowBinder(row, self), emptyArray()), null)
        layout()
        val output = File("build/screenshots/qq-chat-sakura-${if (dark) "dark" else "light"}.png")
        output.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            decor.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val selfBubble = bubbles.first { it.third }.second
            val xy = IntArray(2).also(selfBubble::getLocationInWindow)
            assertEquals(Color.parseColor("#30A46C"), bitmap.getPixel(xy[0] + dp(16), xy[1] + dp(16)))
            assertEquals(Color.parseColor("#101010"), (selfBubble.getChildAt(0) as TextView).currentTextColor)
            assertQuery(app, backend, engine, dark)
            controller.pause().stop()
            val diagnostic = query(app)?.getBundle("diagnostic")!!
            assertEquals("chat", diagnostic.getString("page"))
            assertFalse(diagnostic.getBoolean("foreground"))
        } finally {
            bitmap.recycle()
            controller.destroy()
        }
    }

    @Suppress("DEPRECATION")
    private fun assertQuery(app: Application, backend: Backend, engine: EngineContext, dark: Boolean) {
        val main = shadowOf(Looper.getMainLooper())
        shadowOf(app).grantPermissions("io.github.kazewwk.kmeext.permission.HOST_QUERY")
        engine.backend.log("Kmeext QQ skipped styling the chat input bar because its bounds could not be verified")
        io.github.kazewwk.kmeext.render.RenderLog.d("hidden debug message")
        val response = requireNotNull(query(app))
        val diagnostic = response.getBundle("diagnostic")!!
        assertEquals("chat", diagnostic.getString("page"))
        assertEquals(if (dark) "dark" else "light", diagnostic.getString("view"))
        val layers = diagnostic.getParcelableArrayList<Bundle>("layers").orEmpty()
        assertTrue(layers.any { it.getString("key") == "background" && it.getBoolean("mounted") && it.getInt("width") > 0 })
        assertTrue(diagnostic.getStringArrayList("skips")!!.any { "chat input bar" in it })
        val logs = response.getParcelableArrayList<Bundle>("logs").orEmpty().mapNotNull { it.getString("message") }
        assertTrue(logs.any { "chat input bar" in it })
        assertTrue(logs.any { "loaded theme bundle" in it })
        assertFalse(logs.any { "hidden debug message" in it })
        backend.change("hostQueryEnabled" to false)
        main.idle()
        assertNull(query(app))
        backend.change("hostQueryEnabled" to true, "verbose" to true)
        main.idle()
        io.github.kazewwk.kmeext.render.RenderLog.d("visible debug message")
        val debug = query(app)!!.getParcelableArrayList<Bundle>("logs").orEmpty()
        assertTrue(debug.any { it.getString("message") == "visible debug message" && it.getString("level") == "debug" })
    }

    private fun query(app: Application): Bundle? {
        val action = "io.github.kazewwk.kmeext.action.QUERY_HOST"
        val registration = shadowOf(app).registeredReceivers.singleOrNull { it.intentFilter.hasAction(action) }
            ?: return null
        assertEquals("io.github.kazewwk.kmeext.permission.HOST_QUERY", registration.broadcastPermission)
        val requestId = UUID.randomUUID().toString()
        val request = Intent(action).setPackage(app.packageName)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY).putExtra("requestId", requestId)
        // Native graphics runs inside the manager's Robolectric package, while the test app reports
        // QQ's package to the engine. Exercise the actual registered receiver with an ordered result.
        // HostQueryTest covers delivery through Robolectric's broadcast dispatcher separately.
        val receiver = registration.broadcastReceiver
        val pending = ReflectionHelpers.callStaticMethod<BroadcastReceiver.PendingResult>(
            ShadowBroadcastPendingResult::class.java, "create",
            ClassParameter.from(Integer.TYPE, 0),
            ClassParameter.from(String::class.java, null),
            ClassParameter.from(Bundle::class.java, null),
            ClassParameter.from(java.lang.Boolean.TYPE, true),
        )
        ReflectionHelpers.callInstanceMethod<Unit>(
            receiver, "setPendingResult", ClassParameter.from(BroadcastReceiver.PendingResult::class.java, pending),
        )
        receiver.onReceive(app, request)
        assertEquals(1, receiver.resultCode)
        return receiver.getResultExtras(false)?.also { assertEquals(requestId, it.getString("requestId")) }
    }

    private fun fill(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = radius.toFloat()
    }

    class QqApplication : Application() {
        override fun getPackageName() = "com.tencent.mobileqq"
    }

    class BubbleLayoutCompatPress(context: Context) : FrameLayout(context)
    class AIOMsgTextView(context: Context) : TextView(context)
    class Message(private val self: Boolean) { fun isSelf() = self }
    class RowBinder(private val row: View, private val self: Boolean) {
        fun getHostView() = row
        fun handleUIState() {}
        fun item() = Message(self)
    }

    private class Backend(private val bundle: File) : HookBackend {
        val hooks = mutableMapOf<Executable, HookCallbacks>()
        private val preferences = mutableMapOf<String, Any>("bundle" to bundle.name, "bundleVersion" to 1)
        private var preferenceListener: (() -> Unit)? = null

        fun change(vararg values: Pair<String, Any>) {
            preferences.putAll(values)
            preferenceListener?.invoke()
        }

        override val config = object : ConfigSource {
            override fun settings() = EngineSettings.from(preferences, "com.tencent.mobileqq")
            override fun openBundle(name: String) = ParcelFileDescriptor.open(bundle, ParcelFileDescriptor.MODE_READ_ONLY)
            override fun openAdaptation(name: String): ParcelFileDescriptor? = null
            override fun listen(onChanged: () -> Unit): AutoCloseable {
                preferenceListener = onChanged
                return AutoCloseable { preferenceListener = null }
            }
        }
        override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
            hooks[member] = callbacks
            return AutoCloseable { hooks.remove(member, callbacks) }
        }
        override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? =
            (member as Method).invoke(receiver, *args)
        override fun log(message: String, error: Throwable?) = Unit
    }

    private fun Method.descriptor() = "L${declaringClass.name.replace('.', '/')};->$name()" +
        if (returnType == Void.TYPE) "V" else "L${returnType.name.replace('.', '/')};"
}
