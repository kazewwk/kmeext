package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeIssue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal fun File.ensureDirectory(): File = apply {
    check(mkdirs() || isDirectory) { "无法创建目录 $name" }
}

internal fun File.replaceWith(file: File) {
    Files.move(file.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}

internal fun File.writeAtomically(write: (FileOutputStream) -> Unit) {
    val temp = File.createTempFile(".kmeext-", ".tmp", parentFile!!.ensureDirectory())
    try {
        FileOutputStream(temp).use {
            write(it)
            it.fd.sync()
        }
        replaceWith(temp)
    } finally {
        temp.delete()
    }
}

internal fun File.writeJson(json: JsonObject) = writeAtomically { it.write(json.toString().toByteArray()) }

internal fun File.readJson(): JsonObject? =
    if (isFile) Json.parseToJsonElement(readText()) as JsonObject else null

internal fun Context.readUri(uri: Uri): InputStream =
    contentResolver.openInputStream(uri) ?: error("无法打开所选文件")

internal fun Context.writeUri(uri: Uri, from: File) {
    val output = contentResolver.openOutputStream(uri, "wt") ?: error("无法写入所选位置")
    output.use { to -> from.inputStream().use { it.copyTo(to) } }
}

internal fun InputStream.copyBounded(
    output: OutputStream,
    limit: Long,
    onBytes: (Long) -> Unit = {},
): Long {
    var total = 0L
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return total
        total += count
        require(total <= limit) { "文件超过大小上限（${limit / (1024 * 1024)} MiB）" }
        output.write(buffer, 0, count)
        onBytes(total)
    }
}

internal fun InputStream.sameBytes(other: InputStream, checkpoint: () -> Unit = {}): Boolean {
    val left = ByteArray(64 * 1024)
    val right = ByteArray(left.size)
    while (true) {
        fun fill(input: InputStream, buffer: ByteArray): Int {
            var size = 0
            while (size < buffer.size) {
                val count = input.read(buffer, size, buffer.size - size)
                if (count < 0) break
                size += count
            }
            return size
        }
        checkpoint()
        val size = fill(this, left)
        if (size != fill(other, right) || !left.contentEquals(right)) return false
        if (size < left.size) return true
    }
}

internal inline fun <T> resultOf(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal suspend inline fun <T> ioResult(
    dispatcher: CoroutineDispatcher = Dispatchers.IO, crossinline block: () -> T,
): Result<T> = withContext(dispatcher) { resultOf { block() } }

internal fun JsonObject.text(key: String) =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.number(key: String) =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
internal fun JsonObject.flag(key: String) =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

internal fun ThemeIssue.toValidationIssue() =
    ValidationIssue(if (isError) ValidationIssue.Severity.ERROR else ValidationIssue.Severity.WARNING, location, message)

internal fun HostApp.target(): HostTarget = HostTarget.valueOf(name)
internal fun HostTarget.host(): HostApp = HostApp.valueOf(name)
internal fun jsonStrings(values: Iterable<String>) = kotlinx.serialization.json.JsonArray(values.map(::JsonPrimitive))
internal fun JsonObject.strings(key: String): List<String> =
    (get(key) as? kotlinx.serialization.json.JsonArray).orEmpty().map { (it as JsonPrimitive).content }

internal fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun JsonObject.objectAt(key: String) = get(key) as? JsonObject
internal val emptyJson = JsonObject(emptyMap<String, JsonElement>())
