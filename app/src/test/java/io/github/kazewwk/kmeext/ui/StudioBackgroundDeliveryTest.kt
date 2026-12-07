package io.github.kazewwk.kmeext.ui

import androidx.compose.ui.graphics.Color
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.fake.FakeKmeextManager
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.MixProfile
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.Components
import io.github.kazewwk.kmeext.theme.model.MaterialType
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import io.github.kazewwk.kmeext.ui.studio.GlassTargets
import io.github.kazewwk.kmeext.ui.studio.PanelContext
import io.github.kazewwk.kmeext.ui.studio.StudioState
import io.github.kazewwk.kmeext.ui.studio.glassTargetValues
import io.github.kazewwk.kmeext.ui.studio.json
import io.github.kazewwk.kmeext.ui.studio.jsonObject
import io.github.kazewwk.kmeext.ui.studio.path
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class StudioBackgroundDeliveryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun solidControlsReplaceStringAndTypedFillsForBothHostsAndModes() = runTest {
        val editor = editor(backgroundScope)
        editor.setBubbleFill("self", json("#30A46C"))
        editor.setBubbleFill("peer", json("#FFF0F4"))
        editor.setColor("surfaces.main.background", Color(0xFFA8D9D0))
        editor.setColor("components.listItem.tag.background", Color(0xFF99DAF0))
        editor.setColor("components.messageMenu.background", Color.White)
        editor.setColor("components.listItem.timeBackground", Color(0xFFEEF1F3))
        editor.setColor("components.inputBar.fieldBackground", Color(0xFFEEF1F3))
        assertEquals(json("#30A46C"), editor.state.overrides.getValue("components").jsonObject
            .getValue("bubble").jsonObject.getValue("self").jsonObject.getValue("background"))
        roundTrip(editor.state.overrides) { model ->
            val c = model.components
            assertColor(0xFF30A46C, c.bubble?.self?.background)
            assertNull(c.bubble?.self?.image)
            assertColor(0xFFFFF0F4, c.bubble?.peer?.background)
            assertColor(0xFFA8D9D0, model.surface("main").background)
            assertColor(0xFF99DAF0, c.listItem?.tag?.background)
            assertColor(0xFFFFFFFF, c.messageMenu?.background)
            assertColor(0xFFEEF1F3, c.listItem?.timeBackground)
            assertColor(0xFFEEF1F3, c.inputBar?.fieldBackground)
        }
    }

    @Test fun legacyColorObjectNormalizesOnHostWithoutChangingTypeValidation() {
        val overrides = Json.parseToJsonElement("""
            {"components":{"bubble":{"self":{"background":{"color":"#30A46C"}},
             "peer":{"background":{"type":"color","color":"#FFF0F4"}}}}}
        """.trimIndent()).jsonObject
        roundTrip(overrides) { model ->
            assertColor(0xFF30A46C, model.components.bubble?.self?.background)
            assertColor(0xFFFFF0F4, model.components.bubble?.peer?.background)
        }
    }

    @Test fun surfaceMediaControlsKeepTypeAndSourceWhileEditingOptions() = runTest {
        val editor = editor(backgroundScope)
        val main = "surfaces.main.background"
        val chat = "surfaces.chat.background"
        val contacts = "surfaces.contacts.background"
        editor.setSurfaceOption(main, "image", "scale", json("scroll"))
        editor.setSurfaceOption(main, "image", "blur", json(12))
        editor.setSurfaceOption(main, "image", "anchor", json("bottom"))
        editor.setSurfaceOption(main, "image", "follow", json(true))
        editor.setSurfaceOption(main, "image", "parallax", json(0.1))
        editor.setSurfaceOption(main, "image", "dim", json(0.2))
        editor.setSurfaceOption(main, "image", "enter", json("fade"))
        editor.setSurfaceMedia(chat, "video", "user-assets/test.mp4")
        editor.setSurfaceOption(chat, "video", "speed", json(1.2))
        editor.setSurfaceOption(chat, "video", "volume", json(0.3))
        editor.setSurfaceOption(chat, "video", "align", json("bottom"))
        editor.setSurfaceMedia(contacts, "animated", "user-assets/test.gif")
        roundTrip(editor.state.overrides) { model ->
            val image = model.surface("main").background as Background.Image
            assertEquals(12f, image.blur)
            assertEquals("scroll", image.scale.key)
            assertEquals("bottom", image.anchor.key)
            assertTrue(image.follow)
            assertEquals(0.1f, image.parallax)
            assertEquals(0.2f, image.dim)
            assertEquals("fade", image.motion.enter.key)
            val video = model.surface("chat").background as Background.Video
            assertEquals(1.2f, video.speed)
            assertEquals(0.3f, video.volume)
            assertEquals("bottom", video.align.key)
            assertTrue(model.surface("contacts").background is Background.Animated)
        }
    }

    @Test fun gradientAndMaterialControlsProduceUsableHostFills() = runTest {
        val editor = editor(backgroundScope)
        val stops = Json.parseToJsonElement("""[["#112233",0],["#667788",1]]""")
        editor.setSurfaceOption("surfaces.global.background", "gradient", "stops", stops)
        editor.setSurfaceOption("surfaces.global.background", "gradient", "angle", json(135))
        editor.setBubbleFill("self", jsonObject("type" to json("gradient"), "stops" to stops))
        editor.set("tokens.material.glass.type", json("liquid"))
        editor.set("tokens.material.glass.blur", json(16))
        for ((target, _) in GlassTargets) {
            val on = glassTargetValues(path(target), editor.effective, emptyList()).on
            assertNotNull(target, on)
            editor.set(target, on)
        }
        roundTrip(editor.state.overrides) { model ->
            assertEquals(135f, (model.global?.background as Background.Gradient).angle)
            assertTrue(model.components.bubble?.self?.background is Background.Gradient)
            for (fill in glassFills(model.components)) {
                val material = (fill as Background.MaterialFill).material
                assertEquals(MaterialType.LIQUID, material.type)
                assertEquals(16f, material.blur)
            }
        }
        for ((target, _) in GlassTargets) {
            editor.set(target, glassTargetValues(path(target), editor.effective, emptyList()).off)
        }
        roundTrip(editor.state.overrides) { model ->
            glassFills(model.components).forEach { assertColor(0xFFFFF0F4, it) }
        }
    }

    @Test fun listAndPageAssetControlsWriteBackgroundShorthands() = runTest {
        val editor = editor(backgroundScope)
        for (target in listOf(
            "components.listItem.card.background", "components.listItem.swipe.delete.background",
            "components.listItem.swipe.markUnread.background", "components.listItem.swipe.pin.background",
            "components.popupMenu.background", "components.chatTips.unread.background",
            "components.inputField.background", "surfaces.splash.background",
            "components.contacts.topCard.background", "components.dialog.background",
            "components.secondary.itemBackground", "components.settingsPage.itemBackground",
        )) {
            editor.set(target, json("user-assets/test.png"))
        }
        editor.set("surfaces.chat.special", Json.parseToJsonElement(
            """[{"keywords":["展览"],"scope":"input","background":"user-assets/test.png"}]""",
        ))
        roundTrip(editor.state.overrides) { model ->
            val c = model.components
            val fills = listOf(c.listItem?.card?.background, c.listItem?.swipe?.delete?.background,
                c.listItem?.swipe?.markUnread?.background, c.listItem?.swipe?.pin?.background, c.popupMenu?.background,
                c.chatTips?.unread?.background, c.inputField?.background, model.surface("splash").background,
                c.contacts?.topCard?.background, c.dialog?.background, c.secondary?.itemBackground,
                c.settingsPage?.itemBackground, model.surface("chat").special.single().background)
            fills.forEach { assertTrue(it is Background.Image) }
        }
    }

    private fun editor(scope: kotlinx.coroutines.CoroutineScope): PanelContext {
        val state = StudioState(JsonObject(emptyMap()), FakeKmeextManager().scheme, scope)
        val effective = Json.parseToJsonElement(baseStyle.replace("assets/test.png", "a/test.png")).jsonObject
        return PanelContext(state, effective, HostApp.QQ, { _, _ -> }, { _, _, _ -> },
            assetReference = { "fixture.background:assets/test.png" })
    }

    private fun roundTrip(overrides: JsonObject, check: (io.github.kazewwk.kmeext.theme.model.ThemeModel) -> Unit) {
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABAQMAAAAl21bKAAAAA1BMVEUAAACnej3aAAAACklEQVR4nGNgAAAAAgABSK+kcQAAAABJRU5ErkJggg==")
        val gif = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
        val theme = LoadedTheme.load(MemoryThemeSource(mapOf(
            "manifest.json" to """
                {"format":1,"id":"fixture.background","name":"Background","version":"1.0.0","kind":"base","targets":["qq","wechat"]}
            """.trimIndent().toByteArray(),
            "theme.json" to baseStyle.toByteArray(),
            "assets/test.png" to png,
        )))
        val userAssets = MemoryThemeSource(mapOf(
            "user-assets/test.png" to png,
            "user-assets/test.gif" to gif,
            // Minimal MP4 file-type box. The delivery test exercises style parsing, not video decoding.
            "user-assets/test.mp4" to byteArrayOf(0, 0, 0, 16, 102, 116, 121, 112, 105, 115, 111, 109, 0, 0, 0, 0),
        ))
        val resolved = ThemeResolver(InMemoryThemeRepository(listOf(theme))).resolve(
            MixProfile("Background", theme.id, overrides = overrides), userAssets,
        )
        val file = temporary.newFile().toPath()
        BundleWriter.write(resolved, file)
        BundleReader.open(file, verify = true).use { host ->
            for (target in HostTarget.entries) for (dark in listOf(false, true)) {
                val view = host.view(target, dark)
                assertTrue(view.issues.toString(), view.issues.isEmpty())
                check(view.model)
            }
        }
    }

    private fun glassFills(c: Components) = listOf(
        c.titleBar?.background, c.tabBar?.background, c.inputBar?.background, c.bubble?.peer?.background, c.card?.background,
    )

    private fun assertColor(argb: Long, fill: Background?) =
        assertEquals(argb.toInt(), (fill as Background.Color).color.argb)

    private val baseStyle = """
        {"tokens":{"color":{"surface":"#FFF0F4"},"material":{"glass":{"type":"frosted","tint":"#DDEEFF"}}},
         "surfaces":{"main":{"background":"assets/test.png"},"global":{"background":{"type":"gradient",
          "stops":[["#101010",0],["#202020",1]]}}},
         "components":{"bubble":{"self":{"background":"#F2C1D0","image":"assets/test.png","insets":[0,0,0,0]},
          "peer":{"background":{"type":"color","color":"#FFE0E7"}}}}}
    """.trimIndent()
}
