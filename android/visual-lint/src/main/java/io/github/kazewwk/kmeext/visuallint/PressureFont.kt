package io.github.kazewwk.kmeext.visuallint

import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A test-owned font with three glyphs (.notdef, space and A), and no CJK or emoji cmap. */
private val font by lazy {
    checkNotNull(PressureContent::class.java.getResourceAsStream("/visual-lint/latin-only.ttf")).use { it.readBytes() }
}

fun LoadedTheme.withPressureFont(): LoadedTheme {
    val asset = "assets/visual-lint/latin-only.ttf"
    val tokens = (theme["tokens"] as? JsonObject).orEmpty()
    val sourceWithFont = object : ThemeSource by source {
        override fun list() = (source.list() + asset).distinct().sorted()
        override fun exists(path: String) = path == asset || source.exists(path)
        override fun read(path: String) = if (path == asset) font.copyOf() else source.read(path)
        override fun open(path: String) = if (path == asset) font.inputStream() else source.open(path)
        override fun size(path: String) = if (path == asset) font.size.toLong() else source.size(path)
        override fun close() = Unit // Caller owns the underlying LoadedTheme.
    }
    val fontSpec = JsonObject(mapOf(
        "default" to JsonPrimitive(asset),
        "applyTo" to JsonArray(listOf("title", "list", "chat", "input").map(::JsonPrimitive)),
    ))
    return LoadedTheme(manifest, JsonObject(theme + ("tokens" to JsonObject(tokens + ("font" to fontSpec)))),
        rulesJson, sourceWithFont)
}
