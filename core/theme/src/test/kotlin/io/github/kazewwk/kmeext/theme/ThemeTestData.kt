package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun json(text: String): JsonObject = ThemeJson.parseObject(text.toByteArray(), "test.json")

internal fun manifest(
    id: String = "test.base",
    version: String = "1.0.0",
    parent: String? = null,
    range: String = "*",
    kind: String = if (parent == null) "base" else "sub",
): String {
    val extends = parent?.let { ""","extends":{"id":"$it","version":"$range"}""" }.orEmpty()
    return """{"format":1,"id":"$id","name":{"zh":"测试","en":"Test"},"version":"$version",
        "kind":"$kind","targets":["qq","wechat"]$extends}"""
}

internal fun source(
    manifest: String = manifest(),
    theme: String = "{}",
    rules: String? = null,
    assets: Map<String, ByteArray> = emptyMap(),
): MemoryThemeSource = MemoryThemeSource(buildMap {
    put("manifest.json", manifest.toByteArray())
    put("theme.json", theme.toByteArray())
    rules?.let { put("rules.json", it.toByteArray()) }
    putAll(assets)
})

internal fun theme(
    id: String = "test.base",
    version: String = "1.0.0",
    parent: String? = null,
    range: String = "*",
    kind: String = if (parent == null) "base" else "sub",
    style: String = "{}",
    rules: String? = null,
    assets: Map<String, ByteArray> = emptyMap(),
): LoadedTheme = LoadedTheme.load(source(manifest(id, version, parent, range, kind), style, rules, assets))

internal fun makeZip(vararg files: Pair<String, ByteArray>, stored: Boolean = false): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        for ((name, content) in files) {
            val entry = ZipEntry(name)
            if (stored) {
                entry.method = ZipEntry.STORED
                entry.size = content.size.toLong()
                entry.crc = CRC32().apply { update(content) }.value
            }
            zip.putNextEntry(entry)
            zip.write(content)
            zip.closeEntry()
        }
    }
    return output.toByteArray()
}
