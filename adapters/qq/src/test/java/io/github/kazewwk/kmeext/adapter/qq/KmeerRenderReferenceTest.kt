// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class KmeerRenderReferenceTest {
    @Test fun hanaPlacesTheHeadAndWholePageCardAboveTheClippedList() = render("hana") { page ->
        val status = page.statusBar()
        val card = page.tagged("kmeer-page-card")
        val header = page.tagged("kmeer-home-header")
        val list = page.viewport()
        assertEquals(status + page.dp(230), card.top)
        assertEquals(status + page.dp(240), list.top)
        assertEquals(page.root.height - page.dp(94), list.bottom)
        assertEquals(status, header.top)
        assertEquals(page.dp(120), header.height)

        val search = header.tree().first { it.contentDescription == "搜索" }
        assertEquals(page.dp(50), search.width)
        assertEquals(page.dp(50), search.height)
        assertEquals(page.dp(3), (search.layoutParams as LinearLayout.LayoutParams).leftMargin)
        assertEquals(page.dp(10), list.getChildAt(0).paddingTop)
        assertEquals(page.dp(120), list.getChildAt(0).paddingBottom)
        assertEquals(page.dp(10 + page.rows.size * 80 + 120), list.getChildAt(0).height)
        assertTrue(list.clipChildren)
        assertEquals(0, list.paddingTop)
        assertNull(page.rows.first().fill.background)
        val tag = list.tree().filterIsInstance<TextView>().first { it.text == "TOP" }
        val badge = tag.background as android.graphics.drawable.GradientDrawable
        assertEquals(0xffffc3b2.toInt(), badge.color?.defaultColor)
        assertEquals(page.dp(9).toFloat(), badge.cornerRadius, 0f)
        assertEquals(page.dp(10).toFloat(), tag.textSize, 0f)
    }

    @Test fun flanPresetsUseDifferentPositionsForCardsHeaderAndFirstRow() {
        render("scarlet", preferences = mapOf("home_layout_mode" to "0", "home_list_top_margin" to "3")) { page ->
            val width = page.root.width
            assertEquals(page.dp(179) + width / 8, page.tagged("kmeer-page-card").top)
            assertNull(page.root.findViewWithTag<View>("kmeer-top-card"))
            assertEquals(page.dp(180), (page.tagged("kmeer-flan-header-card").parent as View).top)
            assertEquals((width / 2.5f).toInt(), page.tagged("kmeer-flan-header-card").height)
            assertEquals(page.dp(180), page.tagged("kmeer-home-header").top)
            assertEquals((width / 2.5f).toInt(), page.tagged("kmeer-home-header").height)
            assertEquals(page.statusBar() + page.dp(113) + (width / 2.5f).toInt(), page.viewport().top)
            assertEquals(page.dp(20), page.viewport().getChildAt(0).paddingTop)
            val labels = page.viewport().tree().filterIsInstance<TextView>().toList()
            assertFalse(labels.any { it.text in setOf("置顶", "TOP") })
            assertEquals(page.dp(11).toFloat(), labels.first { it.text == "09:42" }.textSize, 0f)
        }
        render("scarlet", preferences = mapOf("home_layout_mode" to "1")) { page ->
            assertEquals(page.dp(170), page.tagged("kmeer-top-card").top)
            assertEquals(page.dp(240), page.tagged("kmeer-page-card").top)
            assertEquals(page.dp(187), page.tagged("kmeer-home-header").top)
            assertEquals(page.statusBar() + page.dp(245), page.viewport().top)
            assertEquals(page.dp(2), page.viewport().getChildAt(0).paddingTop)
        }
    }

    @Test fun rabbitUsesTheSourceFoldGeometryAndAnEightyDpConversationRow() = render("usagi") { page ->
        val clip = page.viewport()
        assertEquals(page.statusBar() + page.dp(65), clip.top)
        assertEquals(page.dp(407), clip.height)
        assertEquals(page.dp(5), page.rows.first().row.top)
        assertEquals(page.dp(20), clip.getChildAt(0).paddingBottom)
        assertEquals(page.dp(80), page.rows.first().row.height)
        assertEquals(page.dp(60), page.tagged("kmeer-rabbit-fold").width)
        assertEquals(page.dp(60), page.tagged("kmeer-rabbit-search").height)
        for (row in page.rows) {
            assertEquals(page.dp(52), row.avatar.width)
            assertEquals(page.dp(52), row.avatar.height)
            assertEquals(page.dp(18) + page.dp(20), row.avatar.left)
            assertEquals(page.dp(14), row.avatar.top)
            assertEquals(page.dp(10), (row.name.parent as View).left + row.name.left - row.avatar.right)
            assertNull(row.avatar.foreground)
        }
    }

    @Test fun foldChoicesAndFadeDefaultsUsePhysicalPixelsInTheListViewport() {
        fun geometry(module: String, vararg settings: Pair<String, String>) =
            KmeerHomeReferenceGeometry(module, 0, 1233, 72, 3f, settings.toMap()::get)
        val rabbit = geometry("usagi")
        assertEquals(40f, rabbit.fadeTop, 0f)
        assertEquals(120f, rabbit.fadeBottom, 0f)
        assertEquals(40f, geometry("rrine").fadeBottom, 0f)
        assertEquals(19f, geometry("rrine", "fad_home_bottom" to "19").fadeBottom, 0f)
        for (cut in 3..6) {
            val expected = 3 * (5 + 80 * cut + 2)
            assertEquals(expected, geometry("usagi", "cut_size" to cut.toString()).foldedHeight)
            assertEquals(expected + 120, geometry("ocha", "cut_size" to cut.toString()).foldedHeight)
        }
        assertFalse(geometry("usagi", "h_fold" to "false").folded)
        assertFalse(geometry("hana", "h_fold" to "true").folded)
        val sweet = geometry("amai")
        assertEquals(72 + 3 * 190, sweet.pageCardTop)
        assertEquals(72 + 3 * 270, sweet.pageForegroundTop)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun flowerReferencePaintsViewportFadesAndTopGlyphs() = render("hana") { page ->
        page.tagged("kmeer-home-wallpaper").visibility = View.GONE
        val viewport = page.viewport()
        viewport.getChildAt(0).setBackgroundColor(Color.BLACK)
        val label = viewport.tree().filterIsInstance<TextView>().first { it.text == "TOP" }
        val left = label.parents().takeWhile { it !== page.root }.sumOf { it.left }
        val top = label.parents().takeWhile { it !== page.root }.sumOf { it.top }
        val bitmap = Bitmap.createBitmap(page.root.width, page.root.height, Bitmap.Config.ARGB_8888)
        try {
            page.root.draw(Canvas(bitmap))
            fun ink(y: Int) = Color.red(bitmap.getPixel(8, y))
            assertTrue("The top pixel should blend almost completely into the white backing", ink(viewport.top + 1) > 220)
            assertEquals(Color.BLACK, bitmap.getPixel(8, viewport.top + 45))
            assertEquals(Color.BLACK, bitmap.getPixel(8, viewport.bottom - 122))
            assertTrue("The last pixel should blend almost completely into the white backing", ink(viewport.bottom - 2) > 220)
            assertTrue("TOP glyphs within the badge must paint",
                (top + page.dp(4) until top + label.height - page.dp(4)).any { y ->
                    (left + page.dp(9) until left + label.width - page.dp(9)).any { x ->
                        val pixel = bitmap.getPixel(x, y)
                        Color.red(pixel) > 245 && Color.green(pixel) > 230 && Color.blue(pixel) > 225
                    }
                })
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun centeredReferenceLabelsPaintTheClockAndSearchText() {
        fun assertPainted(label: TextView) {
            val pixels = Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(pixels)
                canvas.drawColor(Color.WHITE)
                label.draw(canvas)
                assertTrue("Expected visible glyphs inside the centered label " + label.text,
                    (0 until pixels.height).any { y ->
                        (0 until pixels.width).any { x -> Color.red(pixels.getPixel(x, y)) < 112 }
                    })
            } finally {
                pixels.recycle()
            }
        }
        render("scarlet") { page ->
            assertPainted(page.viewport().tree().filterIsInstance<TextView>().first { it.text == "09:42" })
        }
        render("usagi") { page ->
            assertPainted(page.tagged("kmeer-rabbit-search").tree().filterIsInstance<TextView>().first())
        }
    }

    @Test fun homeWallpaperModeFourHasABottomAnchorAndWhiteBacking() =
        render("hana", preferences = mapOf("home_main_bg_1.mode" to "4")) { page ->
            val wallpaper = page.tagged("kmeer-home-wallpaper") as FrameLayout
            val image = wallpaper.getChildAt(0)
            assertEquals(Gravity.BOTTOM, (image.layoutParams as FrameLayout.LayoutParams).gravity)
            assertEquals(wallpaper.height, image.bottom)
            assertEquals(Color.WHITE, (wallpaper.background as ColorDrawable).color)
        }

    @Test fun navigationUsesTheSourceOrderingAndFlanPanel() {
        render("hana", "home-menu") { page ->
            val navigation = page.tagged("kmeer-bottom-nav") as FrameLayout
            val entries = listOf("消息", "联系人", "空间", "展开底栏")
            assertEquals(entries, (0 until navigation.childCount).map {
                navigation.getChildAt(it).contentDescription.toString()
            })
            assertEquals(page.dp(76), navigation.getChildAt(0).width)
            assertEquals(page.dp(76), navigation.getChildAt(1).top - navigation.getChildAt(0).top)
            assertNull(navigation.background)
        }
        render("scarlet", "home-menu") { page ->
            val overlay = page.tagged("kmeer-flan-menu")
            assertEquals(page.root.width, overlay.width)
            assertEquals(page.root.height, overlay.height)
            assertEquals(0xeeffffff.toInt(), (overlay.background as ColorDrawable).color)
            val labels = page.tagged("kmeer-bottom-nav").tree().filterIsInstance<TextView>().toList()
            assertEquals(listOf("扫码", "模块", "设置", "消息", "联系人", "空间"), labels.map { it.text.toString() })
            assertEquals(2, labels.map { label ->
                label.parents().takeWhile { it !== page.root }.sumOf { it.top }
            }.distinct().size)
            assertTrue(labels.all { it.textSize == page.dp(12).toFloat() })
        }
        render("rrine", "home-menu") { page ->
            val navigation = page.tagged("kmeer-bottom-nav") as ViewGroup
            assertEquals("搜索", navigation.getChildAt(1).contentDescription)
        }
        render("breeze") { page ->
            val navigation = page.tagged("kmeer-bottom-nav") as ViewGroup
            assertEquals(listOf("联系人", "空间"), navigation.tree().mapNotNull { it.contentDescription }.toList())
        }
    }

    @Test fun drawerUsesFullWidthAndTheSourceSurfaces() {
        render("hana", "drawer") { page ->
            assertEquals(page.root.width, page.tagged("kmeer-drawer").width)
            val palette = listOf(0xccfff1eb.toInt(), 0xccedf2fa.toInt(), 0xccffebf1.toInt())
            palette.forEachIndexed { index, color ->
                val group = page.tagged("kmeer-drawer-group-" + index)
                val background = group.background as android.graphics.drawable.GradientDrawable
                assertEquals(color, background.color?.defaultColor)
                assertEquals(page.dp(30).toFloat(), background.cornerRadius, 0f)
            }
        }
        render("scarlet", "drawer") { page ->
            assertEquals(6, page.tagged("kmeer-drawer").tree().count { it.tag == "kmeer-flan-drawer-card" })
        }
    }

    @Test fun contactsChannelAndAssistantUseTheirOwnReferenceLayouts() {
        render("usagi", "contacts") { page ->
            val list = page.tagged("kmeer-contacts-list")
            assertEquals(page.statusBar() + page.dp(80), list.top)
            val top = page.tagged("kmeer-contacts-top-card")
            assertEquals(page.dp(15), top.left)
            assertEquals(page.dp(70), top.height)
            val row = page.tagged("kmeer-contact-row")
            assertEquals(page.dp(80), row.height)
            assertEquals(page.dp(30), page.tagged("kmeer-contact-card").left)
            assertEquals(0xff444444.toInt(), row.tree().filterIsInstance<TextView>().first().currentTextColor)
        }
        render("hana", "channel") { page ->
            assertEquals(View.VISIBLE, page.tab.visibility)
            assertNull(page.root.findViewWithTag<View>("kmeer-home-wallpaper"))
            assertNull(page.root.findViewWithTag<View>("kmeer-bottom-nav"))
        }
        render("usagi", "assistant") { page ->
            assertEquals(page.dp(110), page.tagged("kmeer-assistant-header").height)
            val list = checkNotNull(page.list)
            assertEquals(page.dp(400), list.height)
            assertFalse(list.isVerticalScrollBarEnabled)
            val stack = list.getChildAt(0) as ViewGroup
            assertEquals(page.dp(80), stack.getChildAt(0).height)
        }
    }

    private fun render(
        module: String,
        screen: String = "home",
        preferences: Map<String, String> = emptyMap(),
        verify: (QqRenderFixture) -> Unit,
    ) {
        val themes = generateSequence(File(".").canonicalFile) { it.parentFile }
            .map { it.resolve("themes") }.first(File::isDirectory)
        val loaded = LoadedTheme.load(themes.resolve("kmeer.compat." + module).toPath())
        try {
            val theme = ThemeResolver(InMemoryThemeRepository(listOf(loaded))).resolve(loaded)
            Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
                val page = QqRenderFixture(controller.get(), dark = false)
                if (screen == "assistant") page.secondary(assistant = true) else page.home(screen)
                KmeerRenderReference(theme, theme.view(HostTarget.QQ), page, null, preferences).assemble(screen)
                val width = page.dp(411)
                val height = page.dp(891)
                page.root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                page.root.layout(0, 0, width, height)
                verify(page)
            }
        } finally {
            loaded.source.close()
        }
    }

    private fun QqRenderFixture.statusBar(): Int {
        val resources = activity.resources
        return resources.getDimensionPixelSize(resources.getIdentifier("status_bar_height", "dimen", "android"))
    }

    private fun QqRenderFixture.tagged(tag: String): View = checkNotNull(root.findViewWithTag(tag))

    private fun QqRenderFixture.viewport() = tagged("kmeer-list-viewport") as FrameLayout
}
