package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.biz.qui.quisecnavbar.QUISecNavBar
import com.tencent.mobileqq.activity.contacts.base.HeaderScrollView
import com.tencent.mobileqq.activity.contacts.base.tabs.ContactsViewPager
import com.tencent.mobileqq.aio.notification.list.AIONotificationScrollLayout
import com.tencent.mobileqq.splashad.SplashWidget
import com.tencent.qqnt.chats.view.widget.GuildSummaryLayout
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QqKmeerAdaptationTest {
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val root by lazy { FrameLayout(activity).also(activity::setContentView) }

    @Test fun chatTopScalesOnlyTheKmeerModuleHeightAndCollapsesForTheKeyboard() {
        fun top(module: String, percent: Int, legacy: Float? = null, raw: Int? = null, ime: Boolean = false) =
            qqChatContentTop(module, raw, legacy, percent, density = 2f, statusBarPx = 48, imeVisible = ime)
        assertEquals(188, top("hana", 0))
        assertEquals(508, top("hana", 100, legacy = 56f))
        assertEquals(668, top("hana", 150, legacy = 230f))
        assertEquals(428, top("hana", 150, legacy = 56f, raw = 80))
        assertEquals(428, top("amai", 100))
        assertEquals(170, top("breeze", 150))
        assertEquals(248, top("breeze", 100, raw = 39))
        assertEquals(468, top("rrine", 150))
        assertEquals(0, top("hana", 150, ime = true))
    }

    @Test fun readsExplicitMetricsAndKeepsPixelAndDpUnitsDistinct() {
        val view = theme("""{"layout":{"main":{"preset":1,"cut_size":5,"listTopFade":12,"fad_home_top":40,
                "fad_home_bottom":120,"headerClipTop":24,"avatarVisible":false},"chat":{"fad_chat_top":160,"notificationInsets":[15,80,15,0]}}}""")
        val home = QqKmeerLayoutSpec.from(view.layoutFields("main"), "main", 3f)
        val chat = QqKmeerLayoutSpec.from(view.layoutFields("chat"), "chat", 3f)
        assertEquals(1, view.qqLayoutPreset("main"))
        assertEquals(1, view.qqLayoutPreset("contacts"))
        assertNull(view.qqLayoutPreset("chat"))
        assertEquals(1221, home.collapsedHeightPx)
        assertEquals(36f, home.topFade)
        assertEquals(120f, home.bottomFade)
        assertEquals(72f, home.clipTop)
        assertTrue(home.hideAvatar)
        assertEquals(160f, chat.topFade)
        assertEquals(listOf(15f, 80f, 15f, 0f), chat.notificationInsets)
        assertNull(chat.collapsedHeightPx)
        assertNull(QqKmeerLayoutSpec.from(null, "main", 3f).topFade)
        assertNull(QqKmeerLayoutSpec.from(null, "main", 3f).collapsedHeightPx)
    }

    @Test fun readsTheMergedConvertersFoldedHeightAndPhysicalFades() {
        val view = theme("""{"layout":{"main":{"collapsedListHeight":445,"cut_size":5,
            "listTopFade":40,"listBottomFade":120,"fadeUnit":"px"}}}""")
        val home = QqKmeerLayoutSpec.from(view.layoutFields("main"), "main", 3f)
        assertEquals(1335, home.collapsedHeightPx)
        assertEquals(40f, home.topFade)
        assertEquals(120f, home.bottomFade)
    }

    @Test fun bothHomePresetsAndFoldedViewportRestoreNativeGeometry() {
        assertEquals(210f, kmeerHeaderSpace(0, "main", 400, 1f))
        assertEquals(185f, kmeerHeaderSpace(1, "main", 400, 1f))
        assertEquals(240f, kmeerHeaderSpace(0, "contacts", 400, 1f))
        assertEquals(168f, kmeerHeaderSpace(1, "contacts", 400, 1f))
        val child = placed(RecyclerView(activity), root, 700)
        root.layout(0, 0, 400, 700)
        child.layout(0, 0, 400, 700)
        child.setPadding(3, 20, 7, 9)
        child.isVerticalScrollBarEnabled = true

        val owned = QqViewGeometry(child)
        owned.listPadding(child, 160, 12)
        owned.collapse(child, kmeerCollapsedHeight(5, 1f))
        owned.clipTop(child, 40)
        owned.scrollBar(child, hide = true)
        owned.hide(child)
        assertEquals(160, child.paddingTop)
        assertEquals(15, child.paddingLeft)
        assertEquals(407, child.layoutParams.height)
        assertEquals(Rect(0, 40, 400, 700), child.clipBounds)
        assertFalse(child.isVerticalScrollBarEnabled)
        assertEquals(View.INVISIBLE, child.visibility)
        assertSame(root, child.parent)

        owned.restore(child)
        assertEquals(700, child.layoutParams.height)
        assertEquals(20, child.paddingTop)
        assertEquals(3, child.paddingLeft)
        assertNull(child.clipBounds)
        assertTrue(child.isVerticalScrollBarEnabled)
        assertEquals(View.VISIBLE, child.visibility)
    }

    @Test fun homeViewportAndPageCardsFollowTheSameTopSpacer() {
        val density = 3f
        val width = 1233
        val status = 72
        val card = io.github.kazewwk.kmeext.theme.model.Decoration(
            io.github.kazewwk.kmeext.theme.model.StateValue(io.github.kazewwk.kmeext.theme.model.AssetRef("card.png")),
            kmeerHomeCard = io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.PAGE,
        )
        val hana = io.github.kazewwk.kmeext.theme.model.LayoutSpec(kmeerModule = "hana")
        for ((percent, height) in listOf(0 to 0, 100 to 160, 150 to 240)) {
            val geometry = QqKmeerHomeGeometry(hana, width, density, status, percent, false)
            assertEquals((24 + 80 + height) * 3, geometry.viewportTop)
            assertEquals((24 + 70 + height).toFloat(), geometry.card(card, 0, null, 2600)?.inset?.top)
            assertEquals(30, geometry.firstItem)
            assertEquals(360, geometry.lastItem)
        }
        val flan = hana.copy(kmeerModule = "scarlet", preset = 0)
        val zero = QqKmeerHomeGeometry(flan, width, density, status, 0, false)
        assertEquals(72 + 150 + (1233 / 2.5f).toInt(), zero.viewportTop)
        assertEquals((119 * 3 + 1233 / 8) / density, zero.card(card, 0, null, 2600)?.inset?.top)
        assertEquals(60, zero.firstItem)
        val backing = card.copy(kmeerHomeCard = io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.TOP)
        val wideBacking = checkNotNull(zero.card(backing, 0, null, 2600))
        assertEquals(120f, wideBacking.inset?.top)
        assertEquals((1233 / 2.5f).toInt() / density, wideBacking.height)
        assertTrue(checkNotNull(zero.card(card, 0, null, 2600)).paintOrder < wideBacking.paintOrder)
        val modeOne = QqKmeerHomeGeometry(flan.copy(preset = 1), width, density, status, 100, false)
        assertEquals(6, modeOne.firstItem)
        val ime = QqKmeerHomeGeometry(hana, width, density, status, 150, true)
        assertEquals(0, ime.spacer)
    }

    @Test fun sharedKmeerSpacerKeepsChatDefaultsAndHonorsTheIme() {
        val examples = mapOf("hana" to 240, "amai" to 285, "breeze" to 0, "rrine" to 210, "scarlet" to 0)
        for ((module, expected) in examples) {
            val spec = io.github.kazewwk.kmeext.theme.model.LayoutSpec(kmeerModule = module)
            assertEquals(expected, io.github.kazewwk.kmeext.theme.KmeerTopSpacer.heightDp(spec, "chat", 150))
            assertEquals(0, io.github.kazewwk.kmeext.theme.KmeerTopSpacer.heightDp(spec, "chat", 150, imeVisible = true))
        }
    }

    @Test fun kmeerViewportMovesByMarginAndRestoresTheHost() {
        val child = placed(RecyclerView(activity), root, 500)
        child.setPadding(3, 4, 5, 6)
        root.layout(0, 0, 400, 700)
        child.layout(0, 60, 400, 560)
        val params = child.layoutParams as FrameLayout.LayoutParams
        child.clipToPadding = false
        val beforeTop = params.topMargin
        val beforeBottom = params.bottomMargin
        val binding = QqViewGeometry(child)
        val parentY = root.qqWindowY()
        assertTrue(binding.viewport(child, parentY + 200, parentY + 500, 8))
        assertEquals(140 + beforeTop, params.topMargin)
        assertEquals(60 + beforeBottom, params.bottomMargin)
        assertEquals(8, params.leftMargin)
        assertEquals(0, child.paddingTop)
        assertTrue(child.clipToPadding)
        binding.restore(child)
        assertEquals(beforeTop, params.topMargin)
        assertEquals(beforeBottom, params.bottomMargin)
        assertEquals(4, child.paddingTop)
        assertFalse(child.clipToPadding)
    }

    @Test fun homeWallpaperStaysFixedOnWhiteAndSkipsTeaOverlayBlur() {
        val view = theme("""{"layout":{"main":{"kmeerModule":"ocha"}},"surfaces":{"main":{"background":{
            "type":"layers","layers":[
                {"type":"image","src":"assets/wall.png","scale":"scroll","anchor":"bottom","follow":true},
                {"type":"image","src":"assets/overlay.png","foreground":true,"scale":"stretch",
                 "blur":{"mode":"kmeer"}}]}}}}""")
        val surface = view.qqWallpaperGeometry(view.model.surface("main"))
            .qqLabBlur("main", io.github.kazewwk.kmeext.theme.KmeerLab.Blur(home = true))
        val layers = (surface.background as Background.Layers).layers
        assertEquals(Background.Color(ThemeColor.WHITE), layers[0])
        val photo = layers[1] as Background.Image
        val overlay = layers[2] as Background.Image
        assertFalse(photo.follow)
        assertEquals(io.github.kazewwk.kmeext.theme.model.ScrollAnchor.BOTTOM, photo.shortImageAnchor)
        assertEquals(222L, photo.motion.enterDuration)
        assertEquals(25f, photo.blur)
        assertEquals(io.github.kazewwk.kmeext.theme.model.ScrollAnchor.TOP, overlay.anchor)
        assertEquals(0f, overlay.blur)
    }

    @Test fun chatFadeStaysInTheViewportInsets() {
        val image = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(Color.BLUE)
            val scroll = 42
            canvas.translate(0f, -scroll.toFloat())
            QqListFade(50f, 50f, kmeer = true).draw(canvas, 80, 100, topLimit = 8f, bottomLimit = 6f, scrollY = scroll) {
                canvas.drawColor(Color.RED)
            }
            assertTrue(Color.blue(image.getPixel(40, 0)) > Color.red(image.getPixel(40, 0)))
            assertEquals(Color.RED, image.getPixel(40, 8))
            assertEquals(Color.RED, image.getPixel(40, 93))
            assertTrue(Color.blue(image.getPixel(40, 99)) > Color.red(image.getPixel(40, 99)))
        } finally {
            image.recycle()
        }
    }

    @Test fun opaqueIconGlyphKeepsItsOriginalColorWhenItsPlateDarkens() {
        val plate = Color.rgb(255, 224, 166)
        val artwork = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        artwork.eraseColor(plate)
        try {
            for (y in 6..13) for (x in 6..13) artwork.setPixel(x, y, Color.WHITE)
            val corrected = checkNotNull(QqChatIconPlate.corrected(artwork))
            val background = corrected.getPixel(1, 1)
            assertEquals(plate, artwork.getPixel(1, 1))
            assertTrue(background != plate)
            assertEquals(Color.WHITE, corrected.getPixel(10, 10))
            assertTrue(io.github.kazewwk.kmeext.theme.model.ColorContrast.ratio(
                io.github.kazewwk.kmeext.theme.model.ThemeColor.WHITE,
                io.github.kazewwk.kmeext.theme.model.ThemeColor(background)) >= 3.0)
        } finally {
            artwork.recycle()
        }
    }

    @Test fun alphaFadeRevealsTheExistingWallpaperAtBothEdgesAndDrawsOnce() {
        val image = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.BLUE)
        // The view's drawing canvas is in scrolled content coordinates.
        canvas.translate(-9f, -50f)
        var draws = 0
        try {
            QqListFade(20f, 20f).draw(canvas, 80, 100, scrollX = 9, scrollY = 50) {
                draws++
                canvas.drawColor(Color.RED)
            }
            assertEquals(1, draws)
            val top = image.getPixel(40, 0)
            val bottom = image.getPixel(40, 99)
            assertTrue(Color.blue(top) > Color.red(top))
            assertTrue(Color.blue(bottom) > Color.red(bottom))
            assertEquals(Color.RED, image.getPixel(40, 50))
        } finally {
            image.recycle()
        }
    }

    @Test fun contactPagerFindsItsOwnListAndHeaderInsideTheHostContent() {
        val other = placed(RecyclerView(activity), root, 90)
        val header = placed(HeaderScrollView(activity), root, 400)
        val pager = placed(ContactsViewPager(activity), header, 320)
        val list = placed(RecyclerView(activity), pager, 300)
        layout()
        val signals = QqViewSignals(activity)
        assertSame(header, signals.contactsHeader)
        assertSame(pager, signals.contactsPager)
        assertSame(list, signals.bindings("contacts").listContainer)
        assertNotSame(other, signals.bindings("contacts").listContainer)
    }

    @Test fun contactsPresetSharesTheHomepageArtworkAndRetainsAnExplicitContactFill() {
        fun contacts(background: String) = theme("""
            {"layout":{"main":{"preset":0}},"tokens":{"color":{"background":"#334455"}},
             "surfaces":{"main":{"background":{"type":"image","src":"a/home.png"}},
                         "contacts":{"background":"$background"}}}
        """.trimIndent()).qqContactsSurface().background
        assertTrue(contacts("#334455") is Background.Image)
        assertEquals(Background.None, contacts("none"))
        assertEquals(ThemeColor.parseOrNull("#aa7711"), (contacts("#aa7711") as Background.Color).color)
    }

    @Test fun notificationListCannotBeMistakenForTheChatTimeline() {
        val notification = placed(AIONotificationScrollLayout(activity), root, 60)
        placed(RecyclerView(activity), notification, 40)
        val messages = placed(AIORefreshLayout(activity), root, 450)
        val timeline = placed(RecyclerView(activity), messages, 450)
        layout()
        val signals = QqViewSignals(activity)
        assertSame(timeline, signals.chatList)
        assertSame(notification, signals.notificationContainer)
        assertEquals(listOf(notification, timeline, messages, root), signals.bindings("chat").transparentViews)
    }

    @Test fun visibleSplashOwnsItsSceneUntilTheNativeWidgetFades() {
        placed(RecyclerView(activity), root, 200)
        val splash = placed(SplashWidget(activity), root, 460)
        layout()
        assertSame(splash, QqViewSignals(activity).bindings("splash").backgroundContainer)
        splash.alpha = 0f
        assertNull(QqViewSignals(activity).activeSplash)
    }

    @Test fun secondaryPagesUseKmeerOtherBackgroundAndPreserveExplicitOverrides() {
        val history = theme("""{"surfaces":{"global":{"background":"#000033"},"other":{"background":"#123456"}}}""")
        val assistant = theme("""{"surfaces":{"other":{"background":"#123456"},"secondary":{"background":"none"}}}""")
        assertEquals(ThemeColor.parseOrNull("#123456"), (history.qqSecondarySurface().background as Background.Color).color)
        assertEquals(Background.None, assistant.qqSecondarySurface().background)
        val nav = placed(QUISecNavBar(activity), root, 50)
        placed(View(activity).apply { contentDescription = "群助手设置" }, nav, 30)
        assertTrue(QqViewSignals(activity).isGroupAssistant)
        assertEquals("secondary", QqPages.rules.match("com.tencent.mobileqq.activity.MultiForwardActivity"))
    }

    @Test fun drawerGroupsSkipSpacersAndPreserveTheFixedFooter() {
        val menu = placed(FrameLayout(activity), root, 200)
        placed(View(activity), menu, 30)
        val firstGroup = placed(FrameLayout(activity), menu, 80)
        val item = placed(TextView(activity).apply { text = "我的群聊" }, firstGroup, 45)
        val menuSettings = placed(TextView(activity).apply { text = "设置" }, firstGroup, 35)
        val footer = placed(FrameLayout(activity), root, 60)
        val fixedSettings = placed(TextView(activity).apply { text = "设置" }, footer, 60)
        val parts = qqDrawerParts(menu, listOf(item, menuSettings, fixedSettings))
        assertEquals(listOf(firstGroup), parts.groups)
        assertSame(footer, parts.footer)
    }

    @Test fun guildSummariesAndChatRolesKeepTheirHostBoundaries() {
        val title = placed(TextView(activity), root, 40)
        val summary = placed(GuildSummaryLayout(activity), root, 70)
        val preview = placed(TextView(activity), summary, 60)
        assertFalse(title.inQqSummary())
        assertTrue(preview.inQqSummary())
        assertEquals(false, bubbleSide(QqBubbleTemplate.PEER, null))
        assertEquals(true, bubbleSide(QqBubbleTemplate.SELF, null))
        assertEquals(true, bubbleSide(QqBubbleTemplate.PEER, true))
        assertNull(bubbleSide(QqBubbleTemplate.TIPS, true))
    }

    @Test fun mentionUsesExplicitThemeColorOrKmeerAccentWithoutChangingOtherSpans() {
        val styled = theme("""{"components":{"inputField":{"hintText":"Type","mentionColor":"#55FF8811"}}}""")
        val input = theme("""{"components":{"inputField":{"hintText":"Type"}}}""")
        val original = Color.argb(150, 20, 30, 40)
        val accent = input.qqMentionColor(original)!!
        assertEquals(190, Color.alpha(accent))
        assertTrue(Color.blue(accent) > Color.blue(original))
        assertEquals(0x55ff8811, styled.qqMentionColor(original))
        val text = SpannableString("@QQ suffix")
        val hostColor = ForegroundColorSpan(Color.GREEN)
        val bold = StyleSpan(android.graphics.Typeface.BOLD)
        text.setSpan(hostColor, 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(bold, 4, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        val result = recolorMention(text, accent)
        assertEquals(text.toString(), result.toString())
        assertEquals(accent, result.getSpans(0, 3, ForegroundColorSpan::class.java).single().foregroundColor)
        assertEquals(3, result.getSpanEnd(result.getSpans(0, 3, ForegroundColorSpan::class.java).single()))
        assertEquals(4, result.getSpanStart(bold))
        assertEquals(Color.GREEN, hostColor.foregroundColor)
    }

    private fun theme(json: String): ThemeView {
        val data = ThemeJson.parseObject(json.encodeToByteArray(), "test-theme.json")
        return ThemeView(HostTarget.QQ, false, data, ThemeModel.parse(data), emptyList(), emptyList())
    }

    private fun layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 360, 480)
    }

    private fun <T : View> placed(view: T, parent: FrameLayout, height: Int): T =
        view.also { parent.addView(it, FrameLayout.LayoutParams(-1, height)) }
}
