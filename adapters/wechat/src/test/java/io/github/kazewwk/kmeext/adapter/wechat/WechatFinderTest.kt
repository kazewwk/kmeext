package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.ColorMapper
import io.github.kazewwk.kmeext.engine.FinderFailure
import io.github.kazewwk.kmeext.engine.FinderRunner
import io.github.kazewwk.kmeext.engine.FinderType
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.Tokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class WechatFinderTest {
    private val specs get() = WechatFinders.specs

    private fun snapshot(version: Int = 3180) =
        checkNotNull(javaClass.getResourceAsStream("/finder-snapshots/$version.json")).bufferedReader().use {
            Json.parseToJsonElement(it.readText()).jsonObject.mapValues { entry -> entry.value.jsonPrimitive.content }
        }

    @Test fun finderKeysAreUnique() = assertEquals(specs.size, specs.map { it.key }.toSet().size)

    @Test fun descriptorSnapshotContainsOnlyKnownMembers() {
        val descriptors = snapshot()
        assertTrue(descriptors.isNotEmpty())
        assertTrue(specs.map { it.key }.containsAll(descriptors.keys))
        for (spec in specs) {
            val value = descriptors[spec.key]
            if (value == null) {
                assertTrue(spec.key, spec.allowFailure)
                continue
            }
            assertTrue(value, value.startsWith("L") && value.contains(';') && value.none(Char::isWhitespace))
            when (spec.type) {
                FinderType.METHOD -> assertTrue(value, "->" in value && "(" in value && ")" in value)
                FinderType.FIELD -> assertTrue(value, "->" in value && ":" in value && "(" !in value)
                FinderType.CLASS -> assertTrue(value, value.endsWith(";") && "->" !in value)
                FinderType.CONSTRUCTOR -> fail("Unexpected constructor in WeChat snapshot")
            }
        }
    }

    @Test fun snapshotRoundTripsThroughEngineFinderRunner() {
        val descriptors = snapshot()
        val report = FinderRunner.collect(specs) { listOfNotNull(descriptors[it.key]) }
        assertEquals(descriptors, report.results)
        assertEquals(specs.map { it.key }.toSet() - descriptors.keys, report.failures.keys)
        assertTrue(report.failures.values.all { it == FinderFailure.MISSING })
    }

    @Test fun wechat3220ResolvesThePanelAndTheLegacyConversationList() {
        val descriptors = snapshot(3220)
        val report = FinderRunner.collect(specs) { listOfNotNull(descriptors[it.key]) }
        assertEquals(descriptors, report.results)
        assertEquals(mapOf("list.conversation.recycler" to FinderFailure.MISSING), report.failures)
        assertEquals("Lcom/tencent/mm/plugin/multitask/ui/bg/DynamicBgContainer;",
            report.results["transparent.dynamicContainer"])
        assertEquals("Lcom/tencent/mm/ui/widget/pulldown/WeUIBounceViewV2;->G:Landroid/view/View;",
            report.results["panel.bounceBackdrop"])
        assertTrue(report.results.getValue("list.conversation").contains("->getView("))
    }

    @Test fun distinctCandidatesAreAmbiguous() {
        val report = FinderRunner.collect(specs.take(1)) { listOf("La;->m()V", "Lb;->m()V") }
        assertEquals(FinderFailure.AMBIGUOUS, report.failures.values.single())
    }

    @Test fun duplicateCandidateIsOneHit() {
        val report = FinderRunner.collect(specs.take(1)) { listOf("La;->m()V", "La;->m()V") }
        assertEquals("La;->m()V", report.results.values.single())
    }

    @Test fun managerUsesSameOrderedCatalogueAndVersion() {
        val catalog = WechatFinderCatalog.forHost(HostApp.entries.single { it.packageName == WECHAT })
        assertEquals(WechatFinders.VERSION, catalog.version)
        assertEquals(specs.map { it.key to it.title }, catalog.finders.map { it.key to it.title })
        assertTrue(catalog.finders.all { finder -> finder.title.any { it in '一'..'龥' } })
        assertTrue(WechatFinderCatalog.forHost(HostApp.entries.single { it.packageName != WECHAT }).finders.isEmpty())
    }

    @Test fun resourceColorEntriesAreStandardTokens() {
        val mapping = WechatColors.spec.resources
        assertEquals("primary", mapping["Brand_100"])
        assertEquals("textPrimary", mapping["FG_0"])
        assertEquals("textSecondary", mapping["FG_1"])
        assertEquals("link", mapping["Link_100"])
        assertEquals("divider", mapping["FG_3"])
        assertTrue(Tokens.STANDARD_COLORS.containsAll(mapping.values))
    }

    @Test fun colorMapperRetainsAlphaAndUnknownEntries() {
        val mapper = ColorMapper(WechatColors.spec)
        val model = ThemeModel(tokens = Tokens(colors = mapOf("primary" to StateValue(ThemeColor(0xff112233.toInt())))))
        assertEquals(0x42112233, mapper.resource("Brand_100", 0x4207C160, model))
        assertEquals(0x4207C160, mapper.resource("unknown", 0x4207C160, model))
        assertEquals(0x42112233, mapper.token(WechatColors.BRAND_TOKEN, 0x4207C160, model))
    }

    @Test fun fingerprintChangesWithPatchAndApkMetadata() {
        val apk = kotlin.io.path.createTempFile().toFile()
        try {
            apk.writeText("apk")
            val base = WechatFingerprint.format("tinker", "", listOf(apk))
            assertNotEquals(base, WechatFingerprint.format("new", "", listOf(apk)))
            assertNotEquals(base, WechatFingerprint.format("tinker", "patch", listOf(apk)))
            apk.appendText("split")
            assertNotEquals(base, WechatFingerprint.format("tinker", "", listOf(apk)))
        } finally {
            assertTrue(apk.delete())
        }
    }
}
