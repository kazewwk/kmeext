package io.github.kazewwk.kmeext.manager.data

import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.KmeerScanEntry
import io.github.kazewwk.kmeext.kmeer.KmeerReadBudget
import kotlinx.serialization.json.JsonPrimitive
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeOrigin
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.VersionRange
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.DirectoryThemeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@OptIn(ExperimentalCoroutinesApi::class)
class KmeerImportTest : ManagerTest() {
    @Test fun cmoWithoutExtensionUsesBuiltInParentsAndPersistsLooseMediaHint() = runTest {
        val f = fixture(backgroundScope)
        val schemeBefore = f.scheme.active.value
        val seen = mutableListOf<Float>()
        val result = f.library.import(input("theme.bin", cmoFixture("图标.png")), seen::add).success()
        assertEquals(ThemeKind.SUB, result.theme.kind)
        assertEquals(ThemeOrigin.KMEER, result.theme.origin)
        assertEquals("kmeer.compat.scarlet", result.theme.parentId)
        val report = checkNotNull(result.conversion)
        assertTrue(report.needsDistributionZip)
        assertEquals(0f, seen.first())
        assertEquals(1f, seen.last())
        assertTrue(seen.zipWithNext().all { (before, after) -> after >= before })
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val details = checkNotNull(reopened.details(result.theme.id))
        assertEquals(result.theme, details.summary)
        assertEquals(report, details.conversion)
        assertEquals(listOf("kmeer.compat.scarlet", result.theme.id), details.chain.map { it.id })
        val repo = reopened.repository()
        val resolved = ThemeResolver(repo).resolve(result.theme.id)
        assertTrue(resolved.sources.any { it.id == "kmeer.compat.hana" })
        assertTrue(resolved.sources.any { it.id == "kmeer.compat.usagi" })
        assertTrue(resolved.sources.any { it.id == "kmeer.compat.breeze" })
        val qq = resolved.view(HostTarget.QQ).json
        val surfaces = checkNotNull(qq.objectAt("surfaces"))
        for ((section, module) in listOf("main" to "hana", "chat" to "usagi", "drawer" to "breeze")) {
            val background = surfaces.objectAt(section)?.get("background")
            assertTrue("$section uses its own parent: $background", "kmeer.compat.$module:" in background.toString())
        }
        assertArrayEquals(kmeerPreview, reopened.openImage(checkNotNull(result.theme.cover))!!.use { it.readBytes() })
        assertEquals(schemeBefore, f.scheme.active.value.copy(updatedAtMillis = schemeBefore.updatedAtMillis))
    }

    @Test fun scanRecognizesSameBytesAfterRestartAndProtectsSelectedTheme() = runTest {
        val f = fixture(backgroundScope)
        val original = input("a.cmo.png", cmoFixture())
        val duplicate = input("b.cmo.png", cmoFixture())
        val corrupt = input("broken.cmo.png", "broken".toByteArray())
        val candidate = checkNotNull(f.library.inspectKmeer(original, "a.cmo.png", 0))
        assertEquals(KmeerScanEntry.Status.READY, candidate.status)
        assertTrue(File(checkNotNull(candidate.previewFile)).isFile)
        assertEquals(KmeerScanEntry.Status.DAMAGED, f.library.inspectKmeer(corrupt, "broken.cmo.png", 6)?.status)
        assertTrue(f.library.installScanned(candidate.copy(uri = corrupt)) is ImportResult.Failure)
        val installed = f.library.installScanned(candidate).success().theme
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val found = checkNotNull(reopened.inspectKmeer(duplicate, "b.cmo.png", 0))
        assertEquals(KmeerScanEntry.Status.INSTALLED, found.status)
        assertEquals(candidate.sha256, found.sha256)
        f.scheme.useTheme(installed.id).getOrThrow()
        assertEquals("正在使用的主题不能删除", f.library.delete(installed.id).exceptionOrNull()?.message)
        f.library.rebuildIndex().getOrThrow()
        assertEquals(installed, f.library.details(installed.id)?.summary)
    }

