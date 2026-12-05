package io.github.kazewwk.velum.engine

import io.github.kazewwk.velum.engine.MediaScheduler.State
import io.github.kazewwk.velum.theme.model.AssetRef
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.LayoutSpec
import io.github.kazewwk.velum.theme.model.MessageScope
import io.github.kazewwk.velum.theme.model.SpecialBackground
import io.github.kazewwk.velum.theme.model.ThemeColor
import org.junit.Assert.*
import org.junit.Test

class MediaAndMatchingTest {
    private var now = 0L
    private val focus = FakeFocus()
    private val media = MediaScheduler({ now }, focus)
    private val layer = FakeLayer()
    private val second = FakeLayer()
    private val assets = AssetRef("hd.png", "fhd.png", "qhd.png")
    private val party = SpecialBackground(listOf("Happy Birthday"), Background.Color(ThemeColor.WHITE))

    @Test fun startsPausedUntilVisible() {
        media.register(layer, .5f)
        assertEquals(State.PAUSED, layer.state)
        assertTrue(layer.muted)
        media.visibility(layer, 100)
        assertEquals(State.PLAYING, layer.state)
        assertFalse(layer.muted)
    }

    @Test fun pausesAsSoonAsInvisible() {
        media.register(layer, 0f)
        media.visibility(layer, 100)
        media.visibility(layer, 0)
        assertEquals(State.PAUSED, layer.state)
    }

    @Test fun releasesOnlyAtThirtySecondBoundary() {
        media.register(layer, 0f)
        media.visibility(layer, 80)
        now = 1_000
        media.visibility(layer, 0)
        now = 30_999
        media.tick()
        assertEquals(State.PAUSED, layer.state)
        assertEquals(1L, media.nextReleaseDelay())
        now = 31_000
        media.tick()
        assertEquals(State.RELEASED, layer.state)
        assertNull(media.nextReleaseDelay())
    }

    @Test fun releasedLayerCanStartAgain() {
        media.register(layer, 0f)
        now = 30_000
        media.tick()
        media.visibility(layer, 80)
        assertEquals(State.PLAYING, layer.state)
    }

    @Test fun visibleLayerWithGreatestAreaWins() {
        media.register(layer, .5f)
        media.register(second, .2f)
        media.visibility(layer, 80)
        media.visibility(second, 100)
        assertEquals(State.PAUSED, layer.state)
        assertEquals(State.PLAYING, second.state)
        assertEquals(1, focus.abandoned)
    }

    @Test fun ineligibleWinnerLetsSmallerLayerPlay() {
        media.register(layer, .5f)
        media.register(second, 0f)
        media.visibility(layer, 200, eligible = false)
        media.visibility(second, 80)
        assertEquals(State.PLAYING, second.state)
        assertEquals(State.PAUSED, layer.state)
    }

    @Test fun silentVideoDoesNotRequestFocus() {
        media.register(layer, 0f)
        media.visibility(layer, 80)
        assertEquals(0, focus.requests)
        assertTrue(layer.muted)
    }

    @Test fun disabledVideoAudioCannotClaimFocusForCombinedAnimatedLayer() {
        media.register(layer, .5f)
        media.visibility(layer, 80, audioEligible = false)
        assertEquals(State.PLAYING, layer.state)
        assertTrue(layer.muted)
        assertEquals(0, focus.requests)
    }

    @Test fun focusDenialKeepsVideoMuted() {
        focus.grant = false
        media.register(layer, 1f)
        media.visibility(layer, 80)
        assertEquals(State.PLAYING, layer.state)
        assertTrue(layer.muted)
    }

    @Test fun focusLossMutesAndGainResumesSound() {
        media.register(layer, 1f)
        media.visibility(layer, 80)
        media.onFocusChanged(false)
        assertTrue(layer.muted)
        media.onFocusChanged(true)
        assertFalse(layer.muted)
    }

    @Test fun voiceMessagesStealAudioWithoutStoppingVideo() {
        media.register(layer, 1f)
        media.visibility(layer, 80)
        media.setVoiceActive(true)
        assertTrue(layer.muted)
        assertEquals(State.PLAYING, layer.state)
        media.setVoiceActive(false)
        assertFalse(layer.muted)
    }

