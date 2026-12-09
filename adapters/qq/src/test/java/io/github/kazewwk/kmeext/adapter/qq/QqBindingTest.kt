package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.AdaptationCache
import io.github.kazewwk.kmeext.engine.AdaptationIdentity
import io.github.kazewwk.kmeext.engine.ColorMapper
import io.github.kazewwk.kmeext.engine.FinderRunner
import io.github.kazewwk.kmeext.engine.FinderType
import io.github.kazewwk.kmeext.engine.HostMode
import io.github.kazewwk.kmeext.engine.PageTracker
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.engine.TransparencyPolicy
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.Tokens
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QqBindingTest {
    private val host by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }

    @Test fun transparentStateListKeepsQqSkinnableClass() {
        // Device 2026-12-09: a plain ColorStateList failed SafeHook's return check three times per cold
        // start and the colour feature was switched off.
        val skinnable = com.tencent.theme.SkinnableColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(0xFF112233.toInt(), 0xFF445566.toInt()),
        ).apply { skinData = "skin" }
        val clear = QqColors.clearStates(skinnable)
        assertSame(com.tencent.theme.SkinnableColorStateList::class.java, clear.javaClass)
        assertEquals(0, clear.defaultColor)
        assertEquals(0, clear.getColorForState(intArrayOf(android.R.attr.state_pressed), Color.RED))
        assertEquals("skin", (clear as com.tencent.theme.SkinnableColorStateList).skinData)
        assertEquals(0, QqColors.clearStates(ColorStateList.valueOf(Color.RED)).defaultColor)
        // A method declared with the base type keeps taking a plain transparent list.
        assertSame(ColorStateList::class.java, QqColors.clearStates(skinnable, ColorStateList::class.java).javaClass)
        assertSame(skinnable.javaClass, QqColors.clearStates(skinnable, skinnable.javaClass).javaClass)
    }

    @Test fun onlyQqMainProcess() {
        val adapter = QqAdapter()
        assertTrue(adapter.wantsProcess("com.tencent.mobileqq"))
        assertFalse(adapter.wantsProcess("com.tencent.mobileqq:MSF"))
        assertFalse(adapter.wantsProcess("com.tencent.mobileqq:tool"))
        assertFalse(adapter.wantsProcess("com.tencent.mm"))
    }

    @Test fun oldAndNewTabTagsResolve() {
        assertEquals("main", QqPages.tab("conversation"))
        assertEquals("main", QqPages.tab("消息"))
        assertEquals("contacts", QqPages.tab("Contacts"))
        assertEquals("contacts", QqPages.tab("联系人"))
        assertEquals("discover", QqPages.tab("leba"))
        assertEquals("discover", QqPages.tab("动态"))
        assertEquals("channel", QqPages.tab(null, "com.tencent.mobileqq.guild.GuildMainFrame"))
        assertNull(QqPages.tab("unknown"))
    }

    @Test fun knownModesRetainHostAccessibility() {
        val adapter = QqAdapter()
        assertEquals(TransparencyPolicy.ALLOW, adapter.transparencyPolicy(HostMode.DEFAULT))
        assertEquals(TransparencyPolicy.DISABLE, adapter.transparencyPolicy(HostMode.SIMPLE))
        assertEquals(TransparencyPolicy.DISABLE, adapter.transparencyPolicy(HostMode.ELDERLY))
        assertEquals(TransparencyPolicy.DISABLE, adapter.transparencyPolicy(HostMode.DYNAMIC_THEME))
        assertEquals(TransparencyPolicy.PREFER_KMEEXT, adapter.transparencyPolicy(HostMode.SUPER_THEME))
    }

    @Test fun backgroundTransparencyLeavesNativeBottomBarAvailable() {
        val selectors = QqPages.transparency.containers.getValue("main")
        assertTrue(selectors.any { it.className == QqPages.TAB_FRAME })
        assertTrue(selectors.any { it.className == QqPages.TAB_HOST })
        assertFalse(selectors.any { it.className == QqPages.TAB_LAYOUT })
        assertTrue(selectors.any { it.className == QqFinders.LIST_BG })
    }

    @Test fun chatTransparencyDoesNotTargetMessageViews() {
        val classes = QqPages.transparency.containers.getValue("chat").mapNotNull { it.className }
        assertTrue("${QqPages.CHAT_ROOT}*" in classes)
        assertTrue(QqPages.CHAT_TITLE in classes)
        assertTrue(QqPages.MORE_PANEL in classes)
        assertFalse(classes.any { it.contains("AIOMsgTextView") || it.contains("BubbleLayout") })
    }

    @Test fun contactsNativeBackgroundsAreTargeted() {
        val ids = QqPages.transparency.containers.getValue("contacts").mapNotNull { it.id }
        assertTrue(ids.containsAll(listOf("b8c", "b8d", "x99")))
    }

    @Test fun scannerCannotMountBackground() {
        val controller = TransparencyController(QqPages.transparency) { null }
        assertEquals(TransparencyController.Mode.OFF,
            controller.mode(PageTracker.Page("excluded", true, true, true, null), true, TransparencyPolicy.PREFER_KMEEXT))
    }

    @Test fun explicitContainerBackgroundRestoresWithoutChangingPadding() {
        val root = FrameLayout(host)
        val card = View(host).also { root.addView(it) }
        val original = ColorDrawable(Color.GREEN)
        card.background = original
        card.setPaddingRelative(3, 5, 7, 11)
        val controller = TransparencyController(QqPages.transparency) { null }
        controller.apply(root, "drawer", listOf(card))
        assertNull(card.background)
        assertEquals(3, card.paddingStart)
        assertEquals(5, card.paddingTop)
        controller.restoreAll()
        assertSame(original, card.background)
        assertEquals(7, card.paddingEnd)
        assertEquals(11, card.paddingBottom)
    }

    @Test fun changedContainerSelectionRestoresOldContainer() {
        val root = FrameLayout(host)
        val first = View(host).also { root.addView(it); it.setBackgroundColor(Color.RED) }
        val second = View(host).also { root.addView(it); it.setBackgroundColor(Color.BLUE) }
        val controller = TransparencyController(QqPages.transparency) { null }
        controller.apply(root, "chat", listOf(first))
        controller.apply(root, "chat", listOf(second))
        assertEquals(Color.RED, (first.background as ColorDrawable).color)
        assertNull(second.background)
    }

    @Test fun jsonUsesOnlyKnownThemeTokens() {
        val spec = QqColors.spec
        assertTrue(spec.resources.isNotEmpty())
        assertTrue(spec.tokens.size > 25)
        assertTrue((spec.resources.values + spec.tokens.values).all { it in Tokens.STANDARD_COLORS })
        assertEquals("divider", spec.resources["qui_common_border_light"])
        assertEquals("textOnBubbleSelf", spec.tokens["qui_common_bubble_host_text_primary"])
        assertEquals("textOnBubblePeer", spec.tokens["qui_common_bubble_guest_text_primary"])
        assertEquals("iconSelected", spec.tokens["qui_common_icon_aio_toolbar_active"])
    }

    @Test fun colorMapperPreservesAlphaAndUnknownResources() {
        val mapper = ColorMapper(QqColors.spec)
        val model = model("divider", 0x02123456)
        val old = 0x5a001122
        assertEquals(0x5a123456, mapper.resource("qui_common_border_light", old, model))
        assertEquals(old, mapper.resource("unknown", old, model))
        assertEquals(old, mapper.resource("qui_common_border_light", old, null))
    }

    @Test fun kmeerBorderClearsAlphaAndDrawerScaleLeavesTranslationIntactN5() {
        val color = model("divider", 0x02123456)
        val layout = io.github.kazewwk.kmeext.theme.model.LayoutSpec(kmeerModule = "hana")
        val theme = color.copy(layout = mapOf("main" to layout))
        val name = "qui_common_border_light"
        val mapper = ColorMapper(QqColors.spec)
        val original = 0xaabbccdd.toInt()
        assertEquals(0, mapper.resource(name, original, theme))
        assertEquals(original, mapper.resource("unknown", original, theme))
        assertEquals("#00000000", QqColors.remapTokens(mapOf(name to "#FF112233"), theme)[name])

        val page = View(org.robolectric.RuntimeEnvironment.getApplication()).apply {
            translationX = 114f
            scaleX = .85f
            scaleY = .85f
        }
        QqHomeMisc.resetDrawerScale(page)
        assertEquals(114f, page.translationX, 0f)
        assertEquals(1f, page.scaleX, 0f)
        assertEquals(1f, page.scaleY, 0f)
    }

    @Test fun homepageNoticeAndLittleEarUseTheViewportAndRestoreN5() {
        val content = FrameLayout(host)
        val notice = com.tencent.biz.qui.noticebar.view.VQUINoticeBarLayout(host)
        val ear = View(host)
        val viewport = View(host)
        content.addView(notice, FrameLayout.LayoutParams(400, 48))
        content.addView(ear, FrameLayout.LayoutParams(80, 30))
        content.addView(viewport, FrameLayout.LayoutParams(400, 500).apply { topMargin = 220 })
        host.setContentView(content)
        content.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        content.layout(0, 0, 400, 800)

        val misc = QqHomeMisc()
        misc.rememberEar(ear)
        misc.apply(host, content, viewport, enabled = true)
        assertEquals(View.GONE, notice.visibility)
        assertEquals(viewport.qqWindowY(), ear.qqWindowY())

        misc.apply(host, content, viewport, enabled = false)
        assertEquals(View.VISIBLE, notice.visibility)
        assertEquals(0f, ear.translationY, 0f)
    }

    @Test fun tokenApiPreservesKeysTypesAndAlpha() {
        val host = linkedMapOf("qui_common_bubble_host_text_primary" to "#5E000001",
            "bubble_host_text_secondary" to 0x70000012, "unmapped" to "#B34D00")
        val view = QqColors.remapTokens(host, model("textOnBubbleSelf", 0x00334455))
        assertEquals(host.keys.toList(), view.keys.toList())
        assertEquals("#5E334455", view["qui_common_bubble_host_text_primary"])
        assertEquals(0x70334455, view["bubble_host_text_secondary"])
        assertEquals("#B34D00", view["unmapped"])
        assertEquals("#5E000001", host["qui_common_bubble_host_text_primary"])
    }

    @Test fun unusedPaletteReturnsOriginalTokenMapInstance() {
        val original = mapOf("qui_common_text_primary" to "invalid")
        assertSame(original, QqColors.remapTokens(original, model("textPrimary", Color.RED)))
    }

    @Test fun nightThemeIdsAreQqIds() {
        assertTrue(QqColors.themeIsNight("2920"))
        assertTrue(QqColors.themeIsNight("2963"))
        assertTrue(QqColors.themeIsNight("1103"))
        assertFalse(QqColors.themeIsNight("1001"))
        assertFalse(QqColors.themeIsNight("random"))
    }

    @Test fun morePanelUsesKmeerImporterKeys() {
        assertEquals("voiceCall", QqIcons.panelKey("语音通话"))
        assertEquals("videoCall", QqIcons.panelKey("视频通话"))
        assertEquals("graffiti", QqIcons.panelKey("涂鸦"))
        assertEquals("shareScreen", QqIcons.panelKey("共享屏幕"))
        assertEquals("transfer", QqIcons.panelKey("转账"))
        assertNull(QqIcons.panelKey("已删除功能"))
    }

    @Test fun finderSnapshotMatchesCatalogAndRequiredRules() {
        val path = "/finder-snapshots/16410.json"
        val content = checkNotNull(javaClass.getResourceAsStream(path)).bufferedReader().use { it.readText() }
        val snapshot = JSONObject(content)
        val adapter = QqAdapter()
        val catalog = QqFinderCatalog.forHost(HostApp.QQ)
        assertEquals(adapter.finderSetVersion, catalog.version)
        assertEquals(adapter.finders.map { it.key to it.title }, catalog.finders.map { it.key to it.title })
        assertTrue(catalog.finders.all { finder -> finder.title.any { it in '一'..'龥' } })
        assertEquals(adapter.finders.map { it.key }.toSet(), snapshot.keys().asSequence().toSet())
        assertEquals("Lcom/tencent/mobileqq/activity/home/view/ListViewBackgroundView;->J(F)V", snapshot.getString("qq.main.listBg"))
        assertEquals(setOf("qq.main.listBg", "qq.list.color"), adapter.finders.filterNot { it.allowFailure }.map { it.key }.toSet())
        assertEquals(FinderType.CONSTRUCTOR, adapter.finders.single { it.key == "qq.list.twoLevelCreate" }.type)
        assertTrue(QqFinderCatalog.forHost(HostApp.WECHAT).finders.isEmpty())
    }

    @Test fun qfixRejectsTheManagersBaseApkCache() {
        val adapter = QqAdapter()
        val catalog = QqFinderCatalog.forHost(HostApp.QQ)
        val data = host.cacheDir.resolve("qq-fingerprint").apply { mkdirs() }
        val base = data.resolve("base.apk").apply { writeText("base") }
        val apk = ApplicationInfo().apply {
            packageName = adapter.packageName
            sourceDir = base.absolutePath
            dataDir = data.absolutePath
        }
        val pkg = PackageInfo().apply {
            packageName = adapter.packageName
            longVersionCode = 16410
            applicationInfo = apk
        }
        shadowOf(host.packageManager).installPackage(pkg)
        val app = object : Application() {
            override fun getApplicationInfo() = apk
            override fun getPackageManager() = host.packageManager
            override fun getPackageName() = adapter.packageName
        }
        val unpatched = AdaptationIdentity.of(app, adapter, "0.1.0")
        val manager = unpatched.copy(patchFingerprint = catalog.apkFingerprint(16410, apk, listOf(base)))
        val matches = FinderRunner.collect(adapter.finders) { emptyList() }
        val cache = AdaptationCache(manager, matches)
        assertTrue(cache.validFor(unpatched, adapter.finders))

        File(data, "app_qfix/patch.dex").apply {
            parentFile!!.mkdirs()
            writeText("patched")
        }
        val patched = AdaptationIdentity.of(app, adapter, "0.1.0")
        assertNotEquals(unpatched.patchFingerprint, patched.patchFingerprint)
        assertFalse(cache.validFor(patched, adapter.finders))
        assertTrue(cache.copy(identity = patched).validFor(patched, adapter.finders))
    }

    @Test fun restoringCustomRowColorRecoversHostStateList() {
        val text = TextView(host)
        val original = StateValue(ThemeColor(Color.RED), ThemeColor(Color.GREEN)).stateColors()!!
        val replacement = ColorStateList.valueOf(Color.BLUE)
        val colors = QqRowColors()
        text.setTextColor(original)
        colors.override(text, -1, text.textColors, replacement)
        assertEquals(Color.BLUE, text.currentTextColor)
        colors.restore(text)
        assertSame(original, text.textColors)
    }

    @Test fun rowRebindingAfterHostChangePreservesNewHostColor() {
        val text = TextView(host).apply { setTextColor(Color.RED) }
        val colors = QqRowColors()
        val replacement = ColorStateList.valueOf(Color.BLUE)
        colors.override(text, -1, text.textColors, replacement)
        text.setTextColor(Color.YELLOW)
        colors.override(text, -1, text.textColors, replacement)
        colors.restore(text)
        assertEquals(Color.YELLOW, text.currentTextColor)
    }

    @Test fun rowRestorationDoesNotOverwriteAConcurrentHostWrite() {
        val text = TextView(host).apply { setTextColor(Color.RED) }
        val colors = QqRowColors()
        colors.override(text, -1, text.textColors, ColorStateList.valueOf(Color.BLUE))
        text.setTextColor(Color.YELLOW)
        colors.restore(text)
        assertEquals(Color.YELLOW, text.currentTextColor)
    }

    @Test fun stateListRespectsPressedSelectedAndDisabled() {
        val states = StateValue(ThemeColor(Color.BLACK), ThemeColor(Color.RED), ThemeColor(Color.GREEN),
            ThemeColor(Color.BLUE)).stateColors()!!
        assertEquals(Color.RED, states.getColorForState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), 0))
        assertEquals(Color.GREEN, states.getColorForState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected), 0))
        assertEquals(Color.BLUE, states.getColorForState(intArrayOf(-android.R.attr.state_enabled), 0))
        assertEquals(Color.BLACK, states.getColorForState(intArrayOf(android.R.attr.state_enabled), 0))
    }

    @Test fun splashDrawableRestoresAfterRepeatedApplications() {
        val image = ImageView(host)
        val original = ColorDrawable(Color.RED)
        val next = ColorDrawable(Color.BLUE)
        image.setImageDrawable(original)
        val overrides = QqDrawableOverrides()
        overrides.override(image, ColorDrawable(Color.GREEN), true)
        overrides.override(image, next, true)
        assertSame(next, image.drawable)
        overrides.restore(image)
        assertSame(original, image.drawable)
    }

    @Test fun splashButtonKeepsOriginalPadding() {
        val view = View(host)
        view.setPadding(1, 2, 3, 4)
        val overrides = QqDrawableOverrides()
        overrides.override(view, ColorDrawable(Color.RED), false)
        overrides.restore(view)
        assertNull(view.background)
        assertEquals(1, view.paddingLeft)
        assertEquals(4, view.paddingBottom)
    }

    @Test fun badgePaintRestoresEvenIfHostDrawFails() {
        val fill = Paint().apply { color = Color.RED }
        val text = Paint().apply { color = Color.WHITE }
        val failure = runCatching {
            withPaintColors(fill, Color.BLUE, text, Color.BLACK) {
                assertEquals(Color.BLUE, fill.color)
                assertEquals(Color.BLACK, text.color)
                error("host draw")
            }
        }
        assertEquals("host draw", failure.exceptionOrNull()?.message)
        assertEquals(Color.RED, fill.color)
        assertEquals(Color.WHITE, text.color)
    }

    private fun model(key: String, rgb: Int) = ThemeModel(tokens = Tokens(colors = mapOf(key to StateValue(ThemeColor(rgb)))))
}
