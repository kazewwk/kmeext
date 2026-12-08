package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.UserAssetImport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.source.DirectoryThemeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID

internal class UserAssets(private val context: Context, private val root: File) {
    private val directory get() = File(root, "user-assets").ensureDirectory()
    private val batches = Mutex()
    fun source() = DirectoryThemeSource(root.ensureDirectory().toPath())

    fun file(path: String): File? =
        if (AssetRefs.isUser(path) && PathRules.isValid(path)) File(root, path).takeIf(File::isFile) else null

    fun open(path: String): InputStream? = resultOf { file(path)?.inputStream() }.getOrNull()

    fun import(uri: Uri, kind: UserAssetKind): String {
        val prepared = prepare(uri, kind, directory) {}
        try {
            val name = "${UUID.randomUUID()}.${prepared.extension}"
            File(directory, name).replaceWith(prepared.file)
            return "user-assets/$name"
        } finally {
            prepared.file.delete()
        }
    }

    suspend fun <T> importBatch(
        requests: List<UserAssetImport>,
        dispatcher: CoroutineDispatcher,
        build: (List<String>) -> T,
    ): T = batches.withLock {
        val written = mutableListOf<File>()
        try {
            withContext(dispatcher) {
                val context = currentCoroutineContext()
                val target = directory
                val staging = Files.createTempDirectory(target.toPath(), ".batch-").toFile()
                try {
                    val prepared = requests.map { request ->
                        context.ensureActive()
                        val asset = prepare(request.source, request.kind, staging, context::ensureActive)
                        asset.file.sha256() + "." + asset.extension to asset.file
                    }
                    val result = build(prepared.map { (name, _) -> "user-assets/$name" })
                    for ((name, candidate) in prepared) {
                        context.ensureActive()
                        val installed = File(target, name)
                        if (installed.exists()) {
                            check(installed.isFile && installed.length() == candidate.length()) {
                                "现有素材无法复用：$name"
                            }
                        } else {
                            installed.replaceWith(candidate)
                            written += installed
                        }
                    }
                    context.ensureActive()
                    result
                } finally {
                    staging.deleteRecursively()
                }
            }
        } catch (failure: Throwable) {
            // Keep the batch lock while removing only files published by this batch.
            withContext(NonCancellable + dispatcher) {
                for (file in written.asReversed()) {
                    try {
                        Files.deleteIfExists(file.toPath())
                    } catch (cleanup: Exception) {
                        failure.addSuppressed(cleanup)
                    }
                }
            }
            throw failure
        }
    }

    private data class Prepared(val file: File, val extension: String)

    private fun prepare(uri: Uri, kind: UserAssetKind, staging: File, checkActive: () -> Unit): Prepared {
        val limit = when (kind) {
            UserAssetKind.VIDEO -> 200L * 1024 * 1024
            UserAssetKind.FONT -> 30L * 1024 * 1024
            else -> 20L * 1024 * 1024
        }
        val mime = context.contentResolver.getType(uri)?.substringBefore(';')?.trim()?.lowercase()
        val temp = File.createTempFile(".import-", ".tmp", staging)
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
                require(asset.length <= limit) { "素材超过大小上限（${limit / (1024 * 1024)} MiB）" }
                asset.createInputStream().use { input ->
                    temp.outputStream().use { output -> input.copyBounded(output, limit) { checkActive() } }
                }
            } ?: error("无法读取素材")
            val format = identify(temp) ?: error("不支持的素材格式")
            require(mime == null || mime in genericMime || mime in format.mimeTypes) { "素材内容与 MIME 类型不符" }
            val valid = when (kind) {
                UserAssetKind.IMAGE -> format.category == Category.IMAGE
                UserAssetKind.NINE_PATCH -> format == Format.PNG
                UserAssetKind.ANIMATED -> when (format) {
                    Format.GIF, Format.APNG -> true
                    Format.WEBP -> temp.inputStream().use {
                        val header = ByteArray(21)
                        it.read(header) == header.size && header.matchesTag(12, "VP8X") && header[20].toInt() and 2 != 0
                    }
                    else -> false
                }
                UserAssetKind.VIDEO -> format.category == Category.VIDEO
                UserAssetKind.FONT -> format.category == Category.FONT
            }
            require(valid) { "素材类型与所选用途不符" }
            val extension = if (kind == UserAssetKind.NINE_PATCH) "9.png" else format.extension
            return Prepared(temp, extension)
        } catch (failure: Throwable) {
            temp.delete()
            throw failure
        }
    }

    private fun identify(file: File): Format? {
        val header = ByteArray(32)
        val count = file.inputStream().use { DataInputStream(it).read(header) }
        if (count < 4) return null
        return when {
            count >= 8 && header.copyOf(8).contentEquals(pngMagic) ->
                if (isAnimatedPng(file)) Format.APNG else Format.PNG
            header[0] == 0xff.toByte() && header[1] == 0xd8.toByte() && header[2] == 0xff.toByte() -> Format.JPEG
            header.matchesTag(0, "GIF87a") || header.matchesTag(0, "GIF89a") -> Format.GIF
            header.matchesTag(0, "RIFF") && header.matchesTag(8, "WEBP") -> Format.WEBP
            header.matchesTag(4, "ftyp") -> Format.MP4
            header.copyOf(4).contentEquals(webmMagic) && header.matchesTag(0, "webm", count) -> Format.WEBM
            header.matchesTag(0, "OTTO") -> Format.OTF
            header.copyOf(4).contentEquals(byteArrayOf(0, 1, 0, 0)) || header.matchesTag(0, "true") -> Format.TTF
            else -> null
        }
    }

    private fun isAnimatedPng(file: File): Boolean {
        DataInputStream(file.inputStream().buffered()).use { input ->
            input.readLong()
            var left = file.length() - 8
            while (left >= 12) {
                val size = input.readInt()
                val type = input.readInt()
                if (size < 0 || size + 12L > left || type == IDAT || type == IEND) return false
                if (type == ACTL) return size == 8
                if (input.skip(size + 4L) != size + 4L) return false
                left -= size + 12L
            }
        }
        return false
    }

    private fun ByteArray.matchesTag(offset: Int, tag: String): Boolean =
        tag.indices.all { this[offset + it].toInt() == tag[it].code }

    private fun ByteArray.matchesTag(start: Int, tag: String, end: Int): Boolean =
        (start..end - tag.length).any { matchesTag(it, tag) }

    private enum class Category { IMAGE, VIDEO, FONT }

    private enum class Format(val extension: String, val category: Category, vararg val mimeTypes: String) {
        PNG("png", Category.IMAGE, "image/png", "image/x-png"),
        APNG("apng", Category.IMAGE, "image/png", "image/apng"),
        JPEG("jpg", Category.IMAGE, "image/jpeg", "image/jpg"),
        GIF("gif", Category.IMAGE, "image/gif"),
        WEBP("webp", Category.IMAGE, "image/webp"),
        MP4("mp4", Category.VIDEO, "video/mp4", "video/x-m4v"),
        WEBM("webm", Category.VIDEO, "video/webm"),
        TTF("ttf", Category.FONT, "font/ttf", "application/x-font-ttf", "application/font-sfnt"),
        OTF("otf", Category.FONT, "font/otf", "application/x-font-otf", "application/font-sfnt"),
    }

    companion object {
        private val genericMime = setOf("application/octet-stream", "*/*")
        private val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        private val webmMagic = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())
        private const val ACTL = 0x6163544c
        private const val IDAT = 0x49444154
        private const val IEND = 0x49454e44
    }
}