    @Test fun callMutesAudio() {
        media.register(layer, 1f)
        media.visibility(layer, 80)
        focus.callActive = true
        media.tick()
        assertTrue(layer.muted)
        assertEquals(1, focus.abandoned)
    }

    @Test fun backgroundAppPausesEvenWithPreviouslyVisibleLayer() {
        media.register(layer, 1f)
        media.visibility(layer, 90)
        media.setForeground(false)
        assertEquals(State.PAUSED, layer.state)
        assertTrue(layer.muted)
    }

    @Test fun assetPrefersHdOnSmallScreen() = assertEquals("hd.png", AssetResolver.resolve(assets, 720) { true })
    @Test fun assetPrefersFhdOn1080() = assertEquals("fhd.png", AssetResolver.resolve(assets, 1080) { true })
    @Test fun assetFollowsFormatBoundariesAt721And1081() {
        assertEquals("fhd.png", AssetResolver.resolve(assets, 721) { true })
        assertEquals("qhd.png", AssetResolver.resolve(assets, 1081) { true })
    }
    @Test fun assetPrefersQhdOn1440() = assertEquals("qhd.png", AssetResolver.resolve(assets, 1440) { true })
    @Test fun assetFallsBackQhdBeforeFhd() = assertEquals("qhd.png", AssetResolver.resolve(assets, 720) { it != "hd.png" })
    @Test fun assetFallsBackToHdIfOnlyThatExists() = assertEquals("hd.png", AssetResolver.resolve(assets, 1440) { it == "hd.png" })
    @Test fun assetWithNoExistingVariantReturnsNull() = assertNull(AssetResolver.resolve(assets, 1440) { false })

    @Test fun layoutClampsAllLimitsAndWarns() {
        val warnings = mutableListOf<String>()
        assertEquals(LayoutSpec(320f, 0f, -48f), LayoutTuner.clamp(LayoutSpec(400f, -3f, -60f)) { warnings += it })
        assertEquals(3, warnings.size)
    }

    @Test fun layoutAcceptsBounds() = assertEquals(LayoutSpec(0f, 24f, 48f), LayoutTuner.clamp(LayoutSpec(0f, 24f, 48f)))
    @Test fun layoutIgnoresNonFiniteFields() = assertEquals(LayoutSpec(), LayoutTuner.clamp(LayoutSpec(Float.NaN, Float.POSITIVE_INFINITY)))

    @Test fun specialBackgroundMatchesCaseInsensitively() =
        assertSame(party, SpecialBackgroundTrigger.match(listOf(party), "HAPPY Birthday!", true))

    @Test fun specialBackgroundRespectsMessageDirection() {
        val sent = party.copy(scope = MessageScope.SENT)
        assertSame(sent, SpecialBackgroundTrigger.match(listOf(sent), "Happy Birthday", false))
        assertNull(SpecialBackgroundTrigger.match(listOf(sent), "Happy Birthday", true))
    }

    @Test fun specialBackgroundIgnoresEmptyKeyword() =
        assertNull(SpecialBackgroundTrigger.match(listOf(party.copy(keywords = listOf(""))), "anything", true))

    @Test fun inputTriggerHonorsScopeAndClearsWhenKeywordIsRemoved() {
        val applied = mutableListOf<Background?>()
        val trigger = SpecialBackgroundTrigger({ _, _ -> AutoCloseable {} }, applied::add)
        trigger.enterRules("qq:input", listOf(SpecialBackgroundTrigger.Rule(party, SpecialBackgroundTrigger.Source.INPUT)))
        assertFalse(trigger.message("Happy Birthday", true))
        assertTrue(trigger.input("happy birthday"))
        assertFalse(trigger.input("edited"))
        assertEquals(listOf(party.background, null), applied)
    }

    @Test fun caseSensitiveInputRuleUsesOriginalCase() {
        val rule = SpecialBackgroundTrigger.Rule(party, SpecialBackgroundTrigger.Source.INPUT, caseSensitive = true)
        assertFalse(rule.matches("happy birthday", SpecialBackgroundTrigger.Source.INPUT))
        assertTrue(rule.matches("Happy Birthday", SpecialBackgroundTrigger.Source.INPUT))
    }

    @Test fun clearingInputDoesNotClearASpecialTriggeredByAMessage() {
        val applied = mutableListOf<Background?>()
        val trigger = SpecialBackgroundTrigger({ _, _ -> AutoCloseable {} }, applied::add)
        trigger.enter("qq:chat", listOf(party))
        assertTrue(trigger.message("happy birthday", true))
        assertFalse(trigger.input(""))
        assertEquals(listOf(party.background), applied)
    }