    @Test fun metadataScanHonorsBudgetAndMissingFileIsUnreadable() = runTest {
        val f = fixture(backgroundScope)
        val limited = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets,
            kmeerBudget = KmeerReadBudget(expandedBytes = 24_000, imagePixels = 5_000))
        val oversized = input("over.cmo.png", ByteArray(25_000))
        val valid = input("next.cmo.png", cmoFixture())
        val missing = Uri.fromFile(f.root.resolve("not-present.cmo.png"))
        assertEquals(KmeerScanEntry.Status.TOO_LARGE, limited.inspectKmeer(oversized, "over.cmo.png", 0)?.status)
        assertEquals(KmeerScanEntry.Status.UNREADABLE, limited.inspectKmeer(missing, "not-present.cmo.png", 0)?.status)
        val entry = checkNotNull(limited.inspectKmeer(valid, "next.cmo.png", 0))
        assertEquals("测试主题", entry.name)
        assertEquals(KmeerScanEntry.Status.READY, entry.status)
        assertTrue(limited.installScanned(entry.copy(uri = missing, alternatives = listOf(valid))) is ImportResult.Success)
    }

    @Test fun sharedPreflightReportsMissingParentAndUnsatisfiedVersion() = runTest {
        val f = fixture(backgroundScope)
        val noParents = InMemoryThemeRepository(emptyList())
        val absent = missingThemeParent(noParents, listOf("kmeer.compat.hana" to null))
        assertEquals(KmeerScanEntry.Status.MISSING_PARENT, absent?.scanStatus())
        val incompatible = missingThemeParent(f.library.repository(),
            listOf("kmeer.compat.hana" to VersionRange.parse("^1.0")))
        assertEquals("kmeer.compat.hana", incompatible?.parentId)
        assertEquals("^1.0", incompatible?.versionRange)
    }

    @Test fun pixelBudgetRejectsBeforeInstallAndLaterFileStillInstalls() = runTest {
        val f = fixture(backgroundScope)
        val low = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets,
            kmeerBudget = KmeerReadBudget(imagePixels = 12))
        val allowed = cmoFixture()
        val wide = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray() + allowed.copyOfRange(kmeerPreview.size, allowed.size)
        val large = input("wide.cmo.png", wide)
        val small = input("small.cmo.png", allowed)
        assertEquals(KmeerScanEntry.Status.TOO_LARGE, low.inspectKmeer(large, "wide.cmo.png", 0)?.status)
        assertEquals(KmeerScanEntry.Status.TOO_LARGE, low.import(large).scanStatus())
        assertTrue(low.installScanned(checkNotNull(low.inspectKmeer(small, "small.cmo.png", 0))) is ImportResult.Success)
    }

    @Test fun legacyEffectiveMatchIgnoresConverterRevisionAndBackfillsDigest() = runTest {
        val f = fixture(backgroundScope)
        val uri = input("legacy.cmo.png", cmoFixture())
        val installed = f.library.import(uri).success().theme
        val index = File(f.root, "themes/index.json")
        val old = checkNotNull(index.readJson())
        val record = checkNotNull(old.objectAt(installed.id))
        val dir = File(f.root, "themes/" + record.text("folder"))
        val manifest = File(dir, "manifest.json")
        val manifestJson = checkNotNull(manifest.readJson())
        manifest.writeJson(JsonObject(manifestJson + ("versionCode" to JsonPrimitive(1))))
        File(dir, KMEER_REPORT).writeJson(json("""{"notices":["旧报告"]}"""))
        index.writeJson(JsonObject(old + (installed.id to JsonObject(record - "sourceHash"))))
        val library = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val candidate = checkNotNull(library.inspectKmeer(uri, "legacy.cmo.png", 0))
        assertEquals(KmeerScanEntry.Status.READY, candidate.status)
        val result = library.installScanned(candidate).success()
        assertEquals(0, result.installedCount)
        assertEquals(installed.installedAtMillis, result.theme.installedAtMillis)
        assertEquals(candidate.sha256, index.readJson()?.objectAt(installed.id)?.text("sourceHash"))
        assertEquals(KmeerScanEntry.Status.INSTALLED, library.inspectKmeer(uri, "legacy.cmo.png", 0)?.status)
    }

    @Test fun legacySameIdentityWithDifferentEffectiveContentConflictsWithoutWritingDigest() = runTest {
        val f = fixture(backgroundScope)
        val original = cmoFixture()
        val uri = input("original.cmo.png", original)
        val changed = input("other.cmo.png", kmeerPng(0x4499aa) + original.copyOfRange(kmeerPreview.size, original.size))
        val installed = f.library.import(uri).success().theme
        assertEquals(KmeerScanEntry.Status.CONFLICT, f.library.inspectKmeer(changed, "other.cmo.png", 0)?.status)
        val index = File(f.root, "themes/index.json")
        val old = checkNotNull(index.readJson())
        val record = checkNotNull(old.objectAt(installed.id))
        index.writeJson(JsonObject(old + (installed.id to JsonObject(record - "sourceHash"))))
        val library = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val entry = checkNotNull(library.inspectKmeer(changed, "other.cmo.png", 0))
        assertEquals(KmeerScanEntry.Status.CONFLICT, library.installScanned(entry).scanStatus())
        assertNull(index.readJson()?.objectAt(installed.id)?.text("sourceHash"))
    }

    @Test fun legacyMultiVariantHashBackfillIsAtomicAcrossAllVariants() = runTest {
        val f = fixture(backgroundScope)
        val cmo = cmoFixture()
        val original = themeZip("a.cmo.png" to cmo, "b.cmo.png" to cmo)
        val other = themeZip("a.cmo.png" to cmo, "b.cmo.png" to (
            kmeerPng(0x77aa99) + cmo.copyOfRange(kmeerPreview.size, cmo.size)))
        val result = f.library.import(original).success()
        val ids = (listOf(result.theme) + result.alsoInstalled).map { it.id }
        val index = File(f.root, "themes/index.json")
        val previous = index.readJson()!!
        index.writeJson(JsonObject(previous.mapValues { (id, value) ->
            if (id in ids) JsonObject((value as JsonObject) - "sourceHash") else value
        }))
        val library = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val changed = checkNotNull(library.inspectKmeer(other, "theme.zip", 0))
        assertEquals(KmeerScanEntry.Status.CONFLICT, library.installScanned(changed).scanStatus())
        assertTrue(ids.all { index.readJson()?.objectAt(it)?.text("sourceHash") == null })
        val matching = checkNotNull(library.inspectKmeer(original, "theme.zip", 0))
        assertEquals(0, library.installScanned(matching).success().installedCount)
        assertTrue(ids.all { index.readJson()?.objectAt(it)?.text("sourceHash") == matching.sha256 })
    }

    @Test fun repairValidatesMissingAssetsAndDependentChainsBeforeReplacingIndex() = runTest {
        val f = fixture(backgroundScope)
        val base = f.library.import(archive(extra = ""","cover":"assets/cover.png"""",
            assets = mapOf("assets/cover.png" to kmeerPreview))).success().theme
        val child = f.library.import(archive(id = "repair.child", parent = base.id)).success().theme
        val index = File(f.root, "themes/index.json")
        val path = index.readJson()!!.objectAt(base.id)!!.text("folder")!!
        assertTrue(File(f.root, "themes/$path/assets/cover.png").delete())
        f.library.rebuildIndex().getOrThrow()
        assertNull(f.library.details(base.id))
        assertNull(f.library.details(child.id))
    }

    @Test fun cancelledPreparationDoesNotCommitAndPublishedDependencyIsProtected() = runTest {
        val f = fixture(backgroundScope)
        val uri = input("stop.cmo.png", cmoFixture())
        val entry = checkNotNull(f.library.inspectKmeer(uri, "stop.cmo.png", 0))
        var stop = false
        val stopped = runCatching { f.library.installScanned(entry, { stop }) { if (it >= .7f) stop = true } }
        assertTrue(stopped.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(KmeerScanEntry.Status.READY, f.library.inspectKmeer(uri, "stop.cmo.png", 0)?.status)
        val installed = f.library.installScanned(entry).success().theme
        f.scheme.useTheme(installed.id).getOrThrow()
        f.scheme.publishNow().getOrThrow()
        f.scheme.useTheme(DEFAULT_THEME).getOrThrow()
        assertTrue(f.library.delete(installed.id).isFailure)
        f.scheme.publishNow().getOrThrow()
        assertTrue(f.library.delete(installed.id).isSuccess)
        f.library.rebuildIndex().getOrThrow()
        assertNull(f.library.details(installed.id))
    }

    @Test fun failedPhysicalDeleteIsRetriedAndNeverReappearsDuringRepair() = runTest {
        val f = fixture(backgroundScope)
        var fail = true
        val library = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets,
            deleteGeneration = { file -> if (fail && file.path.contains("kmeer.sub.")) false else file.deleteRecursively() })
        val child = library.import(input("deletion.cmo.png", cmoFixture())).success().theme
        assertTrue(library.delete(child.id).isFailure)
        assertNull(library.details(child.id))
        library.rebuildIndex().getOrThrow()
        assertNull(library.details(child.id))
        fail = false
        library.delete(child.id).getOrThrow()
        assertTrue(File(f.root, "themes/index.json").readJson()?.strings("_pendingDeletes").orEmpty().isEmpty())
        library.rebuildIndex().getOrThrow()
        assertNull(library.details(child.id))
    }

    @Test fun adaptationUpgradesSevenBasesWhileSkippingAccountRowsAndCache() = runTest {
        val f = fixture(backgroundScope)
        val uri = fixtureAdaptation("3.14.5")
        val result = f.library.importKmeerLibrary(uri).success()
        val bases = listOf(result.theme) + result.alsoInstalled
        assertEquals(kmeerModules.map { "kmeer.compat.$it" }, bases.map { it.id })
        assertTrue(bases.all { it.kind == ThemeKind.BASE && it.origin == ThemeOrigin.KMEER_COMPAT_BASE &&
            it.version == "3.14.5" && it.builtIn })
        val report = checkNotNull(result.conversion)
        assertEquals(1, report.mapped)
        assertEquals(3, report.ignored)
        assertTrue(report.notes.any { "2 条账户关联行" in it })
        val source = checkNotNull(f.library.repository().find(result.theme.id)).source
        val catalog = ThemeJson.parseObject(source.read("kmeer-resources.json"), "kmeer-resources.json")
        assertEquals(setOf("home_main_bg_1"), catalog.keys)
        assertEquals(result.theme, f.library.importKmeerLibrary(uri).success().theme)
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        assertEquals(bases, bases.map { reopened.details(it.id)!!.summary })
        assertEquals(result.conversion, reopened.details(result.theme.id)?.conversion)
        val child = f.library.import(input("theme.cmo.png", cmoFixture())).success()
        assertEquals("kmeer.compat.scarlet", child.theme.parentId)
        assertTrue(f.library.delete("kmeer.compat.scarlet").isFailure)
    }

    @Test fun sameVersionDifferentContentRequiresExplicitReplacementForWholeBatch() = runTest {
        val library = fixture(backgroundScope).library
        val before = library.importKmeerLibrary(fixtureAdaptation("3.14.5")).success()
        val snapshot = library.themes.value
        val different = fixtureAdaptation("3.14.5", 0xff0033)
        val conflict = library.importKmeerLibrary(different) as ImportResult.Failure
        assertEquals(ImportStage.VERSION_CONFLICT, conflict.failure?.stage)
        assertEquals(snapshot, library.themes.value)
        val replaced = library.replaceKmeerLibrary(different).success()
        assertEquals("3.14.5", replaced.replacedVersion)
        assertEquals(before.theme.id, replaced.theme.id)
        assertEquals(6, replaced.alsoInstalled.size)
        assertNull(library.importKmeerLibrary(different).success().replacedVersion)
    }

    @Test fun updatesAnActiveRegionalParentAndPublishesOnceWithLiveSyncDisabled() = runTest {
        val f = fixture(backgroundScope)
        val child = f.library.import(input("active.cmo.png", cmoFixture())).success()
        f.scheme.useTheme(child.theme.id).getOrThrow()
        f.scheme.publishNow().getOrThrow()
        val old = f.scheme.publish.value as PublishState.Published
        assertFalse(f.scheme.liveSync.value)
        runCurrent()

        val archive = fixtureAdaptation("3.14.5")
        f.library.importKmeerLibrary(archive).success()
        runCurrent()
        val updated = f.scheme.publish.value as PublishState.Published
        assertEquals(old.bundleVersion + 1, updated.bundleVersion)
        assertEquals("kmeer.compat.scarlet", f.scheme.active.value.baseId)
        f.library.importKmeerLibrary(archive).success()
        runCurrent()
        assertEquals(updated, f.scheme.publish.value)
    }

    @Test fun concurrentCleanupAndKmeerBaseUpdateLeaveTheHostThemeCleared() = runTest {
        val cleanupDispatcher = StandardTestDispatcher(testScheduler)
        val f = fixture(backgroundScope + cleanupDispatcher, legacy = false)
        val child = f.library.import(input("active.cmo.png", cmoFixture())).success()
        f.scheme.useTheme(child.theme.id).getOrThrow()
        f.scheme.publishNow().getOrThrow()
        val previousVersion = (f.scheme.publish.value as PublishState.Published).bundleVersion
        runCurrent()

        val archive = fixtureAdaptation("3.14.5")
        val cleanup = async(start = CoroutineStart.UNDISPATCHED) { f.scheme.cleanupHosts() }
        assertTrue(cleanup.isActive)
        val upgrade = async(start = CoroutineStart.UNDISPATCHED) { f.library.importKmeerLibrary(archive).success() }
        cleanup.await().getOrThrow()
        upgrade.await()
        runCurrent()

        assertEquals("3.14.5", f.library.details("kmeer.compat.scarlet")?.summary?.version)
        assertEquals("kmeer.compat.scarlet", f.scheme.active.value.baseId)
        assertEquals(1L, f.storage.delivery.preferences().number("cleanupSeq"))
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
        assertFalse(f.scheme.liveSync.value)
        assertSame(PublishState.Idle, f.scheme.publish.value)

        f.scheme.publishNow().getOrThrow()
        assertEquals(previousVersion + 1, (f.scheme.publish.value as PublishState.Published).bundleVersion)
        assertNotNull(f.service.prefs["bundle"])
    }

    @Test fun reattachesAnOldChildOnlyWhenOriginalHostIsRecorded() = runTest {
        val f = fixture(backgroundScope)
        val result = f.library.import(input("theme.cmo.png", cmoFixture())).success()
        val themeRoot = f.root.resolve("themes")
        val metadata = checkNotNull(themeRoot.resolve("index.json").readJson()?.objectAt(result.theme.id))
        val directory = themeRoot.resolve(checkNotNull(metadata.text("folder")))
        val manifest = directory.resolve(LoadedTheme.MANIFEST)
        val report = directory.resolve(KMEER_REPORT)
        val originalReport = checkNotNull(report.readJson())
        val currentManifest = checkNotNull(manifest.readJson())
        manifest.writeJson(JsonObject(currentManifest + ("extends" to buildJsonObject {
            put("id", DEFAULT_THEME)
            put("version", "*")
        })))
        report.writeJson(JsonObject(originalReport - "hostModule"))
        val old = DefaultThemeLibrary(context, themeRoot, f.userAssets)
        assertEquals(DEFAULT_THEME, old.details(result.theme.id)?.summary?.parentId)
        assertTrue(old.details(result.theme.id)?.conversion?.notes.orEmpty().contains(KMEER_REIMPORT))

        report.writeJson(originalReport)
        File(f.root, "scheme.json").writeJson(buildJsonObject {
            put("format", 1)
            put("name", "旧 Kmeer")
            put("base", DEFAULT_THEME)
            put("layers", JsonArray(listOf(buildJsonObject { put("theme", result.theme.id) })))
            put("selectedSubTheme", result.theme.id)
        })
        val reopened = DefaultThemeLibrary(context, themeRoot, f.userAssets)
        assertEquals("kmeer.compat.scarlet", reopened.details(result.theme.id)?.summary?.parentId)
        assertFalse(reopened.details(result.theme.id)?.conversion?.notes.orEmpty().contains(KMEER_REIMPORT))
        val scheme = DefaultSchemeRepository(context, f.root, reopened, f.userAssets, f.storage.delivery, backgroundScope,
            StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals("kmeer.compat.scarlet", scheme.active.value.baseId)
        assertTrue(scheme.publish.value is PublishState.Published)
        scheme.update { it.copy(baseId = DEFAULT_THEME) }.getOrThrow()
        val manual = DefaultSchemeRepository(context, f.root, reopened, f.userAssets, f.storage.delivery, backgroundScope,
            StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(DEFAULT_THEME, manual.active.value.baseId)
    }

    @Test fun unknownHostIsReportedAndUsesUsagi() = runTest {
        val library = fixture(backgroundScope).library
        val child = library.import(input("unknown.cmo.png", cmoFixture(host = "unknown-module"))).success()
        assertEquals("kmeer.compat.usagi", child.theme.parentId)
        assertTrue(child.conversion?.notes.orEmpty().any { "unknown-module" in it })
    }

    @Test fun corruptCmoInsideZipCarriesStageAndOrdinal() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(themeZip("README" to byteArrayOf(1), "主题.cmo.png" to byteArrayOf(2))) as ImportResult.Failure
        assertEquals(ImportStage.CMO, result.failure?.stage)
        assertTrue(result.failure?.detail.orEmpty().contains("ZIP #2"))
    }

    @Test fun ordinaryPngAndRenamedKmeextArchiveFollowContentDetection() = runTest {
        val library = fixture(backgroundScope).library
        assertTrue(library.import(input("ordinary.cmo.png", kmeerPreview)) is ImportResult.Failure)
        val native = File(checkNotNull(archive(assets = mapOf("assets/sample.cmo.png" to kmeerPreview)).path)).readBytes()
        val result = library.import(input("kmeext.cmo.png", native)) as ImportResult.Success
        assertEquals(ThemeOrigin.KMEEXT, result.theme.origin)
        assertNull(result.conversion)
    }

    @Test fun singleVariantZipImportsReferencedLooseMedia() = runTest {
        val library = fixture(backgroundScope).library
        val icon = kmeerPng(0xff0033)
        val result = library.import(themeZip("theme.cmo.png" to cmoFixture("图标.png"), "图标.png" to icon)).success()
        assertEquals(ThemeOrigin.KMEER, result.theme.origin)
        assertEquals("kmeer.compat.scarlet", result.theme.parentId)
        assertTrue(result.alsoInstalled.isEmpty())
        assertEquals(1, result.conversion?.mapped)
        assertFalse(result.conversion?.needsDistributionZip ?: true)
        val source = checkNotNull(library.repository().find(result.theme.id)).source
        assertArrayEquals(icon, source.read(source.list().single { it.startsWith("assets/") }))
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun androidImportRecognizesSourceNinePatchBorder() = runTest {
        val library = fixture(backgroundScope).library
        val image = BufferedImage(3, 3, BufferedImage.TYPE_INT_ARGB).apply {
            setRGB(1, 0, 0xff000000.toInt())
            setRGB(0, 1, 0xff000000.toInt())
            setRGB(1, 1, 0xffff0033.toInt())
        }
        val png = ByteArrayOutputStream().use {
            ImageIO.write(image, "png", it)
            it.toByteArray()
        }
        val imported = library.import(themeZip("theme.cmo.png" to cmoFixture("icon.png"), "icon.png" to png)).success()
        val theme = checkNotNull(library.repository().find(imported.theme.id))
        val asset = theme.source.list().single { it.startsWith("assets/") }
        assertTrue(asset.endsWith(".9.png"))
        assertArrayEquals(png, theme.source.read(asset))
    }

    @Test fun variantsWithTheSameMetadataInstallInMemberOrderAndRollBackOnConflict() = runTest {
        val library = fixture(backgroundScope).library
        val variant = cmoFixture("icon.png")
        val firstIcon = kmeerPng(0xff0033)
        val uri = themeZip("B/style.cmo.png" to variant, "B/icon.png" to kmeerPreview,
            "A/style.cmo.png" to variant, "A/icon.png" to firstIcon)
        val result = library.import(uri).success()
        val other = result.alsoInstalled.single()
        assertNotEquals(result.theme.id, other.id)
        assertTrue(listOf(result.theme, other).all { it.kind == ThemeKind.SUB && it.origin == ThemeOrigin.KMEER })
        for ((theme, expected) in listOf(result.theme to firstIcon, other to kmeerPreview)) {
            val source = checkNotNull(library.repository().find(theme.id)).source
            assertArrayEquals(expected, source.read(source.list().single { it.startsWith("assets/") }))
            assertEquals(1, library.details(theme.id)?.conversion?.mapped)
        }
        assertTrue(library.delete(result.theme.id).isSuccess)
        val before = library.themes.value
        assertTrue(library.import(uri) is ImportResult.Failure)
        assertEquals(before, library.themes.value)
        assertNull(library.details(result.theme.id))
    }

    @Test fun existingKmeerBaseReceivesNewDrawerAndAvatarSlots() = runTest {
        val f = fixture(backgroundScope)
        val id = "kmeer.compat.hana"
        val packaged = checkNotNull(f.library.repository().find(id))
        val directory = (packaged.source as DirectoryThemeSource).root.toFile()
        val manifest = directory.resolve(LoadedTheme.MANIFEST)
        val parsed = ThemeJson.parseObject(manifest.readBytes(), LoadedTheme.MANIFEST)
        manifest.writeText(JsonObject(parsed + ("versionCode" to JsonPrimitive(6))).toString())

        val library = DefaultThemeLibrary(context, f.root.resolve("themes"), f.userAssets)
        val repo = library.repository()
        val installed = checkNotNull(repo.find(id))
        assertEquals(packaged.version, installed.version)
        assertTrue(checkNotNull(installed.manifest.versionCode) > 6)
        val model = ThemeResolver(repo).resolve(id).view(HostTarget.QQ).model
        assertNotNull(model.components.drawerPanel?.lowerPanelBackground)
        assertNotNull(model.icons["drawer.footerAvatarFrame"])
        assertNotNull(model.icons["settings.avatarFrame"])
    }

    @Test fun importsActualAdaptationAndThemeZipsThroughManager() = runTest(timeout = 3.minutes) {
        val samplePath = System.getenv("KMEEXT_KMEER_SAMPLES")
        assumeTrue(!samplePath.isNullOrBlank())
        val samples = File(checkNotNull(samplePath))
        val f = fixture(backgroundScope)
        val library = f.library
        library.initialize()
        val initial = library.themes.value
        assertEquals(7, initial.count { it.origin == ThemeOrigin.KMEER_COMPAT_BASE })
        val adaptation = listOf("adaptation-3.14.4-qq9.3.70.zip", "美化适配文件3.14.4(适用9.3.70）.zip")
            .map(samples::resolve).first(File::isFile)
        assertNull(library.importKmeerLibrary(Uri.fromFile(adaptation)).success().replacedVersion)
        assertEquals(initial, library.themes.value)
        for ((filename, base, count) in listOf(
            Triple("初音未来1.0（花翼）.zip", "kmeer.compat.hana", 2),
            Triple("魔理沙1.0（芙兰）.zip", "kmeer.compat.scarlet", 4),
        )) {
            val source = samples.resolve(filename)
            val uri = Uri.fromFile(source)
            val candidate = checkNotNull(library.inspectKmeer(uri, filename, source.length()))
            assertEquals(KmeerScanEntry.Status.READY, candidate.status)
            assertTrue(candidate.name.any { it in '\u4e00'..'\u9fff' })
            assertFalse(candidate.name.contains('\ufffd'))
            val child = library.installScanned(candidate).success()
            val variants = listOf(child.theme) + child.alsoInstalled
            assertEquals(count, variants.size)
            assertTrue(variants.all { it.origin == ThemeOrigin.KMEER && it.parentId == base })
            assertTrue(checkNotNull(child.conversion).mapped > 0)
            assertEquals(child.conversion, library.details(child.theme.id)?.conversion)
            for (variant in variants) {
                val repo = library.repository()
                val source = checkNotNull(repo.find(variant.id)).source
                val report = ThemeJson.parseObject(source.read(KMEER_REPORT), KMEER_REPORT)
                val counts = checkNotNull(report.objectAt("counts"))
                val details = checkNotNull(library.details(variant.id))
                assertTrue(listOfNotNull(variant.name, variant.author, details.description).none { '\ufffd' in it })
                assertTrue(listOfNotNull(variant.author, details.description).joinToString().any { it in '\u4e00'..'\u9fff' })
                val summary = checkNotNull(details.conversion)
                assertEquals(summary.mapped.toLong(), counts.number("mapped"))
                assertEquals(summary.unmapped.toLong(), counts.number("unmapped"))
                assertEquals(summary.ignored.toLong(), counts.number("ignored"))
                if (base == "kmeer.compat.hana") {
                    val items = (report.getValue("entries") as JsonArray).map { it as JsonObject }
                    val names = items.filter { it.text("reason").orEmpty().startsWith("Imported loose ZIP media:") }
                        .mapNotNull { it.text("id") }
                    assertEquals(29, names.size)
                    val expected = listOf("menubq", "menugd", "menuhb", "menuxc", "menuxj", "menuyy", "sendun")
                        .map { "chat_input_ico_$it" } + listOf("chat_newmsg_ico") +
                        listOf("kt", "pm", "sc", "sp", "sq", "ty", "wj", "wz", "yy", "zz").map { "chat_panel_ico_$it" }
                    assertTrue(names.toString(), names.containsAll(expected))
                }
                f.scheme.useTheme(variant.id).getOrThrow()
                f.scheme.publishNow().getOrThrow()
                val bundle = checkNotNull(f.storage.delivery.currentFile("bundle"))
                BundleReader.open(bundle.toPath()).use { installed ->
                    installed.verify()
                    for (app in HostTarget.entries) for (dark in listOf(false, true)) {
                        val view = installed.view(app, dark)
                        assertTrue("${variant.name} $app", view.issues.none { it.isError })
                        assertNotNull(view.model.surface("chat").background)
                    }
                }
                println("Kmeer manager import: $filename | ${variant.name} | ${variant.id} | " +
                    "mapped=${summary.mapped}, unmapped=${summary.unmapped}, ignored=${summary.ignored}")
            }
        }
    }

    private fun fixtureAdaptation(version: String, rgb: Int = 0): Uri {
        val file = temp.newFolder().resolve("adaptation-$version-qq9.3.70.zip")
        adaptationFixture(file, rgb)
        return Uri.fromFile(file)
    }

    private fun ImportResult.success(): ImportResult.Success {
        check(this is ImportResult.Success) { toString() }
        return this
    }

    private fun themeZip(vararg entries: Pair<String, ByteArray>): Uri = Uri.fromFile(temp.newFolder().resolve("theme.zip").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, bytes) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    })
}
