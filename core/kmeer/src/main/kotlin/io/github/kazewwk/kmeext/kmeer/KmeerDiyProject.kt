// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipEntryInfo
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The builder appends its working directory as a ZIP after the preview PNG's IEND. */
object KmeerDiyProject {
    private const val INFO = "主题信息.ini"
    private const val INDEX = "索引.ini"
    private const val COVER = "封面.png"
    private const val ASSETS = "资源"
    private val folders = mapOf(KmeerDensity.HD to "hd", KmeerDensity.FHD to "fhd", KmeerDensity.QHD to "2k")

    private const val INI_BYTES = MIB
    private const val IMAGE_BYTES = 16 * MIB
    private const val IMAGE_PIXELS = 16L * MIB
    private val imageExtensions = setOf("png", "apng", "jpg", "jpeg", "gif", "webp")

    /** File-backed resources remain readable until the caller cleans up its import staging directory. */
    fun read(
        path: Path,
        unpacked: Path,
        imageBounds: (Path) -> Pair<Int, Int>? = DesktopKmeerPngReader::bounds,
    ): KmeerTheme = RandomAccessInput.of(path).use { file ->
        checkFormat(file.size <= MAX_INPUT) { "DIY 工程超过 256 MiB" }
        val end = PngStructure.fileEnd(file)
        checkFormat(end <= IMAGE_BYTES) { "DIY 预览图片超过 16 MiB" }
        checkPngBounds(file.read(0, 24), "预览.png")
        val zipSize = file.size - end
        checkFormat(zipSize >= 4 && ByteBuffer.wrap(file.read(end.toLong(), 4)).int == 0x504b0304) {
            "DIY 预览 PNG 后缺少 ZIP"
        }
        val payload = object : RandomAccessInput {
            override val size = zipSize
            override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
                if (position < 0 || position > size - length) throw EOFException()
                file.readFully(end.toLong() + position, buffer, offset, length)
            }
            override fun close() = Unit // The outer scope owns the file.
        }
        val zip = atStage(KmeerImportStage.DIRECTORY) {
            ZipArchive.open(payload, ZipLimits(maxEntryBytes = MAX_INPUT.toLong(), maxRatio = 2000, maxDirectoryBytes = MIB.toLong()),
                legacyNameCharset = Charset.forName("GB18030"))
        }
        zip.use {
            val files = zip.files
            checkFormat(files.all { KmeerThemeArchive.safeMember(it.name) }) { "DIY ZIP 包含无效路径" }
            val totalLimit = MAX_INPUT.toLong() - end
            checkFormat(files.sumOf { it.declaredSize } <= totalLimit) { "DIY 工程解压总量超过 256 MiB" }
            for (entry in files) {
                checkFormat(entry.declaredSize <= MAX_ASSET) {
                    "DIY 素材 ${entry.name} 超过 Kmeext 64 MiB 单条目上限（Kmeer 构建器允许视频至 160 MiB）"
                }
                val extension = entry.name.substringAfterLast('.', "").lowercase()
                if (extension == "ini") {
                    checkFormat(entry.declaredSize <= INI_BYTES) { "DIY 配置 ${entry.name} 超过 1 MiB" }
                } else if (extension in imageExtensions) {
                    checkFormat(entry.declaredSize <= IMAGE_BYTES) { "DIY 图片 ${entry.name} 超过 16 MiB" }
                }
            }

            Files.createDirectories(unpacked)
            val budget = ZipArchive.TotalBudget(totalLimit)
            fun unpack(entry: ZipEntryInfo): Path = atStage(KmeerImportStage.MEDIA, entry.ordinal, entry.name) {
                unpacked.resolve(entry.ordinal.toString()).also { target ->
                    Files.newOutputStream(target).use { output -> zip.stream(entry, budget, output::write) }
                }
            }
            fun required(name: String): ZipEntryInfo =
                zip.entry(name)?.takeUnless { it.isDirectory } ?: throw KmeerFormatException("DIY 工程缺少 $name")

            val info = Files.readAllBytes(unpack(required(INFO)))
            val decodedInfo = info.kmeerText()
            val decodedIndex = Files.readAllBytes(unpack(required(INDEX))).kmeerText()
            val coverFile = unpack(required(COVER))
            DataInputStream(Files.newInputStream(coverFile)).use { input ->
                checkFormat(Files.size(coverFile) >= 24) { "DIY 封面 PNG 不完整" }
                checkPngBounds(ByteArray(24).also(input::readFully), COVER)
            }
            val cover = Files.readAllBytes(coverFile)
            checkFormat(PngStructure.read(cover).end == cover.size) { "无效的 DIY 封面 PNG" }

            val staged = mutableMapOf<String, KmeerAsset>()
            fun resource(name: String): KmeerAsset? {
                val entry = zip.entry(name)?.takeUnless { it.isDirectory } ?: return null
                return staged.getOrPut(name) {
                    val local = unpack(entry)
                    val asset = KmeerAsset(local)
                    if (asset.media()?.kind == MediaKind.IMAGE) {
                        checkFormat(asset.size <= IMAGE_BYTES) { "DIY 图片 $name 超过 16 MiB" }
                        checkImageBounds(imageBounds(local), name)
                    }
                    asset
                }
            }

            val resources = linkedMapOf<String, KmeerResource>()
            val settings = linkedMapOf<String, String>()
            for ((id, value) in index(decodedIndex.text)) {
                val variants = buildMap {
                    if (KmeerThemeArchive.safeMember(value)) {
                        for ((density, folder) in folders) {
                            resource("$ASSETS/$folder/$value")?.let { put(density, it) }
                        }
                        if (isEmpty()) resource("$ASSETS/$value")?.let { put(KmeerDensity.QHD, it) }
                    }
                }
                if (variants.isEmpty()) settings[id] = value.replace("\uFFFD", "")
                else resources[id] = KmeerResource.fromAssets(variants)
            }
            val notices = buildList {
                if (decodedInfo.damaged) add(DAMAGED_THEME_INFO)
                if (decodedIndex.damaged) add("索引.ini 含无效编码，已忽略无法解码的字符和损坏的键。")
            }
            val preview = file.read(0, end)
            checkFormat(PngStructure.read(preview).end == end) { "无效的 DIY 预览 PNG" }
            KmeerTheme(4, KmeerThemeInfo.parse(decodedInfo.text), resources, settings, cover,
                preview = preview, infoIni = info, notices = notices)
        }
    }

    private fun checkPngBounds(header: ByteArray, name: String) {
        val data = ByteBuffer.wrap(header)
        checkFormat(PngStructure.matches(header) && data.getInt(8) == 13 && data.getInt(12) == 0x49484452) {
            "无效的 DIY PNG 图片 $name"
        }
        checkImageBounds(data.getInt(16) to data.getInt(20), name)
    }

    private fun checkImageBounds(bounds: Pair<Int, Int>?, name: String) {
        val (width, height) = bounds ?: throw KmeerFormatException("无法读取 DIY 图片 $name 的尺寸")
        checkFormat(width > 0 && height > 0 && width.toLong() * height <= IMAGE_PIXELS) {
            "DIY 图片 $name 超过 16 Mi 像素上限或尺寸无效"
        }
    }

    /** Writes the same DIY directory shape, independently of Realm. Leaves [output] open. */
    fun write(theme: KmeerTheme, output: OutputStream) {
        val preview = theme.preview ?: throw KmeerFormatException("DIY requires a PNG preview")
        val cover = theme.cover ?: preview
        checkFormat(listOf(preview, cover).all { it.size <= MAX_ASSET && PngStructure.read(it).end == it.size }) {
            "DIY preview and cover must be standalone PNGs"
        }
        val index = theme.settings.toMutableMap()
        val files = linkedMapOf<String, KmeerAsset>()
        val usedNames = mutableSetOf<String>()
        files[INFO] = KmeerAsset(theme.exportInfoIni())
        files[COVER] = KmeerAsset(cover)
        for ((id, resource) in theme.resources) {
            val media = (resource.preferredAsset(KmeerDensity.QHD) ?: continue).media()
            val reference = index[id]
            checkFormat(reference == null || KmeerThemeArchive.isMediaFilename(reference)) {
                "DIY index cannot store both a setting and a resource for $id"
            }
            val generated = KmeerAssets.hash(id.toByteArray(Charsets.UTF_8)) + "." + (media?.extension ?: "bin")
            val name = reference?.trim()?.replace('\\', '/')?.takeIf(KmeerThemeArchive::safeMember)
                ?.takeUnless { it in usedNames } ?: generated
            checkFormat(usedNames.add(name)) { "Duplicate DIY asset name: $name" }
            index[id] = name
            for ((density, asset) in resource.assets) files["$ASSETS/${folders.getValue(density)}/$name"] = asset
        }
        files[INDEX] = KmeerAsset(buildString {
            for ((id, value) in index) {
                checkFormat(id.isNotBlank() && '=' !in id && id.none { it == '\r' || it == '\n' } &&
                    value.none { it == '\r' || it == '\n' }) { "DIY index cannot represent $id" }
                appendLine("$id=$value")
            }
        }.toByteArray(Charsets.UTF_8))
        checkFormat(files.size < ZipLimits.THEME.maxEntries &&
            files.values.all { it.size <= MAX_ASSET } &&
            files.values.sumOf { it.size } + preview.size < MAX_INPUT) { "DIY project exceeds size or entry limit" }
        output.write(preview)
        // Start ZIP offsets at zero and allow ZipOutputStream to release its deflater.
        ZipOutputStream(object : java.io.FilterOutputStream(output) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        }).use { zip ->
            zip.putNextEntry(ZipEntry("$ASSETS/"))
            zip.closeEntry()
            for ((name, asset) in files) {
                zip.putNextEntry(ZipEntry(name))
                asset.open().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun index(text: String): Map<String, String> = buildMap {
        for (line in text.lineSequence()) {
            val delimiter = line.indexOf('=')
            if (delimiter <= 0) continue
            val id = line.substring(0, delimiter)
            if ('\uFFFD' in id) continue
            val value = line.substring(delimiter + 1)
            checkFormat(put(id, value) == null) { "Duplicate DIY index key: $id" }
        }
    }
}
