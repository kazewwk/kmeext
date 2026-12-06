package io.github.kazewwk.velum.manager.data

import android.net.Uri
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeKind
import io.github.kazewwk.velum.manager.api.ThemeOrigin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KmeerImportTest : ManagerTest() {
    @Test fun cmoWithoutExtensionFallsBackAndPersistsNotesWithoutChangingScheme() = runTest {
        val f = fixture(backgroundScope)
        val schemeBefore = f.scheme.active.value
        val seen = mutableListOf<Float>()
        val result = f.library.import(input("theme.bin", cmoFixture()), seen::add) as ImportResult.Success
        assertEquals(ThemeKind.SUB, result.theme.kind)
        assertEquals(ThemeOrigin.KMEER, result.theme.origin)
        assertEquals(DEFAULT_THEME, result.theme.parentId)
        val report = checkNotNull(result.conversion)
        assertEquals(1, report.unmapped)
        assertTrue(report.notes.any { "kmeer.compat.scarlet" in it && DEFAULT_THEME in it })
        assertTrue(report.notes.any { "主页" in it && "kmeer.compat.hana" in it })
        assertTrue(report.notes.any { "聊天" in it && "kmeer.compat.usagi" in it })
        assertTrue(report.notes.any { "侧栏" in it && "kmeer.compat.breeze" in it })
        assertEquals(0f, seen.first())
        assertEquals(1f, seen.last())
        assertTrue(seen.zipWithNext().all { (before, after) -> after >= before })
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        val details = checkNotNull(reopened.details(result.theme.id))
        assertEquals(result.theme, details.summary)
        assertEquals(report, details.conversion)
        assertEquals(listOf(DEFAULT_THEME, result.theme.id), details.chain.map { it.id })
        assertArrayEquals(kmeerPreview, reopened.openImage(checkNotNull(result.theme.cover))!!.use { it.readBytes() })
        assertEquals(schemeBefore, f.scheme.active.value.copy(updatedAtMillis = schemeBefore.updatedAtMillis))
    }

    @Test fun adaptationInstallsSevenBasesAndChildInheritsTheMatchingOne() = runTest {
        val f = fixture(backgroundScope)
        val archive = temp.newFile("library.bin").also(::adaptationFixture)
        val uri = Uri.fromFile(archive)
        val result = f.library.importKmeerLibrary(uri) as ImportResult.Success
        val bases = listOf(result.theme) + result.alsoInstalled
        assertEquals(kmeerModules.map { "kmeer.compat.$it" }, bases.map { it.id })
        assertTrue(bases.all { it.kind == ThemeKind.BASE && it.origin == ThemeOrigin.KMEER_COMPAT_BASE && !it.builtIn })
        val report = checkNotNull(result.conversion)
        assertEquals(0, report.mapped)
        assertEquals(1, report.ignored)
        assertTrue(report.notes.any { "1 项需要 Kmeer 账户授权" in it && "home_main_bg_1" in it })
        assertFalse(checkNotNull(f.library.repository().find(result.theme.id)).source.list().any { it.startsWith("assets/") })
        assertEquals(result, f.library.importKmeerLibrary(uri))
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        assertEquals(bases, bases.map { reopened.details(it.id)!!.summary })
        assertEquals(result.conversion, reopened.details(result.theme.id)?.conversion)
        val child = f.library.import(input("theme.cmo.png", cmoFixture())) as ImportResult.Success
        assertEquals("kmeer.compat.scarlet", child.theme.parentId)
        assertTrue(f.library.delete("kmeer.compat.scarlet").isFailure)
    }

    @Test fun reimportRefreshesAnExistingCompatibilityBaseReport() = runTest {
        val f = fixture(backgroundScope)
        val source = Uri.fromFile(temp.newFile().also(::adaptationFixture))
        val before = f.library.importKmeerLibrary(source) as ImportResult.Success
        val themeRoot = File(f.root, "themes")
        val index = File(themeRoot, "index.json")
        val saved = checkNotNull(index.readJson())
        val oldEntry = checkNotNull(saved.objectAt(before.theme.id))
        index.writeJson(JsonObject(saved + (before.theme.id to JsonObject(oldEntry - "conversion"))))
        val oldReport = themeRoot.resolve(checkNotNull(oldEntry.text("folder"))).resolve("conversion-report.json")
        oldReport.writeJson(JsonObject(checkNotNull(oldReport.readJson()) - "authorizationSkipped" - "notices"))

        val reopened = DefaultThemeLibrary(context, themeRoot, f.userAssets)
        assertNull(reopened.details(before.theme.id)?.conversion)
        val refreshed = reopened.importKmeerLibrary(source) as ImportResult.Success
        assertEquals(before.conversion, reopened.details(refreshed.theme.id)?.conversion)
        assertNotEquals(oldEntry.text("folder"), index.readJson()?.objectAt(before.theme.id)?.text("folder"))
    }

    @Test fun aConflictLeavesTheWholeAdaptationBatchUninstalled() = runTest {
        val library = fixture(backgroundScope).library
        assertTrue(library.import(archive(id = "kmeer.compat.amai")) is ImportResult.Success)
        val before = library.themes.value
        val archive = temp.newFile().also(::adaptationFixture)
        assertTrue(library.importKmeerLibrary(Uri.fromFile(archive)) is ImportResult.Failure)
        assertEquals(before, library.themes.value)
        assertNull(library.details("kmeer.compat.usagi"))
    }

    @Test fun ordinaryPngAndRenamedVelumArchiveFollowContentDetection() = runTest {
        val library = fixture(backgroundScope).library
        assertTrue(library.import(input("ordinary.cmo.png", kmeerPreview)) is ImportResult.Failure)
        val native = File(checkNotNull(archive(assets = mapOf("assets/sample.cmo.png" to kmeerPreview)).path)).readBytes()
        val result = library.import(input("velum.cmo.png", native)) as ImportResult.Success
        assertEquals(ThemeOrigin.VELUM, result.theme.origin)
        assertNull(result.conversion)
    }

    @Test fun singleVariantZipImportsReferencedLooseMedia() = runTest {
        val library = fixture(backgroundScope).library
        val icon = kmeerPng(0xff0033)
        val result = library.import(themeZip("theme.cmo.png" to cmoFixture("图标.png"), "图标.png" to icon)).success()
        assertEquals(ThemeOrigin.KMEER, result.theme.origin)
        assertEquals(DEFAULT_THEME, result.theme.parentId)
        assertTrue(result.alsoInstalled.isEmpty())
        assertEquals(1, result.conversion?.mapped)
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

    @ConscryptMode(ConscryptMode.Mode.OFF)
    @Test fun importsActualAdaptationAndThemeZipsThroughManager() = runTest {
        val samplePath = System.getenv("VELUM_KMEER_SAMPLES")
        assumeTrue(!samplePath.isNullOrBlank())
        val samples = File(checkNotNull(samplePath))
        val adaptation = listOf("adaptation-3.14.4-qq9.3.70.zip", "美化适配文件3.14.4(适用9.3.70）.zip")
            .map(samples::resolve).first(File::isFile)
        val root = temp.newFolder()
        val library = DefaultThemeLibrary(context, root.resolve("themes"), UserAssets(context, root))
        val bases = library.importKmeerLibrary(Uri.fromFile(adaptation)).success()
        assertEquals(6, bases.alsoInstalled.size)
        val scarlet = checkNotNull(library.details("kmeer.compat.scarlet")?.conversion)
        assertTrue(scarlet.notes.any { "74 项需要 Kmeer 账户授权" in it && "home_main_bg_1" in it })
        for ((filename, base, count) in listOf(
            Triple("初音未来1.0（花翼）.zip", "kmeer.compat.hana", 2),
            Triple("魔理沙1.0（芙兰）.zip", "kmeer.compat.scarlet", 4),
        )) {
            val child = library.import(Uri.fromFile(samples.resolve(filename))).success()
            val variants = listOf(child.theme) + child.alsoInstalled
            assertEquals(count, variants.size)
            assertTrue(variants.all { it.origin == ThemeOrigin.KMEER && it.parentId == base })
            assertTrue(checkNotNull(child.conversion).mapped > 0)
            assertEquals(child.conversion, library.details(child.theme.id)?.conversion)
        }
    }

    private fun ImportResult.success(): ImportResult.Success {
        check(this is ImportResult.Success) { toString() }
        return this
    }

    private fun themeZip(vararg entries: Pair<String, ByteArray>): Uri = Uri.fromFile(temp.newFile("theme.zip").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, bytes) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    })
}
