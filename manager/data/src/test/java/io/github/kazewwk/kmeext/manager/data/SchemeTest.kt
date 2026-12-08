package io.github.kazewwk.kmeext.manager.data

import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.ThemeValidator
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class SchemeTest : ManagerTest() {
    @Test fun activeSchemeAndLiveFlagRoundTrip() = runTest {
        val f = fixture(backgroundScope)
        f.library.import(archive())
        val overrides = json(primary)
        f.scheme.update { it.copy(name = "自定义", layers = listOf(MixLayer(THEME_ID, listOf("tokens.**"), listOf("tokens.dark"))),
            overrides = overrides, perConversation = mapOf("qq:12345" to json("""{"background":"#112233"}"""))) }.getOrThrow()
        f.scheme.setLiveSync(true)
        val reopened = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, f.storage.delivery, backgroundScope)
        assertEquals(f.scheme.active.value, reopened.active.value)
        assertTrue(reopened.liveSync.value)
    }

    @Test fun invalidUpdateKeepsPersistedSchemeAndCache() = runTest {
        val f = fixture(backgroundScope)
        f.scheme.update { it.copy(name = "原方案") }.getOrThrow()
        val old = f.scheme.active.value
        val file = File(f.root, "scheme.json")
        val previous = file.readText()
        assertTrue(f.scheme.update { it.copy(baseId = "missing.theme") }.isFailure)
        assertEquals(old, f.scheme.active.value)
        assertEquals(previous, file.readText())
        assertFalse(f.root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test fun interruptedAtomicWriteKeepsOriginalFile() {
        val file = temp.newFile()
        file.writeText("original")
        assertThrows(IllegalStateException::class.java) {
            file.writeAtomically { it.write("partial".toByteArray()); error("interrupted") }
        }
        assertEquals("original", file.readText())
        assertEquals(listOf(file.name), file.parentFile!!.list()!!.toList())
    }

    @Test fun failedFilesystemWriteDoesNotAdvanceActiveState() = runTest {
        val f = fixture(backgroundScope)
        val old = f.scheme.active.value
        File(f.root, "scheme.json").mkdir()
        assertTrue(f.scheme.update { it.copy(name = "新方案") }.isFailure)
        assertEquals(old, f.scheme.active.value)
    }

    @Test fun useSubThemeLoadsItsParentAndClearsPriorEdits() = runTest {
        val f = fixture(backgroundScope)
        f.scheme.update { it.copy(overrides = json(primary)) }.getOrThrow()
        f.scheme.useTheme("kmeext.sub.sakura").getOrThrow()
        assertEquals(DEFAULT_THEME, f.scheme.active.value.baseId)
        assertEquals(listOf(MixLayer("kmeext.sub.sakura")), f.scheme.active.value.layers)
        assertEquals(emptyJson, f.scheme.active.value.overrides)
        assertEquals("#AA356C", color(f))
    }

    @Test fun selectedSubThemeKeepsInheritedDeletionsAfterRestart() = runTest {
        val f = fixture(backgroundScope)
        f.library.import(archive())
        f.library.import(archive(id = CHILD_ID, parent = THEME_ID, theme = """{"tokens":{"color":{"primary":null}}}"""))
        f.scheme.useTheme(CHILD_ID).getOrThrow()
        val reopened = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, f.storage.delivery, backgroundScope)
        val preview = reopened.preview(HostApp.QQ, false)
        assertNull(preview.theme.objectAt("tokens")?.objectAt("color")?.text("primary"))
    }

    @Test fun cachedByAppAndModeAndInvalidatedByUpdate() = runTest {
        val f = fixture(backgroundScope)
        f.library.initialize()
        runCurrent()
        val qq = f.scheme.preview(HostApp.QQ, false)
        assertSame(qq, f.scheme.preview(HostApp.QQ, false))
        assertNotSame(qq, f.scheme.preview(HostApp.QQ, true))
        assertNotSame(qq, f.scheme.preview(HostApp.WECHAT, false))
        f.scheme.update { it.copy(overrides = json(primary)) }.getOrThrow()
        assertNotSame(qq, f.scheme.preview(HostApp.QQ, false))
        assertEquals("#123456", color(f))
    }

    @Test fun newerThemeInvalidatesPreviewWithoutSchemeEdit() = runTest {
        val f = fixture(backgroundScope)
        f.library.import(archive())
        f.scheme.useTheme(THEME_ID).getOrThrow()
        assertEquals("#123456", color(f))
        f.library.import(archive(version = "1.1.0", theme = primary.replace("#123456", "#abcdef")))
        assertEquals("#abcdef", color(f))
    }

    @Test fun repairingAfterSelectedThemeFilesAreMissingFallsBackToBundledBase() = runTest {
        val f = fixture(backgroundScope)
        f.library.import(archive())
        f.scheme.useTheme(THEME_ID).getOrThrow()
        assertTrue(f.library.delete(THEME_ID).isFailure)
        assertTrue(f.root.resolve("themes/$THEME_ID").deleteRecursively())
        f.library.rebuildIndex().getOrThrow()
        runCurrent()
        assertEquals(DEFAULT_THEME, f.scheme.active.value.baseId)
    }

    @Test fun mixFiltersAndDarkAppOverridesGoThroughCore() = runTest {
        val f = fixture(backgroundScope)
        f.library.import(archive())
        f.library.import(archive(id = "test.mix", theme = """{"tokens":{"color":{"primary":"#556677","textPrimary":"#CCCCCC"}}}"""))
        f.scheme.useTheme(THEME_ID).getOrThrow()
        f.scheme.update { it.copy(
            layers = listOf(MixLayer("test.mix", include = listOf("tokens.color"), exclude = listOf("tokens.color.textPrimary"))),
            overrides = json("""{"apps":{"qq":{"dark":{"tokens":{"color":{"primary":"#223344"}}}}},"surfaces":{"main":{"background":"@color/primary"}}}"""),
        ) }.getOrThrow()
        val light = f.scheme.preview(HostApp.QQ, false).theme
        assertEquals("#556677", light.objectAt("surfaces")!!.objectAt("main")!!.text("background"))
        assertNull(light.objectAt("tokens")!!.objectAt("color")!!.text("textPrimary"))
        assertEquals("#223344", color(f, dark = true))
        assertEquals("#556677", color(f, dark = true, app = HostApp.WECHAT))
    }

    @Test fun previewUsesBundlePathsAndReturnsAssetStreams() = runTest {
        val f = fixture(backgroundScope)
        val path = f.scheme.importUserAsset(input("p.png", pngBytes), UserAssetKind.IMAGE).getOrThrow()
        setBackground(f, path)
        val preview = f.scheme.preview(HostApp.QQ, false)
        val bundlePath = preview.theme.objectAt("surfaces")!!.objectAt("main")!!.text("background")!!
        assertTrue(bundlePath.matches(Regex("a/[a-f0-9]{64}\\.png")))
        assertTrue(preview.assets.exists(bundlePath))
        assertArrayEquals(pngBytes, preview.assets.open(bundlePath)!!.use { it.readBytes() })
        assertNull(preview.assets.open("unknown"))
        f.scheme.publishNow().getOrThrow()
        BundleReader.open(f.storage.delivery.currentFile("bundle")!!.toPath(), verify = true).use { reader ->
            assertArrayEquals(pngBytes, reader.readAsset(bundlePath))
        }
    }

    @Test fun perConversationOverridesAreScopedToHost() = runTest {
        val f = fixture(backgroundScope)
        f.scheme.update {
            it.copy(perConversation = mapOf("qq:12345" to json("""{"background":"#112233"}""")))
        }.getOrThrow()
        assertTrue("qq:12345" in f.scheme.preview(HostApp.QQ, false).theme.objectAt("perConversation")!!)
        assertTrue(f.scheme.preview(HostApp.WECHAT, false).theme.objectAt("perConversation")!!.isEmpty())
    }

    @Test fun publishBuildsReadableBundleAndAdvancesVersionAcrossRestart() = runTest {
        val f = fixture(backgroundScope)
        f.scheme.publishNow().getOrThrow()
        val first = f.scheme.publish.value as PublishState.Published
        val reopened = Delivery(f.root, { null }, legacy = true)
        val scheme = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, reopened, backgroundScope)
        scheme.publishNow().getOrThrow()
        assertEquals(first, scheme.publish.value)
        scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#123456"}}}""")) }.getOrThrow()
        scheme.publishNow().getOrThrow()
        val second = scheme.publish.value as PublishState.Published
        assertTrue(second.bundleVersion > first.bundleVersion)
        BundleReader.open(reopened.currentFile("bundle")!!.toPath(), verify = true).use {
            assertEquals(second.bundleVersion, it.bundleVersion)
            assertEquals(2, it.targets.size)
        }
    }

    @Test fun liveSyncDebouncesRapidEditsForFourHundredMilliseconds() = runTest {
        val f = fixture(backgroundScope)
        f.library.initialize()
        f.scheme.setLiveSync(true)
        runCurrent()
        advanceTimeBy(200)
        f.scheme.update { it.copy(name = "iteration 1") }.getOrThrow()
        runCurrent()
        advanceTimeBy(200)
        f.scheme.update { it.copy(name = "iteration 2") }.getOrThrow()
        runCurrent()
        advanceTimeBy(399)
        assertNull(f.storage.delivery.currentFile("bundle"))
        advanceTimeBy(1)
        runCurrent()
        f.scheme.publish.first { it is PublishState.Published }
        assertEquals(1L, f.storage.delivery.preferences().number("bundleVersion"))
    }

    @Test fun disablingLiveSyncCancelsPendingPublication() = runTest {
        val f = fixture(backgroundScope)
        f.scheme.setLiveSync(true)
        advanceTimeBy(200)
        f.scheme.setLiveSync(false)
        advanceTimeBy(500)
        assertNull(f.storage.delivery.currentFile("bundle"))
    }

    @Test fun subThemeExportRewritesAndIncludesUserAssets() = runTest {
        val f = fixture(backgroundScope)
        val path = f.scheme.importUserAsset(input("asset.png", pngBytes), UserAssetKind.IMAGE).getOrThrow()
        setBackground(f, path)
        val output = temp.newFile()
        f.scheme.exportAsSubTheme(SubThemeExport("my.export", "导出", "Author", "1.0.0", "Example"),
            Uri.fromFile(output)).getOrThrow()
        val validation = ThemeValidator(f.library.repository()).validate(output.toPath())
        assertTrue(validation.issues.toString(), validation.isValid)
        assertEquals(DEFAULT_THEME, validation.manifest!!.extends!!.id)
        ThemeSource.open(output.toPath()).use { source ->
            val assets = source.list().filter { it.startsWith("assets/") }
            assertEquals(1, assets.size)
            assertArrayEquals(pngBytes, source.read(assets.single()))
            assertFalse(String(source.read("theme.json")).contains("user-assets/"))
        }
    }

    @Test fun invalidSubThemeMetadataLeavesDestinationUntouched() = runTest {
        val f = fixture(backgroundScope)
        val output = temp.newFile().apply { writeText("original") }
        val exported = f.scheme.exportAsSubTheme(SubThemeExport("bad/ID", "Name", "Author", "1.0.0", null), Uri.fromFile(output))
        assertTrue(exported.isFailure)
        assertEquals("original", output.readText())
    }

    @Test fun userVideoAboveThemeEntryLimitPublishesAsStoredBundleAsset() = runTest {
        val f = fixture(backgroundScope)
        val size = 65L * 1024 * 1024
        val video = temp.newFile("large.mp4")
        RandomAccessFile(video, "rw").use { it.write(mp4Header); it.setLength(size) }
        val asset = f.scheme.importUserAsset(Uri.fromFile(video), UserAssetKind.VIDEO).getOrThrow()
        setBackground(f, asset)
        f.scheme.publishNow().getOrThrow()
        BundleReader.open(f.storage.delivery.currentFile("bundle")!!.toPath(), verify = true).use { bundle ->
            assertEquals(size, bundle.assets.values.single { it.path.endsWith(".mp4") }.length)
        }
        assertTrue(f.scheme.exportAsSubTheme(SubThemeExport("my.video", "Video", "Author", "1.0.0", null),
            Uri.fromFile(temp.newFile())).exceptionOrNull()!!.message!!.contains("64 MiB"))
    }

    private suspend fun setBackground(f: Fixture, path: String) {
        f.scheme.update { it.copy(overrides = json("""{"surfaces":{"main":{"background":"$path"}}}""")) }.getOrThrow()
    }

    private suspend fun color(f: Fixture, dark: Boolean = false, app: HostApp = HostApp.QQ) =
        f.scheme.preview(app, dark).theme.objectAt("tokens")!!.objectAt("color")!!.text("primary")
}
