package io.github.kazewwk.velum.manager.data

import android.net.Uri
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeKind
import io.github.kazewwk.velum.manager.api.ThemeOrigin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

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
        assertEquals(1, result.conversion?.mapped)
        assertEquals(result, f.library.importKmeerLibrary(uri))
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        assertEquals(bases, bases.map { reopened.details(it.id)!!.summary })
        assertEquals(result.conversion, reopened.details(result.theme.id)?.conversion)
        val child = f.library.import(input("theme.cmo.png", cmoFixture())) as ImportResult.Success
        assertEquals("kmeer.compat.scarlet", child.theme.parentId)
        assertTrue(f.library.delete("kmeer.compat.scarlet").isFailure)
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
        val native = File(checkNotNull(archive().path)).readBytes()
        val result = library.import(input("velum.cmo.png", native)) as ImportResult.Success
        assertEquals(ThemeOrigin.VELUM, result.theme.origin)
        assertNull(result.conversion)
    }

    @ConscryptMode(ConscryptMode.Mode.OFF)
    @Test fun importsActualAdaptationAndCmoThroughManager() = runTest {
        val samplePath = System.getenv("VELUM_KMEER_SAMPLES")
        assumeTrue(!samplePath.isNullOrBlank())
        val samples = File(checkNotNull(samplePath))
        val adaptation = listOf("adaptation-3.14.4-qq9.3.70.zip", "美化适配文件3.14.4(适用9.3.70）.zip")
            .map(samples::resolve).first(File::isFile)
        val root = temp.newFolder()
        val library = DefaultThemeLibrary(context, root.resolve("themes"), UserAssets(context, root))
        val bases = library.importKmeerLibrary(Uri.fromFile(adaptation)) as ImportResult.Success
        assertEquals(6, bases.alsoInstalled.size)
        val source = temp.newFile("extracted-theme.bin")
        ZipFile(samples.resolve("魔理沙1.0（芙兰）.zip"), Charset.forName("GB18030")).use { zip ->
            val entry = zip.entries().asSequence().single { "[静态]" in it.name && it.name.endsWith(".cmo.png") }
            zip.getInputStream(entry).use { input -> source.outputStream().use { input.copyTo(it) } }
        }
        val child = library.import(Uri.fromFile(source)) as ImportResult.Success
        assertEquals(ThemeOrigin.KMEER, child.theme.origin)
        assertEquals("kmeer.compat.scarlet", child.theme.parentId)
        assertTrue(checkNotNull(child.conversion).mapped > 0)
        assertEquals(child.conversion, library.details(child.theme.id)?.conversion)
    }
}
