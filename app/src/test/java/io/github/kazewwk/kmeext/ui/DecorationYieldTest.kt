package io.github.kazewwk.kmeext.ui

import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.MixLayer
import io.github.kazewwk.kmeext.theme.MixProfile
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.DecorationYield
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import io.github.kazewwk.kmeext.ui.preview.parsePreviewStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DecorationYieldTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun builtInThemesKeepTheirOwnDecorationsAndYieldOnlyTheInheritedOnes() {
        val glass = LoadedTheme.load(File("../themes", GLASS_BASE).toPath())
        val sakura = LoadedTheme.load(File("../themes", SAKURA).toPath())
        val resolver = ThemeResolver(InMemoryThemeRepository(listOf(glass, sakura)))
        for (host in HostTarget.entries) for (dark in listOf(false, true)) {
            val base = resolver.resolve(glass).view(host, dark).model
            assertEquals(DecorationYield.PAGE_BACKGROUND, base.decorationsFor("main").single().yieldTo)
            assertEquals(DecorationYield.PAGE_BACKGROUND, base.decorationsFor("chat").single().yieldTo)
            val leaf = resolver.resolve(sakura).view(host, dark).model
            assertTrue(leaf.decorationsFor("main").single().src.normal!!.hd!!.endsWith("/deco/branch.png"))
            assertTrue(leaf.decorationsFor("chat").isEmpty())
            assertEquals(1, leaf.decorationsFor("drawer").size)
        }
    }

    @Test fun pageAndHostOverridesSurviveBundleAndPreviewRoundTrips() {
        val base = theme("test.base", "base", "", """
            {"surfaces":{"main":{"background":"#112233"}},"decorations":{
              "global":[{"src":"assets/keep.png"}],
              "main":[{"src":"assets/yield.png","yieldTo":"pageBackground"},
                      {"src":"assets/keep.png","layer":"front"}],
              "chat":[{"src":"assets/yield.png","yieldTo":"pageBackground"}]}}
        """.trimIndent())
        val child = theme("test.sub", "sub", ",\"extends\":{\"id\":\"test.base\",\"version\":\"*\"}", """
            {"surfaces":{"global":{"background":"#445566"}},"apps":{"qq":{"surfaces":{
              "main":{"dark":{"background":"#778899"}},"chat":{"background":"none"}}}}}
        """.trimIndent())
        val resolved = ThemeResolver(InMemoryThemeRepository(listOf(base, child))).resolve(child)
        val bundle = temp.root.resolve("test.kxbundle").toPath()
        BundleWriter.write(resolved, bundle)
        BundleReader.open(bundle).use { reader ->
            for (host in HostTarget.entries) for (dark in listOf(false, true)) {
                val model = reader.view(host, dark).model
                val visible = model.decorationsFor("main")
                val expected = if (host == HostTarget.QQ && dark) 2 else 3
                assertEquals(expected, visible.size)
                assertEquals(2, model.decorationsFor("chat").size)
                val preview = parsePreviewStyle(BundleWriter.preview(resolved, host, dark).theme)
                assertEquals(visible, preview.decorations["main"])
            }
        }
    }

    @Test fun mixingOnlyTheBackgroundKeepsItsOriginAndExcludingItKeepsTheDecoration() {
        val base = theme("test.base", "base", "", """
            {"surfaces":{"main":{"background":"#112233"}},
             "decorations":{"main":[{"src":"assets/yield.png","yieldTo":"pageBackground"}]}}
        """.trimIndent())
        val overlay = theme("test.overlay", "base", "", """
            {"surfaces":{"main":{"background":"#445566","transparent":true}}}
        """.trimIndent())
        val resolver = ThemeResolver(InMemoryThemeRepository(listOf(base, overlay)))
        val path = "surfaces.main.background"
        fun visible(layer: MixLayer) = resolver.resolve(MixProfile("Mix", base.id, listOf(layer)))
            .view(HostTarget.QQ).model.decorationsFor("main")
        assertTrue(visible(MixLayer(overlay.id, include = listOf(path))).isEmpty())
        assertEquals(1, visible(MixLayer(overlay.id, exclude = listOf(path))).size)
    }

    private fun theme(id: String, kind: String, parent: String, style: String): LoadedTheme =
        LoadedTheme.load(MemoryThemeSource(mapOf(
            "manifest.json" to """{"format":1,"id":"$id","name":"$id","version":"1.0.0",
                "kind":"$kind","targets":["qq","wechat"]$parent}""".encodeToByteArray(),
            "theme.json" to style.encodeToByteArray(),
            "assets/keep.png" to byteArrayOf(1),
            "assets/yield.png" to byteArrayOf(2),
        )))
}
