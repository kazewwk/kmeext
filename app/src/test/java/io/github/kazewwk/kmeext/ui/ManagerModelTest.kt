package io.github.kazewwk.kmeext.ui

import androidx.compose.ui.unit.IntSize
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.manager.data.ImportStage
import io.github.kazewwk.kmeext.render.ScaleMode
import io.github.kazewwk.kmeext.render.ScrollAnchor
import io.github.kazewwk.kmeext.ui.library.ThemeBaseStatus
import io.github.kazewwk.kmeext.ui.library.baseStatus
import io.github.kazewwk.kmeext.ui.library.countMissingLooseMedia
import io.github.kazewwk.kmeext.ui.library.diagnostic
import io.github.kazewwk.kmeext.ui.preview.PreviewFill
import io.github.kazewwk.kmeext.ui.preview.PreviewPage
import io.github.kazewwk.kmeext.ui.preview.parsePreviewStyle
import io.github.kazewwk.kmeext.ui.preview.previewSampleSize
import io.github.kazewwk.kmeext.ui.studio.glassTargetValues
import io.github.kazewwk.kmeext.ui.studio.isGlassFill
import io.github.kazewwk.kmeext.ui.studio.path
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagerModelTest {
    @Test fun glassTargetsAcceptFourGlassFormsAndRejectSolidColors() {
        for (form in listOf(
            """"@material/prism"""",
            """{"type":"material","ref":{"type":"frosted"}}""",
            """{"type":"liquid","blur":18}""",
            """{"normal":{"type":"frosted","blur":12},"selected":"#112233"}""",
        )) assertTrue(form, Json.parseToJsonElement(form).isGlassFill())
        assertFalse(JsonPrimitive("@color/surface").isGlassFill())
        assertFalse(Json.parseToJsonElement("""{"type":"color","color":"#112233"}""").isGlassFill())
    }

    @Test fun glassTargetUsesItsOwnReferenceAndInheritedFallback() {
        val theme = json("""{"tokens":{"color":{"panel":"#EADCCD"},"material":{"other":{"type":"frosted"},"prism":{"type":"liquid"}}}}""")
        val target = path("components.inputBar.background")
        val expected = glassTargetValues(target, theme, listOf(JsonPrimitive("@material/prism"), JsonPrimitive("@color/panel")))
        assertEquals(JsonPrimitive("@material/prism"), expected.on)
        assertEquals(JsonPrimitive("@color/panel"), expected.off)
        assertEquals(JsonPrimitive("@color/surface"), glassTargetValues(target, theme, emptyList()).off)
    }

    @Test fun previewUsesPagePlacementPosterAndMediaEntries() {
        val theme = json("""
            {"surfaces":{"main":{"background":{"type":"image","src":"a/home.png","scale":"scroll","anchor":"bottom"}},
            "chat":{"background":{"type":"video","src":"a/chat.mp4","poster":{"normal":"a/poster.png"},"scale":"fit"}}},
            "components":{"avatar":{"frame":"a/avatar.png"},"bubble":{"self":{"image":"a/self.9.png"}}},
            "icons":{"input.more":"a/more.png"},
            "effects":{"particles":[{"preset":"float","surfaces":["chat"],"sprites":["a/float.png"]}]}}
        """)
        val style = parsePreviewStyle(theme)
        val home = style.pages[PreviewPage.LIST] as PreviewFill.Image
        val chat = style.pages[PreviewPage.CHAT] as PreviewFill.Video
        assertEquals(ScaleMode.SCROLL, home.placement.scale)
        assertEquals(ScrollAnchor.BOTTOM, home.placement.anchor)
        assertEquals("a/home.png", home.asset.hd)
        assertEquals(ScaleMode.FIT, chat.placement.scale)
        assertEquals("a/poster.png", chat.poster?.hd)
        assertEquals("a/self.9.png", style.bubbleSelf.image?.hd)
        assertEquals("a/avatar.png", style.avatarFrame?.hd)
        assertEquals("a/float.png", style.sprites.single().sprites.single().normal?.hd)
        val source = IntSize(3840, 16000)
        val target = IntSize(480, 1000)
        val sample = previewSampleSize(source, target, ScaleMode.SCROLL)
        assertTrue(sample > 1)
        assertTrue((source.width / sample) * (source.height / sample) <= 720_000)
    }

    @Test fun structuredZipFailureKeepsCompleteDetailAndOtherIssues() {
        val result = ImportResult.Failure("无法读取压缩包目录", listOf(
            ValidationIssue(ValidationIssue.Severity.ERROR, "import:DIRECTORY", "Entry 18\nInvalid UTF-8"),
            ValidationIssue(ValidationIssue.Severity.ERROR, "theme.json:surfaces.chat", "缺少字段"),
        ))
        val failure = result.diagnostic("导入失败", "文件名编码错误")
        assertEquals(ImportStage.DIRECTORY, failure.stage)
        assertEquals("无法读取压缩包目录", failure.summary)
        assertEquals("Entry 18\nInvalid UTF-8\n\ntheme.json:surfaces.chat\n缺少字段", failure.detail)
        val old = ImportResult.Failure("java.nio.charset.MalformedInputException: Input length = 1", emptyList())
            .diagnostic("导入失败", "文件名编码错误")
        assertEquals(ImportStage.DIRECTORY, old.stage)
        assertEquals("文件名编码错误", old.summary)
    }

    @Test fun missingLooseMediaCountsOnlyUnavailableFilesForSingleFileImports() {
        val report = """
            {"entries":[
              {"status":"unmapped","reason":"No matching embedded or uniquely named loose media for camera.png; inherits the base slot if available"},
              {"status":"unmapped","reason":"No matching embedded or uniquely named loose media for CAMERA.png; inherits the base slot if available"},
              {"status":"unmapped","reason":"No matching embedded or uniquely named loose media was available"},
              {"status":"unmapped","reason":"No Kmeext slot for this Kmeer identifier"},
              {"status":"mapped","reason":"Converted from an embedded asset"}
            ]}
        """
        assertEquals(2, countMissingLooseMedia(json(report), singleFile = true))
        assertEquals(0, countMissingLooseMedia(json(report), singleFile = false))
        assertEquals(2, countMissingLooseMedia(json(report.replaceFirst("{", """{"needsDistributionZip":true,""")), singleFile = false))
    }

    @Test fun detailDistinguishesBuiltInInstalledAndMissingParents() = runBlocking {
        val manager = screenshotManager()
        val themes = manager.themes.themes.value
        val sakura = checkNotNull(manager.themes.details(SAKURA))
        val kmeer = checkNotNull(manager.themes.details(KMEER_FIXTURE))
        val missing = checkNotNull(manager.themes.details(MISSING_BASE_THEME))
        assertEquals(ThemeBaseStatus.State.BUILT_IN, sakura.baseStatus(themes)?.state)
        val installedParent = themes.first { it.id == kmeer.summary.parentId }.copy(builtIn = false)
        assertEquals(ThemeBaseStatus.State.INSTALLED, kmeer.copy(chain = emptyList()).baseStatus(listOf(installedParent))?.state)
        assertEquals(ThemeBaseStatus("kmeer.compat.absent", ThemeBaseStatus.State.MISSING), missing.baseStatus(themes))
    }

    private fun json(content: String) = Json.parseToJsonElement(content).jsonObject
}
