package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.ThemeValidator
import io.github.kazewwk.velum.theme.ThemeJson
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
        assertEquals(if (host == "flower") 29 else 0, theme.looseMedia.size)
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

        val base = output.resolve("bases").resolve(KmeerSlots.baseId(host))
        val target = output.resolve(host).resolve(report.themeId)
        val loaded = LoadedTheme.load(base)
        try {
            val result = ThemeValidator(InMemoryThemeRepository(listOf(loaded))).validate(target)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals(KmeerSlots.baseId(host), result.manifest?.extends?.id)
        } finally {
            loaded.source.close()
        }
        assertEquals(resources + settings, report.entries.size)
        val style = readJson(target.resolve("theme.json"))
        if (host == "flower") {
            val special = style.getValue("surfaces").jsonObject.getValue("chat").jsonObject
                .getValue("special").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("input"), special["scope"])
            assertEquals(JsonPrimitive(true), special["caseSensitive"])
            assertEquals(JsonPrimitive(0), special["duration"])
            assertEquals(29, report.entries.count {
                it.source == "setting" && it.status == ConversionStatus.MAPPED && it.reason.startsWith("Imported loose ZIP")
            })
        }
        printSummary(theme.info.name, report)
    }

    @Test
    fun adaptationLibrary() {
        val sourceCounts = mapOf("usagi" to 151, "hana" to 104, "amai" to 108, "ocha" to 117,
            "scarlet" to 78, "breeze" to 92, "rrine" to 105)
        val accountCounts = mapOf("usagi" to 0, "hana" to 69, "amai" to 69, "ocha" to 76,
            "scarlet" to 74, "breeze" to 89, "rrine" to 84)
        assertEquals(sourceCounts.keys, bases.keys)
        for ((module, report) in bases) {
            val path = output.resolve("bases").resolve(report.themeId)
            val result = ThemeValidator().validate(path)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals("kmeer.compat.$module", result.manifest?.id)
            assertEquals("由用户的 Kmeer 适配包生成", result.manifest?.author?.name)
            assertEquals(sourceCounts[module], report.entries.count { it.id != "tao_zi" })
            assertEquals(accountCounts.getValue(module), report.authorizationSkipped)
            val onDisk = readJson(path.resolve("conversion-report.json"))
            assertEquals(JsonPrimitive(report.authorizationSkipped), onDisk["authorizationSkipped"])
            val accounts = onDisk.getValue("entries").jsonArray.map { it.jsonObject }
                .filter { it["reasonCode"] == JsonPrimitive("kmeer_account_required") }
            val names = accounts.map { it.getValue("id").jsonPrimitive.content }
            assertEquals(report.authorizationSkipped, names.size)
            assertEquals(names.size, names.distinct().size)
            assertTrue(accounts.all {
                it["reason"] == JsonPrimitive("需要 Kmeer 账户授权，未导入") && it["status"] == JsonPrimitive("ignored")
            })
            if (report.authorizationSkipped > 0) {
                assertTrue(readJson(path.resolve("theme.json")).isEmpty(), "Only unavailable resources for $module")
                assertTrue(Files.notExists(path.resolve("assets")))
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
