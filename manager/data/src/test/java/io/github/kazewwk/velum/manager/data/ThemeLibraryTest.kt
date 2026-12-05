package io.github.kazewwk.velum.manager.data

import android.net.Uri
import io.github.kazewwk.velum.manager.api.ImageRef
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeKind
import io.github.kazewwk.velum.manager.api.ValidationIssue
import io.github.kazewwk.velum.theme.ThemeValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ThemeLibraryTest : ManagerTest() {
    @Test fun packagedExamplesInstallInParentOrder() = runTest {
        val library = fixture(backgroundScope).library
        assertEquals(ThemeKind.BASE, library.details(DEFAULT_THEME)!!.summary.kind)
        val sakura = library.details("velum.sub.sakura")!!
        assertTrue(sakura.summary.builtIn)
        assertEquals(listOf(DEFAULT_THEME, "velum.sub.sakura"), sakura.chain.map { it.id })
    }

    @Test fun validImportPersistsRecordsAndProgress() = runTest {
        val fixture = fixture(backgroundScope)
        val seen = mutableListOf<Float>()
        val result = fixture.library.import(archive(), seen::add) as ImportResult.Success
        assertEquals(THEME_ID, result.theme.id)
        assertEquals(0f, seen.first())
        assertEquals(1f, seen.last())
        assertTrue(seen.zipWithNext().all { (before, after) -> after >= before })
        assertTrue(result.theme.sizeBytes > 0)
        val reopened = DefaultThemeLibrary(context, File(fixture.root, "themes"), fixture.userAssets)
        assertEquals(result.theme, reopened.details(THEME_ID)!!.summary)
    }

    @Test fun semverBuildMetadataPersistsInExtractedLibrary() = runTest {
        val f = fixture(backgroundScope)
        assertTrue(f.library.import(archive(version = "1.0.0+build.12")) is ImportResult.Success)
        val reopened = DefaultThemeLibrary(context, File(f.root, "themes"), f.userAssets)
        assertEquals("1.0.0+build.12", reopened.details(THEME_ID)!!.summary.version)
    }

    @Test fun missingParentReportsIdAndRangeWithoutInstalling() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(archive(id = CHILD_ID, parent = THEME_ID))
        assertEquals(ImportResult.MissingParent(THEME_ID, "^1.0"), result)
        assertNull(library.details(CHILD_ID))
    }

    @Test fun incompatibleParentVersionReportsMissingParent() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive(version = "2.0.0"))
        assertEquals(ImportResult.MissingParent(THEME_ID, "^1.0"), library.import(archive(id = CHILD_ID, parent = THEME_ID)))
    }

    @Test fun unavailableParentDoesNotHideManifestErrors() = runTest {
        val library = fixture(backgroundScope).library
        val child = archive(id = "velum.thirdparty", parent = THEME_ID)
        assertTrue(library.import(child) is ImportResult.Failure)
    }

    @Test fun importRejectsNonZip() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(input("invalid.vtheme", "invalid".toByteArray())) as ImportResult.Failure
        assertTrue(result.issues.any { it.severity == ValidationIssue.Severity.ERROR })
    }

    @Test fun importRejectsTraversalEntry() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(rawArchive("../escape.png" to "data")) as ImportResult.Failure
        assertTrue(result.issues.any { "../escape" in it.location || ".." in it.message })
    }

    @Test fun importRejectsMalformedThemeJson() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(rawArchive("theme.json" to "{broken")) as ImportResult.Failure
        assertFalse(result.issues.isEmpty())
    }

    @Test fun replacementReportsPreviousVersionAndReplacesActiveVersion() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive())
        val result = library.import(archive(version = "1.1.0")) as ImportResult.Success
        assertEquals("1.0.0", result.replacedVersion)
        assertEquals("1.1.0", library.details(THEME_ID)!!.summary.version)
        assertEquals(1, library.repository().versions(THEME_ID).size)
    }

    @Test fun sameVersionAndDowngradeLeaveInstalledVersion() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive(version = "2.0.0"))
        assertTrue(library.import(archive(version = "2.0.0")) is ImportResult.Failure)
        assertTrue(library.import(archive()) is ImportResult.Failure)
        assertEquals("2.0.0", library.details(THEME_ID)!!.summary.version)
    }

    @Test fun upgradeCannotBreakAnInstalledChild() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive())
        library.import(archive(id = CHILD_ID, parent = THEME_ID))
        assertTrue(library.import(archive(version = "2.0.0")) is ImportResult.Failure)
        assertEquals("1.0.0", library.details(THEME_ID)!!.summary.version)
    }

    @Test fun builtInAndInheritedThemesCannotBeDeleted() = runTest {
        val library = fixture(backgroundScope).library
        assertTrue(library.delete("velum.sub.sakura").isFailure)
        library.import(archive())
        library.import(archive(id = CHILD_ID, parent = THEME_ID))
        assertTrue(library.delete(THEME_ID).isFailure)
        assertTrue(library.delete(CHILD_ID).isSuccess)
        assertTrue(library.delete(THEME_ID).isSuccess)
        assertNull(library.details(THEME_ID))
    }

    @Test fun detailsIncludeCoverScreenshotsChainAndAuthorUrl() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive(extra = ""","cover":"assets/cover.png","tags":["one"]""",
            assets = mapOf("assets/cover.png" to pngBytes, "screenshots/main.png" to pngBytes)))
        val detail = library.details(THEME_ID)!!
        assertEquals("https://example.org", detail.authorUrl)
        assertEquals(ImageRef.ThemeAsset(THEME_ID, "assets/cover.png"), detail.summary.cover)
        assertEquals(listOf(ImageRef.ThemeAsset(THEME_ID, "screenshots/main.png")), detail.screenshots)
        assertArrayEquals(pngBytes, library.openImage(detail.summary.cover!!)!!.use { it.readBytes() })
        assertNull(library.openImage(ImageRef.ThemeAsset(THEME_ID, "../index.json")))
    }

    @Test fun exportedLibraryThemePassesCoreValidator() = runTest {
        val library = fixture(backgroundScope).library
        library.import(archive())
        val output = temp.newFile()
        library.export(THEME_ID, Uri.fromFile(output)).getOrThrow()
        assertTrue(ThemeValidator().validate(output.toPath()).isValid)
    }

    @Test fun libraryRecordsValidationWarnings() = runTest {
        val library = fixture(backgroundScope).library
        val result = library.import(archive(theme = """{"unknownSection":{"test":1}}""")) as ImportResult.Success
        assertEquals(1, result.theme.warningCount)
        assertEquals(result.warnings, library.details(THEME_ID)!!.issues)
    }
}
