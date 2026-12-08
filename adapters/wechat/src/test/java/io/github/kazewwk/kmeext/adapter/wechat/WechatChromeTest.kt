package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import androidx.core.graphics.ColorUtils
import android.widget.FrameLayout
import com.tencent.mm.ui.LauncherUIBottomTabView
import com.tencent.mm.ui.TabIconView
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import android.widget.ImageView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatChromeTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun chatMoreUsesMenuAndInputResourcesOutrankMisleadingDescriptions() {
        val toolbar = FrameLayout(context)
        val footer = FrameLayout(context)
        val menu = ImageView(context).apply { contentDescription = "更多" }
        val emoji = ImageView(context).apply { contentDescription = "更多" }
        val more = ImageView(context).apply { contentDescription = "表情" }
        val ambiguous = ImageView(context).apply { contentDescription = "更多表情" }
        toolbar.addView(menu)
        listOf(emoji, more, ambiguous).forEach { footer.addView(it) }
        val views = WechatViews { view ->
            when (view) {
                emoji -> "chatting_setmode_smiley_btn"
                more -> "chat_plus_btn"
                else -> null
            }
        }
        assertEquals(listOf("titleBar.menu"), views.titleIcons(toolbar, "chat").map { it.key })
        assertEquals(mapOf(emoji to "input.emoji", more to "input.more"), views.inputIcons(footer).associate { it.view to it.key })
    }
    @Test fun tabBindingsFollowClickableTagsEvenIfHostChangesChildOrder() {
        val bar = LauncherUIBottomTabView(context)
        val views = WechatViews { null }
        val icons = (0..3).associateWith { TabIconView(context) }
        for (index in listOf(2, 0, 3, 1)) {
            bar.addView(FrameLayout(context).apply {
                isClickable = true
                tag = index
                addView(icons.getValue(index))
            })
        }
        bar.addView(TabIconView(context))
        assertEquals(icons, views.tabItems(bar).associate { it.index to it.icon })
        (icons.getValue(1).parent as FrameLayout).addView(TabIconView(context))
        assertFalse(views.tabItems(bar).any { it.index == 1 })
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun authorIconContrastKeepsTheSymbolInsideTheFilledDisc() {
        val source = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        val paint = android.graphics.Paint().apply { color = 0xffecc2cc.toInt() }
        canvas.drawCircle(24f, 24f, 22f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(19f, 14f, 29f, 34f, paint)
        val icon = BitmapDrawable(context.resources, source)
        icon.setBounds(0, 0, 48, 48)
        val result = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        for ((ink, backing) in listOf(0xff795468.toInt() to Color.WHITE, 0xffe7c3d7.toInt() to Color.BLACK)) {
            result.eraseColor(backing)
            icon.colorFilter = WechatIconContrast.filter(icon, ink)
            icon.draw(Canvas(result))
            val disc = result.getPixel(12, 24)
            val mark = result.getPixel(24, 24)
            assertEquals(backing, result.getPixel(0, 0))
            assertTrue(ColorUtils.calculateContrast(disc, backing) >= 3)
            assertTrue(ColorUtils.calculateContrast(mark, disc) >= 3)
        }
        result.recycle()
        source.recycle()
    }

    @Test fun launcherTabAccentKeepsItsHueAndBeatsSecondaryInLightAndDark() {
        val primary = 0xff99daf0.toInt()
        val authorHue = FloatArray(3).also { ColorUtils.colorToHSL(primary, it) }[0]
        fun range(vararg colors: Int): ChromeLuminance {
            val values = colors.map(ColorUtils::calculateLuminance)
            return ChromeLuminance(values.min(), values.max())
        }
        for ((dark, active, inactive) in listOf(
            Triple(false, range(0xfff5eee0.toInt(), 0xfff7f3f0.toInt()), range(0xfff2ecdf.toInt(), Color.WHITE)),
            Triple(true, range(0xff1b2427.toInt(), 0xff262b28.toInt()), range(0xff20252c.toInt(), 0xff272936.toInt())),
        )) {
            val palette = wechatTabColors(primary, dark, active, inactive)
            assertTrue(active.lowestContrast(palette.selected) >= 4.5)
            assertTrue(active.lowestContrast(palette.selected) > inactive.highestContrast(palette.inactive))
            assertTrue(inactive.lowestContrast(palette.inactive) >= 4.5)
            assertTrue(palette.inactive != Color.WHITE && palette.inactive != Color.BLACK)
            val hue = FloatArray(3).also { ColorUtils.colorToHSL(palette.selected, it) }[0]
            assertEquals(authorHue, hue, 2f)
        }
    }

    @Test fun normalOnlyTabTintLeavesTheNativeSelectedState() {
        val occurrence = WechatTabIcon(null, StateValue(normal = ThemeColor(Color.BLUE))) { null }
        assertEquals(Color.GREEN, occurrence.requestedTint(selected = true, fallback = Color.GREEN))
        assertEquals(Color.BLUE, occurrence.requestedTint(selected = false, fallback = Color.GREEN))
    }

    @Test fun themedAndNativeTabDrawingAreMutuallyExclusive() {
        val icon = TabIconView(context)
        val nativeDrawable = ColorDrawable(Color.RED)
        icon.setImageDrawable(nativeDrawable)
        icon.layout(0, 0, 24, 24)
        val canvas = Canvas(Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888))
        val normal = IconSpec.Image(AssetRef("normal.png"))
        val selected = IconSpec.Image(AssetRef("selected.png"))
        val appearance = WechatTabIcon(IconSpec.States(StateValue(normal = normal, selected = selected)), null) { spec ->
            if (spec === selected) ColorDrawable(Color.BLUE) else null
        }
        var native = 0
        appearance.draw(icon, canvas, selected = false, iconsEnabled = true, barEnabled = true, { emptyList() }) { native++ }
        appearance.draw(icon, canvas, selected = true, iconsEnabled = true, barEnabled = true, { emptyList() }) { native++ }
        assertEquals(1, native)
        assertSame(nativeDrawable, icon.drawable)
        appearance.draw(icon, canvas, selected = true, iconsEnabled = false, barEnabled = true, { emptyList() }) { native++ }
        assertEquals(2, native)
    }

    @Test fun completeIconSetsRequireEverySlotAndDecodableState() {
        val tabs = WechatIconSets.tabs.associateWith { IconSpec.Image(AssetRef("$it.png")) }
        assertTrue(WechatIconSets.artwork(tabs - "tab.me", WechatIconSets.tabs) { true }.isEmpty())
        val title = mapOf("titleBar.search" to IconSpec.Image(AssetRef("search.png")))
        assertTrue(WechatIconSets.artwork(title, WechatIconSets.launcherTitle) { true }.isEmpty())
        assertEquals(tabs, WechatIconSets.artwork(tabs, WechatIconSets.tabs) { true })

        val active = IconSpec.Image(AssetRef("active.png"))
        val stateful = tabs + ("tab.me" to IconSpec.States(StateValue(tabs.getValue("tab.me"), selected = active)))
        assertTrue(WechatIconSets.artwork(stateful, WechatIconSets.tabs) { it != active }.isEmpty())
    }
}
