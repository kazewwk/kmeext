package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import io.github.kazewwk.kmeext.theme.RuleMatch
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RulesAndViewsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun model(source: String) = ThemeModel.parse(ThemeJson.parse(source, "test") as JsonObject)
    private fun styles() = VisualStyles(RenderAssets(ctx, DirectoryAssetSource(tmp.root)), SpecMapper(), { null }) { throw it }

    @Test fun ruleMatchesSubclassAgainstParentClass() =
        assertTrue(RuleEngine.matches(RuleMatch(className = "android.widget.TextView"), TextChild(ctx), 1))

    @Test fun ruleMatchesClassWildcardsIncludingParents() {
        val view = TextChild(ctx)
        assertTrue(RuleEngine.matches(RuleMatch(className = "android.*.Text*"), view, 0))
        assertFalse(RuleEngine.matches(RuleMatch(className = "android.*.Image*"), view, 0))
    }

    @Test fun ruleMatchesResourceIdAndSubstring() {
        val view = View(ctx)
        view.id = android.R.id.content
        assertTrue(RuleEngine.matches(RuleMatch(id = "content", idContains = "tent"), view, 0))
        assertFalse(RuleEngine.matches(RuleMatch(id = "content", idContains = "chat"), view, 0))
    }

    @Test fun ruleMatchesSourceNameOnImageViewOnly() {
        val rule = RuleMatch(srcName = "arrow")
        assertTrue(RuleEngine.matches(rule, ImageView(ctx), 0) { "arrow" })
        assertFalse(RuleEngine.matches(rule, View(ctx), 0) { "arrow" })
        assertFalse(RuleEngine.matches(rule, ImageView(ctx), 0) { "back" })
    }

    @Test fun ruleMatchesContentDescriptionExactly() {
        val view = View(ctx).apply { contentDescription = "返回" }
        assertTrue(RuleEngine.matches(RuleMatch(contentDescription = "返回"), view, 0))
        assertFalse(RuleEngine.matches(RuleMatch(contentDescription = "返回上一页"), view, 0))
    }

    @Test fun ruleUsesInclusiveDepthAndAllConditions() {
        val view = TextView(ctx).apply { text = "hello"; tag = "attached" }
        val rule = RuleMatch(depth = 2..8, text = "hello", tag = "attached")
        assertTrue(RuleEngine.matches(rule, view, 2))
        assertTrue(RuleEngine.matches(rule, view, 8))
        assertFalse(RuleEngine.matches(rule.copy(tag = "foreign"), view, 5))
        assertFalse(RuleEngine.matches(rule, view, 9))
    }

    @Test fun ruleApplyAllowsOnlyVisualProperties() {
        assertTrue(listOf("background", "foreground", "alpha", "textColor", "hintColor", "tint", "radius", "elevation", "font")
            .all(RuleEngine::allows))
        assertTrue(listOf("clickable", "onClick", "visibility", "width", "padding").none(RuleEngine::allows))
    }

    @Test fun textRuleTraversesAndLaterRulesWinThenRestore() {
        val root = FrameLayout(ctx)
        val item = TextView(ctx)
        item.text = "hello"
        root.addView(item)
        val original = item.currentTextColor
        val rules = listOf("#ff9a0000", "#ff007900").map { color ->
            io.github.kazewwk.kmeext.theme.ThemeRule(io.github.kazewwk.kmeext.theme.HostTarget.QQ, "chat",
                RuleMatch(text = "hello"), ThemeJson.parse("""{"textColor":"$color","visibility":"gone"}""", "test") as JsonObject,
                JsonObject(emptyMap()))
        }
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        controller.get().setContentView(root)
        val engine = RuleEngine(styles(), { null }, { it() })
        engine.bind(controller.get().window.decorView, "chat", rules, ThemeModel())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0xff007900.toInt(), item.currentTextColor)
        assertEquals(View.VISIBLE, item.visibility)
        engine.clear()
        assertEquals(original, item.currentTextColor)
        controller.destroy()
    }

    @Test fun colorStateListPreservesOriginalStatesAndAlpha() {
        val original = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(0x42112233, 0xff445566.toInt()))
        val mapped = ColorMapper.stateList(original, 0x00123456)
        assertEquals(0xff123456.toInt(), mapped.defaultColor)
        assertEquals(0x42123456, mapped.getColorForState(intArrayOf(android.R.attr.state_pressed), 0))
    }

    @Test fun transparencyOnlyClearsMatchedContainersAndRestores() {
        val root = FrameLayout(ctx)
        val match = View(ctx).apply { tag = "surface"; setBackgroundColor(0xff004455.toInt()) }
        val other = View(ctx).apply { setBackgroundColor(-1) }
        val original = match.background
        root.addView(match)
        root.addView(other)
        val controller = TransparencyController(TransparencySpec(mapOf("chat" to listOf(RuleMatch(tag = "surface"))))) { null }
        controller.apply(root, "chat")
        assertNull(match.background)
        assertNotNull(other.background)
        controller.restoreAll()
        assertSame(original, match.background)
    }

    @Test fun unknownPageOverlaysAndExcludedPageIsOff() {
        val controller = TransparencyController(TransparencySpec()) { null }
        val page = PageTracker.Page("global", false, true, false, null)
        assertEquals(TransparencyController.Mode.OVERLAY, controller.mode(page, true, TransparencyPolicy.ALLOW))
        assertEquals(TransparencyController.Mode.OFF, controller.mode(page.copy(excluded = true), true, TransparencyPolicy.ALLOW))
        assertEquals(TransparencyController.Mode.OFF, controller.mode(page, true, TransparencyPolicy.DISABLE))
        assertEquals(.6f, WindowDecorator.MAX_OVERLAY_ALPHA)
    }

    @Test fun iconTintUsesAdapterKeyAndRestoresOriginal() {
        val image = ImageView(ctx)
        val original = ColorStateList.valueOf(0xff112233.toInt())
        image.imageTintList = original
        val target = IconTarget("input.send", image)
        val styler = IconStyler(styles().assets)
        val theme = mapOf("input.send" to IconSpec.Tint(StateValue(ThemeColor.WHITE, pressed = ThemeColor.BLACK)))
        assertTrue(styler.apply(target, theme))
        assertEquals(-1, image.imageTintList!!.defaultColor)
        assertEquals(ThemeColor.BLACK.argb, image.imageTintList!!.getColorForState(intArrayOf(android.R.attr.state_pressed), 0))
        styler.restore(image)
        assertSame(original, image.imageTintList)
    }

    @Test fun iconImageVariantUsesStateDrawableAndRestoresReusedImage() {
        val image = ImageView(ctx)
        val original = ColorDrawable(0xff00ff00.toInt())
        image.setImageDrawable(original)
        val target = IconTarget("titleBar.back", image)
        val styler = IconStyler(styles().assets)
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        tmp.newFile("normal.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.newFile("pressed.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val states = StateValue(IconSpec.Image(AssetRef("normal.png")), IconSpec.Image(AssetRef("pressed.png")))
        assertTrue(styler.apply(target, mapOf(target.key to IconSpec.States(states))))
        assertTrue(image.drawable.isStateful)
        styler.restore(target)
        assertSame(original, image.drawable)
    }

    @Test fun missingOrNoneIconKeepsTheOriginal() {
        val view = ImageView(ctx)
        val original = ColorDrawable(-1)
        view.setImageDrawable(original)
        val styler = IconStyler(styles().assets)
        val target = IconTarget("dialog.close", view)
        assertFalse(styler.apply(target, emptyMap()))
        assertFalse(styler.apply(target, mapOf(target.key to IconSpec.None)))
        assertSame(original, view.drawable)
    }

    @Test fun layoutAppliesOnlyToAdapterSuppliedContainers() {
        val parent = FrameLayout(ctx)
        val list = FrameLayout(ctx)
        parent.setPadding(1, 2, 3, 4)
        list.setPadding(1, 2, 3, 4)
        parent.addView(list)
        val tuner = LayoutTuner()
        tuner.apply(PageBindings(listContainer = list), LayoutSpec(20f, 4f, -6f))
        assertEquals(0, list.paddingTop)
        assertTrue(list.paddingLeft > 1)
        assertFalse(list.clipToPadding)
        assertEquals(2, parent.paddingTop)
        tuner.restoreAll()
        assertEquals(2, list.paddingTop)
        assertEquals(1, list.paddingLeft)
        assertTrue(list.clipToPadding)
    }

    @Test fun inputFieldStylesAndRestoresHint() {
        val field = TextView(ctx).apply { hint = "original"; setHintTextColor(-1) }
        val styles = ComponentStyler(styles(), model("""{"components":{"inputField":{"hintText":"type here","hintColor":"#112233"}}}"""))
        styles.inputField(field)
        assertEquals("type here", field.hint.toString())
        assertEquals(0xff112233.toInt(), field.currentHintTextColor)
        styles.restore(field)
        assertEquals("original", field.hint.toString())
        assertEquals(-1, field.currentHintTextColor)
    }

    @Test fun conversationUsesMutedBadgeAndRestoresPinnedTag() {
        val original = "Pinned"
        val container = FrameLayout(ctx)
        val badge = TextView(ctx)
        val tag = TextView(ctx).apply { text = original }
        val styles = ComponentStyler(styles(), model("""{"components":{"listItem":{
            "badge":{"textColor":"#010203","mutedTextColor":"#040506"},"tag":{"text":"Pinned custom"}
        }}}"""))
        val binding = ConversationViews(container, badge = badge, pinnedTag = tag)
        styles.conversation(binding, muted = true, pinned = true)
        assertEquals(0xff040506.toInt(), badge.currentTextColor)
        assertEquals("Pinned custom", tag.text.toString())
        styles.conversation(binding, muted = false, pinned = false)
        assertEquals(0xff010203.toInt(), badge.currentTextColor)
        assertEquals(original, tag.text.toString())
    }

    @Test fun dialogUsesPerButtonColorThenFallback() {
        val one = TextView(ctx)
        val two = TextView(ctx)
        val window = FrameLayout(ctx)
        val styles = ComponentStyler(styles(), model("""{"components":{"dialog":{"button":"#123456","buttons":["#777888"]}}}"""))
        styles.dialog(window, null, null, null, listOf(one, two))
        assertEquals(0xff777888.toInt(), (one.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor)
        assertEquals(0xff123456.toInt(), (two.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor)
        styles.restore(one, two)
        assertNull(one.background)
    }

    private class TextChild(context: Context) : TextView(context)
}
