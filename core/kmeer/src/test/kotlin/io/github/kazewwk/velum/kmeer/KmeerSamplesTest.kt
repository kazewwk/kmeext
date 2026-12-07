package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.ThemeValidator
import io.github.kazewwk.velum.theme.ThemeJson
import io.github.kazewwk.velum.theme.HostTarget
import io.github.kazewwk.velum.theme.ThemeResolver
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@EnabledIfEnvironmentVariable(named = "VELUM_KMEER_SAMPLES", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KmeerSamplesTest {
    companion object {
        @TempDir
        @JvmStatic
        lateinit var output: Path
    }

    private val samples by lazy { Path.of(System.getenv("VELUM_KMEER_SAMPLES")) }
    private val bases by lazy {
        val archive = listOf("adaptation-3.14.4-qq9.3.70.zip", "美化适配文件3.14.4(适用9.3.70）.zip")
            .map(samples::resolve).firstOrNull(Files::isRegularFile)
        assertNotNull(archive, "Add the original 3.14.4 adaptation ZIP to $samples")
        KmeerLibraryImporter().import(archive, output.resolve("bases"))
    }

    private fun sampleArchive(host: String): Path =
        samples.resolve(if (host == "flower") "初音未来1.0（花翼）.zip" else "魔理沙1.0（芙兰）.zip")

    private val convertedArchives by lazy {
        assertEquals(7, bases.size)
        listOf("flower", "flan").associateWith { host ->
            KmeerConverter().convertArchive(sampleArchive(host), output.resolve(host), output.resolve("bases"))
        }
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(
        "flower,无漂浮,30,108,0",
        "flower,有漂浮,33,105,0",
        "flan,静态,36,120,0",
        "flan,动态1,37,119,1",
        "flan,动态2,38,118,2",
        "flan,动态3,39,117,3",
    )
    fun variants(host: String, variant: String, resources: Int, settings: Int, videos: Int) {
        assertEquals(7, bases.size)
        val archive = sampleArchive(host)
        val report = convertedArchives.getValue(host).entries.single { "[$variant]" in it.key }.value
        val theme = KmeerThemeArchive.open(archive).use { zip ->
            zip.read(zip.members.single { "[$variant]" in it })
        }
        assertTrue(if (host == "flower") theme.looseMedia.size >= 29 else theme.looseMedia.isEmpty())
        assertEquals(1L, theme.schemaVersion)
        assertEquals(host, theme.info.hostModule)
        assertEquals(resources, theme.resources.size)
        assertEquals(settings, theme.settings.size)
        assertEquals(videos, theme.resources.values.count { Media.detect(it.variants.values.first())?.video == true })
        assertNotNull(theme.cover)
        val knownVideos = mapOf(
            "home_anim_bg" to "47c59aab8ea699b42aa413df8e06a1fa42b5c05aeac24c69eb499a9f0123ff90",
            "chat_anim_bg" to "5668155059fc56fde3133d5bbe44c3a78e35e4ffe2a384f3714432a58e813d3e",
            "side_anim_bg" to "bab521d36c36929a764eb15b42baa11b5f9baf5eed3dccc7d0efd74048c71921",
        )
        for ((id, digest) in knownVideos) {
            theme.resources[id]?.preferred(KmeerDensity.QHD)?.let { assertEquals(digest, KmeerAssets.hash(it)) }
        }

        val target = output.resolve(host).resolve(report.themeId)
        val loaded = bases.values.map { LoadedTheme.load(output.resolve("bases").resolve(it.themeId)) }
        try {
            val repo = InMemoryThemeRepository(loaded)
            val result = ThemeValidator(repo).validate(target)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals(KmeerSlots.baseId(host), result.manifest?.extends?.id)
            LoadedTheme.load(target).source.use { source ->
                val resolved = ThemeResolver(repo).resolve(LoadedTheme.load(source))
                for (app in HostTarget.entries) {
                    for (dark in listOf(false, true)) {
                        assertNotNull(resolved.view(app, dark).model.surface("chat").background)
                    }
                }
            }
        } finally {
            loaded.forEach { it.source.close() }
        }
        assertEquals(resources + settings, report.entries.size)
        val style = readJson(target.resolve("theme.json")).getValue("apps").jsonObject.getValue("qq").jsonObject
        if (host == "flower") {
            val special = style.getValue("surfaces").jsonObject.getValue("chat").jsonObject
                .getValue("special").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("input"), special["scope"])
            assertEquals(JsonPrimitive(true), special["caseSensitive"])
            assertEquals(JsonPrimitive(0), special["duration"])
            assertTrue(report.entries.count {
                it.source == "setting" && it.status == ConversionStatus.MAPPED && it.reason.startsWith("Imported loose ZIP")
            } >= 29)
        }
        printSummary(theme.info.name, report)
    }

    @Test
    fun adaptationLibrary() {
        val modules = listOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine")
        assertEquals(modules.toSet(), bases.keys)
        for ((module, report) in bases) {
            val path = output.resolve("bases").resolve(report.themeId)
            val result = ThemeValidator().validate(path)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals("kmeer.compat.$module", result.manifest?.id)
            assertEquals("3.14.4", result.manifest?.version.toString())
            assertEquals("Kmeer", result.manifest?.author?.name)
            assertTrue(report.counts.getValue(ConversionStatus.MAPPED) > 0)
            val catalog = readJson(path.resolve("kmeer-resources.json"))
            assertTrue(catalog.isNotEmpty())
            assertTrue("tao_zi" !in catalog)
            assertTrue(report.entries.filter { it.reasonCode == "kmeer_account_required" && it.id !in catalog }.all {
                it.reason == "账户关联行，未读取素材列" && it.status == ConversionStatus.IGNORED
            })
            val onDisk = readJson(path.resolve("conversion-report.json"))
            assertEquals(JsonPrimitive(report.authorizationSkipped), onDisk["authorizationSkipped"])
            for (asset in catalog.values.flatMap { it.jsonObject.values }) {
                val file = path.resolve(asset.jsonObject.getValue("file").jsonPrimitive.content)
                assertTrue(Files.isRegularFile(file))
                assertNotNull(asset.jsonObject["npTc"])
            }
            printSummary(module, report)
        }
    }

    private fun readJson(path: Path) = ThemeJson.parseObject(Files.readAllBytes(path), path.toString())

    private fun printSummary(name: String, report: ConversionReport) {
        val examples = report.entries.filter { it.status == ConversionStatus.UNMAPPED }.take(4)
            .joinToString { it.id }
        println("$name ${report.counts} authorizationSkipped=${report.authorizationSkipped} " +
            "unverified=${report.entries.count { it.reasonCode == "kmeer_access_unverified" }} unmappedExamples=[$examples]")
    }
}
