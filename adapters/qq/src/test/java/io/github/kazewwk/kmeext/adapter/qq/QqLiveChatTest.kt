package io.github.kazewwk.kmeext.adapter.qq

import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.mobileqq.activity.ChatActivity
import com.tencent.mobileqq.aio.input.edit.AIOEditText
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import com.tencent.qqnt.aio.shortcutbar.PanelIconLinearLayout
import com.tencent.qui.quiblurview.QQBlurViewWrapper
import io.github.kazewwk.kmeext.engine.AdaptationCache
import io.github.kazewwk.kmeext.engine.AdaptationIdentity
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.Engine
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.FinderMatches
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.HookBackend
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.engine.SafeMode
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import org.junit.Assert.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = QqLiveChatTest.QqApplication::class, qualifiers = "w400dp-h1000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QqLiveChatTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun newSnapshotsRestyleOpenChatWithNoHostRowBindOrNavigation() {
        val old = bundle(1, "112233", "445566", "aabbcc", "123456")
        val next = bundle(2, "221144", "664455", "ccbbdd", "654321")
        val third = bundle(3, "335577", "557799", "bbddff", "778899")
        val host = start(old)
        val row = FrameLayout(host.activity)
        val bubble = BubbleLayoutCompatPress(host.activity)
        host.list.addView(row, FrameLayout.LayoutParams(-1, 80))
        row.addView(bubble, FrameLayout.LayoutParams(120, 80))
        host.layout()
        host.backend.hooks.getValue(ROW_BIND).after!!.invoke(HookCall(RowBinder(row), emptyArray()), null)
        assertChatColors(host, bubble, "#112233", "#445566", "#aabbcc", "#123456")

        // Exercise the real snapshot publication and window refresh synchronously. QQ keeps the same View instances.
        host.engine.themes.loadInitial(next)
        host.layout()
        assertChatColors(host, bubble, "#221144", "#664455", "#ccbbdd", "#654321")

        host.engine.themes.loadInitial(third)
        host.layout()
        assertChatColors(host, bubble, "#335577", "#557799", "#bbddff", "#778899")
    }

    @Test fun peerSelfAndTipsUseSeparateStylesOnNativeTemplateViews() {
        val host = start(bundle(1, "112233", "445566", "aabbcc", "123456"))
        val afterBind = host.backend.hooks.getValue(ROW_BIND).after!!
        val peer = BubbleLayoutCompatPress(host.activity)
        val self = BubbleLayoutCompatPress(host.activity)
        for ((view, isSelf) in listOf(peer to false, self to true)) {
            val row = FrameLayout(host.activity)
            host.list.addView(row, FrameLayout.LayoutParams(-1, 65))
            row.addView(view, FrameLayout.LayoutParams(120, 60))
            host.layout()
            afterBind(HookCall(RowBinder(row, isSelf), emptyArray()), null)
        }
        val tips = FrameLayout(host.activity).apply {
            setBackgroundColor(0xff112233.toInt())
            addView(TextView(context).apply { text = "系统消息" })
        }
        val template = host.backend.hooks.getValue(MAKE_TIPS).after!!
        template(HookCall(null, emptyArray()), tips)
        host.list.addView(tips, FrameLayout.LayoutParams(-1, 55).apply { setMargins(3, 0, 5, 0) })
        host.layout()
        fun colorOf(view: View): Int {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            return try {
                view.draw(Canvas(bitmap))
                bitmap.getPixel(view.width / 2, view.height / 2)
            } finally {
                bitmap.recycle()
            }
        }
        assertEquals(Color.parseColor("#123456"), colorOf(peer))
        assertEquals(Color.parseColor("#226699"), colorOf(self))
        assertEquals(Color.parseColor("#112233"), (tips.background as android.graphics.drawable.ColorDrawable).color)
        val tipMargins = tips.layoutParams as ViewGroup.MarginLayoutParams
        val inset = (20f * tips.resources.displayMetrics.density).toInt()
        assertEquals(inset + 3, tipMargins.leftMargin)
        assertEquals(inset + 5, tipMargins.rightMargin)
    }

    @Test fun longPressUsesTheRealNinePatchAndRecyclingClearsForwardedState() {
        val bundle = bundle(4, "112233", "445566", "aabbcc", "123456", ninePatch = true)
        val host = start(bundle)
        val row = object : FrameLayout(host.activity) {
            override fun dispatchSetPressed(pressed: Boolean) {}
        }.apply { isLongClickable = true }
        val bubble = BubbleLayoutCompatPress(host.activity)
        host.list.addView(row, FrameLayout.LayoutParams(-1, 80))
        row.addView(bubble, FrameLayout.LayoutParams(120, 80))
        host.layout()
        val hooks = host.backend.hooks.getValue(ROW_BIND)
        val binder = RowBinder(row)
        hooks.after!!.invoke(HookCall(binder, emptyArray()), null)
        val image = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            bubble.draw(canvas)
            assertEquals(Color.RED, image.getPixel(60, 40))
            assertEquals(Color.TRANSPARENT, image.getPixel(1, 40))

            row.isPressed = true
            val press = View::class.java.getMethod("setPressed", Boolean::class.javaPrimitiveType)
            host.backend.hooks.getValue(press).after!!.invoke(HookCall(row, arrayOf(true)), null)
            assertTrue(bubble.isPressed)
            bubble.draw(canvas)
            assertEquals(Color.BLUE, image.getPixel(60, 40))

            hooks.before!!.invoke(HookCall(binder, emptyArray()))
            assertFalse(bubble.isPressed)
            assertNull(bubble.background)
        } finally { image.recycle() }
    }

    @Test fun nativeBlurIsSuppressedOnlyOnTheWrapperWithAnInstalledStyle() {
        val host = start(bundle(1, "112233", "445566", "aabbcc", "123456"))
        assertTrue(wrapperHasReplacement(host.composer))
        assertFalse(wrapperHasReplacement(host.unrelatedBlur))

        val beforeSet = host.backend.hooks.getValue(ENABLE_BLUR).before!!
        val composer = HookCall(host.composer, arrayOf(true))
        val unrelated = HookCall(host.unrelatedBlur, arrayOf(true))
        beforeSet(composer)
        beforeSet(unrelated)
        assertEquals(false, composer.args[0])
        assertEquals(true, unrelated.args[0])

        val drawNotification = host.backend.hooks.getValue(DRAW_NOTIFICATION).before!!
        val notification = HookCall(host.notification, arrayOf(null))
        drawNotification(notification)
        assertFalse(notification.returnsEarly)
        host.engine.style(host.activity, Feature.COMPONENTS) { it.components.card(host.notification) }
        val replacedNotification = HookCall(host.notification, arrayOf(null))
        drawNotification(replacedNotification)
        assertTrue(replacedNotification.returnsEarly)

        host.composer.setEnableBlur(false)
        host.engine.themes.loadInitial(EngineSettings())
        host.root.viewTreeObserver.dispatchOnPreDraw()
        assertTrue(host.composer.enabled)
    }

    @Test fun experimentalRevokeHooksOnlyObserveAndRestoreNativePresentation() {
        val app = RuntimeEnvironment.getApplication() as QqApplication
        val packageInfo = PackageInfo().apply {
            packageName = app.packageName
            versionName = "9.3.90"
            setLongVersionCode(17090)
        }
        shadowOf(app.packageManager).installPackage(packageInfo)
        val off = bundle(1, "112233", "445566", "aabbcc", "123456")
        val on = bundle(2, "112233", "445566", "aabbcc", "123456",
            lab = KmeerLab(experimental = KmeerLab.Experimental(antiRevoke = true)))
        val host = start(off)
        val label = TextView(host.activity)
        val sentAt = System.currentTimeMillis() / 1000
        val incoming = SyntheticRecord(listOf(Element(textElement = Payload("原始消息"))), sentAt)
        val revoked = incoming.copy(elements = listOf(Element(grayTipElement = GrayTip(Recall()))), recallTime = 1)
        val component = RevokeComponent(label, SyntheticItem(revoked))
        assertFalse(REVOKE_CAPTURE in host.backend.hooks)
        assertFalse(REVOKE_BIND in host.backend.hooks)
        assertEquals(0, app.observerCount())

        host.engine.themes.loadInitial(on)
        val capture = host.backend.hooks.getValue(REVOKE_CAPTURE)
        val item = SyntheticItem(incoming)
        val call = HookCall(null, arrayOf(null, incoming, false))
        assertSame(item, capture.after!!.invoke(call, item))
        assertSame(incoming, call.args[1])
        assertEquals(1, app.observerCount())

        fun bind() {
            val callbacks = host.backend.hooks.getValue(REVOKE_BIND)
            val bindCall = HookCall(component, emptyArray())
            callbacks.before!!.invoke(bindCall)
            assertFalse(bindCall.returnsEarly)
            component.bind()
            callbacks.after!!.invoke(bindCall, null)
        }

        bind()
        assertEquals("原始消息\n对方尝试撤回了一条消息", label.text.toString())
        assertEquals("原始消息", incoming.elements.single().textElement?.content)
        assertEquals(1L, revoked.recallTime)

        app.changeAccount("u_other")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("QQ 原生撤回提示", label.text.toString())
        assertEquals(1, app.observerCount())
        bind()
        assertEquals("QQ 原生撤回提示", label.text.toString())

        host.engine.features.mode = SafeMode.Level.REDUCED
        host.engine.themes.loadInitial(off)
        assertFalse(REVOKE_CAPTURE in host.backend.hooks)
        assertFalse(REVOKE_BIND in host.backend.hooks)
        assertEquals(0, app.observerCount())
    }

    private fun assertChatColors(host: Chat, bubble: View, title: String, input: String, wallpaper: String, message: String) {
        assertEquals(Color.parseColor(title), (host.title.background as GradientDrawable).color!!.defaultColor)
        assertEquals(Color.parseColor(input), (host.composer.background as GradientDrawable).color!!.defaultColor)
        val scene = host.activity.window.decorView.treeIncludingWallpaper().single()
        val pixels = Bitmap.createBitmap(360, 700, Bitmap.Config.ARGB_8888)
        try {
            scene.draw(Canvas(pixels))
            assertEquals(Color.parseColor(wallpaper), pixels.getPixel(180, 300))
            bubble.draw(Canvas(pixels))
            assertEquals(Color.parseColor(message), pixels.getPixel(60, 40))
        } finally {
            pixels.recycle()
        }
    }

    private fun View.treeIncludingWallpaper(): Sequence<BackgroundLayerView> = sequence {
        if (this@treeIncludingWallpaper is BackgroundLayerView) yield(this@treeIncludingWallpaper)
        if (this@treeIncludingWallpaper is ViewGroup) for (i in 0 until childCount) {
            yieldAll(getChildAt(i).treeIncludingWallpaper())
        }
    }

    private fun start(initial: EngineSettings): Chat {
        val app = RuntimeEnvironment.getApplication()
        val backend = Backend(temp.root, initial)
        val qq = QqAdapter()
        lateinit var engine: EngineContext
        val adapter = object : HostAdapter by qq {
            override val finders = emptyList<io.github.kazewwk.kmeext.engine.FinderSpec>()
            override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
                engine = ctx
                val descriptors = mapOf(
                    "qq.bubble.bind" to ROW_BIND,
                    "qq.aio.templateTips" to MAKE_TIPS,
                    "qq.bubble.item" to RowBinder::class.java.getMethod("item"),
                    "qq.skin.blur" to ENABLE_BLUR,
                    "qq.skin.blurEnabled" to QQBlurViewWrapper::class.java.getMethod("getEnabled"),
                    "qq.aio.notifyBlur" to DRAW_NOTIFICATION,
                    "qq.revoke.capture" to REVOKE_CAPTURE,
                    "qq.revoke.bind" to REVOKE_BIND,
                    "qq.revoke.label" to RevokeComponent::class.java.getMethod("label"),
                    "qq.revoke.item" to RevokeComponent::class.java.getMethod("item"),
                ).mapValues { (_, method) -> method.descriptor() }
                val identity = AdaptationIdentity(packageName, 0, 0, 0, "", finderSetVersion, Engine.KMEEXT_VERSION)
                val matches = FinderMatches(descriptors, emptyMap())
                qq.installHostHooks(ctx, AdaptationCache(identity, matches).restore(qq.finders, ctx.hostClassLoader))
            }
        }
        Engine.start(adapter, app, backend)
        val created = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
        backend.hooks.getValue(created).after!!.invoke(HookCall(null, arrayOf(app)), null)

        val controller = Robolectric.buildActivity(ChatActivity::class.java).create()
        val chat = Chat(controller.get(), backend, engine)
        controller.start().resume().visible()
        chat.layout()
        shadowOf(Looper.getMainLooper()).idle()
        chat.layout()
        return chat
    }

    private fun bundle(version: Long, title: String, input: String, wallpaper: String, bubble: String,
                       ninePatch: Boolean = false, lab: KmeerLab = KmeerLab()): EngineSettings {
        val themeDir = temp.newFolder("version-$version")
        themeDir.resolve("manifest.json").writeText(
            """{"format":1,"id":"test.qq","name":"QQ test","version":"1.0.0","kind":"base","targets":["qq"]}""",
        )
        val fill = if (ninePatch) {
            val dir = themeDir.resolve("assets").apply { mkdir() }
            guidePatch(dir.resolve("peer.png"), Color.RED)
            guidePatch(dir.resolve("peer-pressed.png"), Color.BLUE)
            """"image":"assets/peer.png","pressedImage":"assets/peer-pressed.png","autoNinePatch":true,"drawableInset":[8,0,0,0]"""
        } else """"background":"#$bubble","radius":0"""
        themeDir.resolve("theme.json").writeText("""
            {"surfaces":{"chat":{"background":"#$wallpaper","transparent":true}},
             "components":{"titleBar":{"background":"#$title"},"inputBar":{"background":"#$input"},
             "card":{"background":"#345678"},
             "bubble":{"peer":{$fill},"self":{"background":"#226699","radius":0}},
             "chatTips":{"newMessage":{"background":"#553311"}}}}
        """.trimIndent())
        val file = temp.root.resolve("b-$version.kxbundle")
        ThemeSource.open(themeDir.toPath()).use { source ->
            val theme = LoadedTheme.load(source)
            BundleWriter.write(ThemeResolver(InMemoryThemeRepository(listOf(theme))).resolve(theme.manifest.id),
                file.toPath(), bundleVersion = version, kmeerLab = lab)
        }
        return EngineSettings(bundle = file.name, bundleVersion = version)
    }

    private fun guidePatch(file: File, fill: Int) {
        val size = 16
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            for (x in 1 until size - 1) for (y in 1 until size - 1) image.setPixel(x, y, fill)
            for (i in 4..11) {
                image.setPixel(i, 0, Color.BLACK)
                image.setPixel(0, i, Color.BLACK)
            }
            file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
    }

    private class Chat(val activity: ChatActivity, val backend: Backend, val engine: EngineContext) {
        val root = FrameLayout(activity).also(activity::setContentView)
        val title = AIOTitleRelativeLayout(activity).apply { place(root, 60, 0) }
        val unrelatedBlur = QQBlurViewWrapper(activity).apply { place(title, 60, 0) }
        val list = AIORefreshLayout(activity).apply { place(root, 520, 60) }
        val composer = QQBlurViewWrapper(activity).apply { place(root, 100, 580) }
        val notification = FakeNotification(activity).apply { place(root, 30, 90) }
        init {
            AIOEditText(activity).place(composer, 50, 0)
            PanelIconLinearLayout(activity).place(composer, 50, 50)
        }

        fun layout() {
            val decor = activity.window.decorView
            decor.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, 360, 800)
        }

        private fun View.place(parent: FrameLayout, height: Int, top: Int) {
            parent.addView(this, FrameLayout.LayoutParams(-1, height).apply { topMargin = top })
        }
    }

    class QqApplication : mqq.app.MobileQQ() {
        override fun getPackageName() = "com.tencent.mobileqq"
    }

    class BubbleLayoutCompatPress(context: Context) : View(context)

    class Message(private val self: Boolean) {
        fun isSelf() = self
    }

    class RowBinder(private val row: View, private val self: Boolean = false) {
        fun getHostView() = row
        fun handleUIState() {}
        fun item() = Message(self)
    }

    class Templates {
        fun makeTips() {}
    }

    class FakeNotification(context: Context) : View(context) {
        fun drawNative() {}
    }

    private class Backend(private val files: File, initial: EngineSettings) : HookBackend {
        val hooks = mutableMapOf<Executable, HookCallbacks>()
        override val config = object : ConfigSource {
            override fun settings() = initial
            override fun openBundle(name: String): ParcelFileDescriptor =
                ParcelFileDescriptor.open(files.resolve(name), ParcelFileDescriptor.MODE_READ_ONLY)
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

    data class SyntheticRecord(val elements: List<Element>, val msgTime: Long, val recallTime: Long = 0) {
        fun getSenderUid() = "u_peer"
        fun getPeerUid() = "u_peer"
        fun getChatType() = 1
        fun getMsgId() = 17L
        fun getMsgSeq() = 81L
    }

    data class Element(val textElement: Payload? = null, val grayTipElement: GrayTip? = null) {
        fun getElementType() = if (textElement == null) 8 else 1
    }

    data class Payload(val content: String)
    data class GrayTip(val revokeElement: Recall)
    class Recall {
        fun getOperatorUid() = "u_peer"
        fun getOrigMsgSenderUid() = "u_peer"
        fun getIsSelfOperate() = false
    }

    class SyntheticItem(val msgRecord: SyntheticRecord)
    class Converter {
        fun capture(owner: Any?, record: SyntheticRecord, filter: Boolean) = SyntheticItem(record)
    }

    class RevokeComponent(private val text: TextView, private val item: SyntheticItem) {
        fun bind() { text.text = "QQ 原生撤回提示" }
        fun label() = text
        fun item() = item
    }

    companion object {
        private val MAKE_TIPS = Templates::class.java.getMethod("makeTips")
        private val REVOKE_CAPTURE = Converter::class.java.getMethod("capture", Any::class.java,
            SyntheticRecord::class.java, Boolean::class.javaPrimitiveType)
        private val REVOKE_BIND = RevokeComponent::class.java.getMethod("bind")
        private val ROW_BIND = RowBinder::class.java.getMethod("handleUIState")
        private val ENABLE_BLUR = QQBlurViewWrapper::class.java.getMethod("setEnableBlur", Boolean::class.javaPrimitiveType)
        private val DRAW_NOTIFICATION = FakeNotification::class.java.getMethod("drawNative")

        private fun Method.descriptor(): String = "${declaringClass.descriptor()}->$name" +
            parameterTypes.joinToString(separator = "", prefix = "(", postfix = ")") { it.descriptor() } + returnType.descriptor()

        private fun Class<*>.descriptor(): String = when (this) {
            Void.TYPE -> "V"
            Boolean::class.javaPrimitiveType -> "Z"
            else -> "L${name.replace('.', '/')};"
        }
    }
}