    @Test fun newerSpecialFieldsAreReadFromResolvedView() {
        val json = io.github.kazewwk.velum.theme.ThemeJson.parse(
            """{"surfaces":{"chat":{"special":[{"keywords":["Pika"],"background":"#ffffff","scope":"input","caseSensitive":true}]}}}""",
            "resolved.json",
        ) as kotlinx.serialization.json.JsonObject
        val view = io.github.kazewwk.velum.theme.ThemeView(io.github.kazewwk.velum.theme.HostTarget.QQ, false, json,
            io.github.kazewwk.velum.theme.model.ThemeModel.parse(json), emptyList(), emptyList())
        val rule = SpecialBackgroundTrigger.rules(view).single()
        assertEquals(SpecialBackgroundTrigger.Source.INPUT, rule.source)
        assertTrue(rule.caseSensitive)
        assertTrue(rule.matches("Pika", SpecialBackgroundTrigger.Source.INPUT))
        assertFalse(rule.matches("pika", SpecialBackgroundTrigger.Source.INPUT))
    }

    @Test fun leavingConversationRestoresBackground() {
        val applied = mutableListOf<Background?>()
        val trigger = SpecialBackgroundTrigger({ _, _ -> AutoCloseable {} }, applied::add)
        trigger.enter("qq:one", listOf(party))
        assertTrue(trigger.message("Happy birthday", true))
        trigger.enter("qq:two", listOf(party))
        assertEquals(listOf(party.background, null), applied)
    }

    @Test fun timerClearsTemporarySpecialBackground() {
        val applied = mutableListOf<Background?>()
        var expiry: (() -> Unit)? = null
        val trigger = SpecialBackgroundTrigger({ ms, action ->
            assertEquals(2000L, ms)
            expiry = action
            AutoCloseable { expiry = null }
        }, applied::add)
        trigger.enter("qq:test", listOf(party.copy(duration = 2)))
        assertTrue(trigger.message("Happy Birthday", false))
        expiry!!.invoke()
        assertEquals(listOf(party.background, null), applied)
    }

    @Test fun pagePrefersFragmentOverActivityFallback() {
        val rules = PageRules(listOf(PageRule("main", activity = "*.SplashActivity"),
            PageRule("splash", activity = "*.SplashActivity", fragment = "*.Login")))
        assertEquals("splash", rules.match("qq.SplashActivity", "qq.Login"))
        assertEquals("main", rules.match("qq.SplashActivity", "qq.Home"))
    }

    @Test fun pageMatchesTabAndActivityConstraints() {
        val rules = PageRules(listOf(PageRule("contacts", "qq.Main", tab = "contacts"), PageRule("main", "qq.Main")))
        assertEquals("contacts", rules.match("qq.Main", tab = "contacts"))
        assertNull(rules.match("qq.Other", tab = "contacts"))
    }

    @Test fun excludedPagesMatchActivityPatternOrPageKey() {
        val rules = PageRules(excluded = setOf("*.ScanActivity", "splash"))
        assertTrue(rules.excludes("qq.ScanActivity", null))
        assertTrue(rules.excludes("qq.Main", "splash"))
        assertFalse(rules.excludes("qq.Main", "main"))
    }

    @Test fun colorReplacementPreservesSourceAlpha() =
        assertEquals(0x127f5060, ColorMapper.replaceRgb(0x12203040, 0x337f5060))

    @Test fun zeroAlphaStaysZeroAndOpaqueStaysOpaque() {
        assertEquals(0x000000ff, ColorMapper.replaceRgb(0, -16776961))
        assertEquals(0xff0000ff.toInt(), ColorMapper.replaceRgb(-1, 0xff))
    }

    private class FakeLayer : MediaScheduler.Layer {
        var state = State.RELEASED
        var muted = true
        override fun playback(state: State, muted: Boolean) { this.state = state; this.muted = muted }
    }

    private class FakeFocus : MediaScheduler.AudioFocus {
        var grant = true
        var abandoned = 0
        var requests = 0
        override var callActive = false
        override fun request(): Boolean { requests++; return grant }
        override fun abandon() { abandoned++ }
    }
}
