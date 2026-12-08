package io.github.kazewwk.kmeext.manager.interop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kazewwk.kmeext.kmeer.CmoContainer
import io.github.kazewwk.kmeext.kmeer.KmeerDensity
import io.github.kazewwk.kmeext.kmeer.KmeerDiyProject
import io.github.kazewwk.kmeext.kmeer.KmeerExportMapping
import io.github.kazewwk.kmeext.kmeer.KmeerExportChecklist
import io.github.kazewwk.kmeext.kmeer.KmeerResource
import io.github.kazewwk.kmeext.kmeer.KmeerStringCodec
import io.github.kazewwk.kmeext.kmeer.KmeerTheme
import io.github.kazewwk.kmeext.kmeer.KmeerThemeInfo
import io.github.kazewwk.kmeext.kmeer.MiniRealmReader
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.realm.DynamicRealm
import io.realm.RealmFieldType
import io.realm.RealmList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KmeerInteropTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun repairsOversizeAndAmbiguousCmoPreviews() {
        val original = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).let { bitmap ->
            try {
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
        val marker = byteArrayOf(0x10, 0x3e, 3, 3, 0x1e, 0, 0, 0x31, 0x55, 0x58, 0x30, 2)
        fun checkRepair(payload: ByteArray) {
            val type = "raNd".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(type); update(payload) }
            val chunk = ByteBuffer.allocate(12 + payload.size).putInt(payload.size).put(type).put(payload)
                .putInt(crc.value.toInt()).array()
            val input = original.copyOf(original.size - 12) + chunk + original.takeLast(12).toByteArray()
            val repaired = compatibleCmoPreview(input)
            CmoContainer.validateExportPreview(repaired)
            assertTrue(repaired.size < input.size)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(repaired, 0, repaired.size, bounds)
            assertEquals(120, bounds.outWidth)
            assertEquals(80, bounds.outHeight)
        }
        assertArrayEquals(original, compatibleCmoPreview(original))
        checkRepair(marker)
        checkRepair(ByteArray(12 * 1024 * 1024))
    }

    @Test
    fun preflightReportsNormalizedHostValuesAndRepairs() {
        val theme = KmeerTheme(4, KmeerThemeInfo("测试", hostModule = "flan",
            hostOverrides = mapOf("main" to "flower")), emptyMap(), emptyMap())
        val mapping = KmeerExportMapping(theme, KmeerExportChecklist(emptySet(), emptySet(), emptyList()))
        val valid = hostModuleCheck(mapping)
        assertEquals(KmeerExportCheck.Status.PASSED, valid.status)
        assertTrue(valid.detail.orEmpty().contains("全局 flan · 主页 flower"))
        val repaired = hostModuleCheck(mapping.copy(hostRepairs = listOf("未知宿主模块已修复")))
        assertEquals(KmeerExportCheck.Status.WARNING, repaired.status)
        assertTrue(repaired.detail.orEmpty().contains("未知宿主模块已修复"))
    }

    @Test
    fun sdkWritesSchema4AndKmeextReadsVersion23() {
        temporary { directory ->
            val png = png(0xff244675.toInt())
            val video = ByteArray(5_200_005) { ((it % 31) + 32).toByte() }
            val theme = KmeerTheme(4, KmeerThemeInfo("联调主题", "中文作者", "flower", description = "第一行\n第二行"),
                mapOf("bubble" to KmeerResource(mapOf(KmeerDensity.HD to png, KmeerDensity.FHD to png, KmeerDensity.QHD to png)),
                    "chat_anim_bg" to KmeerResource(mapOf(KmeerDensity.QHD to video))),
                mapOf("home_item_topico_text" to "置顶"), png)
            val key = ByteArray(64).also(SecureRandom()::nextBytes)
            val realm = File(directory, "test.realm").toPath()
            KmeerRealmWriter.write(context, realm, key, theme)

            DynamicRealm.getInstance(KmeerRealmWriter.configuration(realm, key)).use { db ->
                assertEquals(4L, db.version)
                assertEquals(setOf("AobaImage", "AobaString", "AobaData"), db.schema.all.map { it.className }.toSet())
                for ((name, fields) in mapOf(
                    "AobaImage" to mapOf("id" to RealmFieldType.STRING, "kmmod" to RealmFieldType.STRING,
                        "hd" to RealmFieldType.STRING, "fhd" to RealmFieldType.STRING, "qhd" to RealmFieldType.STRING,
                        "hdData" to RealmFieldType.BINARY, "fhdData" to RealmFieldType.BINARY,
                        "qhdData" to RealmFieldType.BINARY, "k2" to RealmFieldType.BINARY),
                    "AobaString" to mapOf("id" to RealmFieldType.STRING, "content" to RealmFieldType.STRING,
                        "k1" to RealmFieldType.BINARY),
                    "AobaData" to mapOf("id" to RealmFieldType.STRING, "content" to RealmFieldType.STRING_LIST,
                        "k0" to RealmFieldType.BINARY),
                )) {
                    val schema = requireNotNull(db.schema.get(name))
                    assertEquals(fields.keys, schema.fieldNames)
                    assertFalse(schema.hasPrimaryKey())
                    for ((field, type) in fields) {
                        assertEquals(type, schema.getFieldType(field))
                        if (type != RealmFieldType.STRING_LIST) assertTrue("$name.$field", schema.isNullable(field))
                    }
                }
                db.beginTransaction()
                try {
                    val row = db.createObject("AobaData")
                    val values = RealmList<String>()
                    values.add(null)
                    row.setList("content", values)
                    assertEquals(listOf<String?>(null), row.getList("content", String::class.java).toList())
                } finally {
                    db.cancelTransaction()
                }
                assertEquals(3L, db.where("AobaString").count())
                assertEquals(4L, db.where("AobaImage").count())
                val strings = db.where("AobaString").findAll().associate { it.getString("id") to it.getString("content") }
                assertArrayEquals(png, KmeerStringCodec.decode(strings.getValue("style_cover")!!))
                assertEquals("置顶", strings["home_item_topico_text"])
                assertEquals("2", db.where("AobaImage").equalTo("id", "chat_anim_bg").findFirst()!!.getString("qhd"))
                assertArrayEquals(png, db.where("AobaImage").equalTo("id", "bubble").findFirst()!!.getBlob("hdData"))
            }
            val bytes = ByteArrayOutputStream().also { CmoContainer.write(png, key, realm, it) }.toByteArray()
            val cmo = CmoContainer.parse(bytes)
            val mini = MiniRealmReader(cmo.decryptRealm())
            assertEquals(23, mini.formatVersion)
            assertEquals(4L, mini.schemaVersion)
            assertArrayEquals(png, cmo.preview)
            assertEquals(signature(theme), signature(KmeerTheme.read(cmo)))
        }
    }

    @Test
    fun diyPublishesEditableSchemeToStudio() = runBlocking {
        temporary { directory ->
            val manager = KmeextManagerProvider.get(context)
            val theme = KmeerTheme(4, KmeerThemeInfo("联调 DIY 工程", "工程作者", "flower", description = "第一行\n第二行"),
                mapOf("home_main_bg_1" to KmeerResource(mapOf(KmeerDensity.QHD to png(0xff123456.toInt())))),
                mapOf("home_item_topico_text" to "置顶=常用"), png(0xff876543.toInt()),
                preview = png(0xff223344.toInt()))
            val file = File(directory, "工程.cmoera.png")
            file.outputStream().use { KmeerDiyProject.write(theme, it) }
            val importer = DefaultKmeerDiyImporter(context, manager)
            val project = importer.importProject(Uri.fromFile(file)).getOrThrow()
            assertEquals(theme.info.name, project.name)
            assertTrue(project.overrides.toString().contains("user-assets/"))
            val updated = manager.scheme.update {
                it.copy(name = project.name, baseId = project.moduleId, layers = emptyList(), overrides = project.overrides)
            }.getOrThrow()
            assertEquals(project.moduleId, updated.baseId)
            assertTrue(manager.scheme.preview(HostApp.QQ, false).theme.toString().contains("置顶=常用"))
            val result = importer.install(Uri.fromFile(file))
            assertTrue(result.installation.toString(), result.installation is ImportResult.Success)
            val scheme = requireNotNull(result.scheme)
            assertEquals(theme.info.name, scheme.name)
            assertEquals("kmeer.compat.hana", scheme.baseId)
            assertEquals(scheme.baseId, manager.scheme.update { scheme }.getOrThrow().baseId)
            val preview = manager.scheme.preview(HostApp.QQ, false)
            assertTrue(preview.theme.toString().contains("置顶=常用"))
            val check = file.outputStream().use { DefaultKmeerExporter(context, manager).exportDiy(scheme.layers.single().themeId, it) }
            assertEquals(theme.resources.keys, check.resourceIds)
            val roundTrip = KmeerDiyProject.read(file.toPath(), File(directory, "roundtrip").toPath(), AndroidPngReader::bounds)
            assertEquals(signature(theme), signature(roundTrip))
        }
    }

    @Test
    fun studioKeepsSectionParentsAndReturnsEncodingNotices() = runBlocking {
        temporary { directory ->
            val image = png(0xff315788.toInt())
            val invalid = byteArrayOf(0xff.toByte())
            val file = File(directory, "section.cmoera.png")
            fun writeProject(target: File, metadata: ByteArray, index: ByteArray, extra: Map<String, ByteArray>) {
                target.outputStream().use { raw ->
                    raw.write(image)
                    ZipOutputStream(raw).use { zip ->
                        val files = mapOf("主题信息.ini" to metadata, "索引.ini" to index, "封面.png" to image) + extra
                        for ((name, bytes) in files) {
                            zip.putNextEntry(ZipEntry(name))
                            zip.write(bytes)
                            zip.closeEntry()
                        }
                    }
                }
            }
            writeProject(file, "主题名称=P1 分区工程\n宿主模块=flower\n聊天宿主=flan\n作者=杭".toByteArray() + invalid,
                "chat_edit_hint_text=聊天".toByteArray() + invalid + "提示".toByteArray(), emptyMap())
            val manager = KmeextManagerProvider.get(context)
            val importer = DefaultKmeerDiyImporter(context, manager)
            val result = importer.importForStudio(Uri.fromFile(file)).getOrThrow()
            assertEquals("kmeer.compat.hana", result.baseId)
            assertEquals(2, result.notices.count { "含无效编码" in it })
            assertTrue(result.overrides.isEmpty())
            val id = result.layers.single().themeId
            val archive = File(directory, "installed.kxtheme")
            manager.themes.export(id, Uri.fromFile(archive)).getOrThrow()
            val loaded = LoadedTheme.load(archive.toPath())
            loaded.source.use {
                assertEquals(mapOf("chat" to "kmeer.compat.scarlet"), ThemeResolver.sectionParents(loaded))
            }
            manager.scheme.update(result::applyTo).getOrThrow()
            val preview = manager.scheme.preview(HostApp.QQ, false)
            assertTrue(preview.issues.toString(), preview.issues.none { it.severity.name == "ERROR" })
            assertTrue(preview.theme.toString().contains("聊天提示"))

            val audio = File(directory, "audio.cmoera.png")
            writeProject(audio, "主题名称=P1 音频工程\n宿主模块=flower".toByteArray(),
                "home_top_ico_logo=logo.png\nring_1=ring.ogg".toByteArray(),
                mapOf("资源/logo.png" to image, "资源/ring.ogg" to "OggSfixture".toByteArray()))
            val unsupported = importer.importForStudio(Uri.fromFile(audio)).exceptionOrNull()
            assertTrue(unsupported?.message.orEmpty(), unsupported?.message.orEmpty().contains("导入主题文件"))
            val installed = importer.install(Uri.fromFile(audio))
            assertTrue(installed.installation.toString(), installed.installation is ImportResult.Success)
        }
    }

    @Test
    fun largeDiyVideosAndBudgetRejectionOnTheSameHeap() = runBlocking {
        temporary { directory ->
            val manager = KmeextManagerProvider.get(context)
            val importer = DefaultKmeerDiyImporter(context, manager)
            fun staging() = context.cacheDir.list().orEmpty().filter { it.startsWith("kmeer-diy-") }.toSet()
            val initialStaging = staging()
            fun videoProject(name: String, vararg sizes: Int): File {
                val ids = listOf("home_anim_bg", "chat_anim_bg", "side_anim_bg")
                val image = png(0xff354675.toInt())
                val clip = InstrumentationRegistry.getInstrumentation().context.assets.open("interop-small.mp4")
                    .use { it.readBytes() }
                val empty = ByteArray(64 * 1024)
                return File(directory, "$name.cmoera.png").apply {
                    outputStream().use { file ->
                        file.write(image)
                        // Working ZIP offsets start at zero, independently of the PNG prefix.
                        ZipOutputStream(file).use { zip ->
                            fun entry(path: String, data: ByteArray) {
                                zip.putNextEntry(ZipEntry(path))
                                zip.write(data)
                                zip.closeEntry()
                            }
                            entry("主题信息.ini", "主题名称=$name\n宿主模块=flower\n作者=测试".toByteArray())
                            entry("索引.ini", sizes.indices.joinToString("\n") { "${ids[it]}=clip-$it.mp4" }.toByteArray())
                            entry("封面.png", image)
                            sizes.forEachIndexed { index, size ->
                                // A valid ISO BMFF free box enlarges the synthetic playable clip without heap allocation.
                                val padding = ByteBuffer.allocate(9).putInt(size - clip.size)
                                    .put("free".toByteArray(Charsets.US_ASCII)).put(index.toByte()).array()
                                fun chunks(consume: (ByteArray, Int, Int) -> Unit) {
                                    consume(clip, 0, clip.size)
                                    consume(padding, 0, padding.size)
                                    var remaining = size - clip.size - padding.size
                                    while (remaining > 0) {
                                        val count = minOf(remaining, empty.size)
                                        consume(empty, 0, count)
                                        remaining -= count
                                    }
                                }
                                val checksum = CRC32().also { chunks(it::update) }
                                zip.putNextEntry(ZipEntry("资源/clip-$index.mp4").apply {
                                    method = ZipEntry.STORED
                                    this.size = size.toLong()
                                    compressedSize = size.toLong()
                                    crc = checksum.value
                                })
                                chunks(zip::write)
                                zip.closeEntry()
                            }
                        }
                    }
                }
            }

            val mib = 1024 * 1024
            val each = 60 * mib
            val valid = videoProject("大视频工程", each, each, each)
            val project = importer.importProject(Uri.fromFile(valid)).getOrThrow()
            val references = Regex("user-assets/[^\" ]+\\.mp4").findAll(project.overrides.toString())
                .map { it.value }.toSet()
            assertEquals(3, references.size)
            val counter = ByteArray(64 * 1024)
            for (reference in references) {
                val length = requireNotNull(manager.themes.openImage(ImageRef.UserAsset(reference))).use { input ->
                    var count = 0L
                    while (true) {
                        val size = input.read(counter)
                        if (size < 0) break
                        count += size
                    }
                    count
                }
                assertEquals(each.toLong(), length)
            }
            assertEquals(initialStaging, staging())

            val oversized = videoProject("超出预算的工程", 64 * mib + 1)
            val rejected = importer.importProject(Uri.fromFile(oversized))
            assertTrue(rejected.exceptionOrNull()?.message.orEmpty(), rejected.isFailure)
            assertTrue(rejected.exceptionOrNull()?.message.orEmpty().contains("64 MiB"))
            assertEquals(initialStaging, staging())

            val installed = importer.install(Uri.fromFile(valid))
            assertTrue(installed.installation.toString(), installed.installation is ImportResult.Success)
            assertNotNull(installed.scheme)
            val retry = videoProject("拒绝后继续导入", 1024 * 1024)
            assertEquals("拒绝后继续导入", importer.importProject(Uri.fromFile(retry)).getOrThrow().name)
            assertEquals(initialStaging, staging())
        }
    }

    @Test
    fun realThemesRetainEveryOriginalIdAndAssetThroughSdk() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val sampleDir = args.getString("interopSamples")
        val exportDir = args.getString("interopCopyExports")?.let(::File)?.apply { mkdirs() }
        assumeTrue("Pass interopSamples with the six original .cmo.png files", sampleDir != null)
        val samples = File(requireNotNull(sampleDir)).listFiles { file -> file.name.endsWith(".cmo.png") }
            .orEmpty().sortedBy { it.name }
        assertEquals(6, samples.size)
        for (sample in samples) temporary { directory ->
            val manager = KmeextManagerProvider.get(context)
            val expected = signature(KmeerTheme.read(sample.toPath(), File(directory, "original").toPath()))
            val result = manager.themes.import(Uri.fromFile(sample))
            assertTrue(result.toString(), result is ImportResult.Success)
            val id = (result as ImportResult.Success).theme.id
            val packed = File(directory, "installed.kxtheme")
            manager.themes.export(id, Uri.fromFile(packed)).getOrThrow()
            val installed = LoadedTheme.load(packed.toPath())
            val before = installed.source.use { signature(KmeerExportMapping.from(installed, File(directory, "mapped").toPath()).theme) }
            val output = File(directory, "export.cmo.png")
            val checklist = output.outputStream().use { DefaultKmeerExporter(context, manager).export(id, it) }
            assertEquals(expected, before)
            assertEquals(expected.resources.keys, checklist.resourceIds)
            assertEquals(expected.settings.keys, checklist.settingIds)
            assertEquals(expected, signature(KmeerTheme.read(output.toPath(), File(directory, "readback").toPath())))
            sdkReopensExport(output, File(directory, "reopened.realm"), expected)
            exportDir?.let { output.copyTo(File(it, sample.name), overwrite = true) }
            println("${sample.name}: ${checklist.resourceIds.size} resources, ${checklist.settingIds.size} settings")
        }
    }

    private fun sdkReopensExport(file: File, realm: File, expected: Signature) {
        val key = CmoContainer.read(file.toPath()).let { container ->
            realm.writeBytes(container.encryptedRealm)
            container.key
        }
        DynamicRealm.getInstance(KmeerRealmWriter.configuration(realm.toPath(), key)).use { db ->
            assertEquals(4L, db.version)
            val settings = db.where("AobaString").findAll().associate { it.getString("id") to it.getString("content") }
            assertEquals(expected.settings, settings - "style_info" - "style_cover")
            assertEquals(expected.ini, KmeerStringCodec.decode(requireNotNull(settings["style_info"])).toString(Charsets.UTF_8))
            val ids = db.where("AobaImage").findAll().mapTo(mutableSetOf()) { requireNotNull(it.getString("id")) }
            assertEquals(expected.resources.keys, ids.filterNot { id ->
                id.substringBeforeLast('.').endsWith("_anim_bg") && id.substringAfterLast('.').toIntOrNull() != null
            }.toSet())
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray().also { bitmap.recycle() }
    }

    private data class Signature(
        val info: KmeerThemeInfo,
        val settings: Map<String, String>,
        val resources: Map<String, Map<KmeerDensity, String>>,
        val cover: String?,
        val preview: String?,
        val ini: String,
    )

    private fun signature(theme: KmeerTheme): Signature {
        fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).contentToString()
        return Signature(theme.info, theme.settings, theme.resources.mapValues { (_, resource) -> resource.variants.mapValues { hash(it.value) } },
            theme.cover?.let(::hash), theme.preview?.let(::hash), theme.exportInfoIni().toString(Charsets.UTF_8))
    }

    private inline fun temporary(action: (File) -> Unit) {
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "interop-test-").toFile()
        try {
            action(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}
