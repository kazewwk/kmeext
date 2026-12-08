package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.nio.file.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    try {
        val result = when (args.firstOrNull()) {
            "convert" -> {
                require(args.size == 3 || (args.size == 5 && args[3] == "--base-dir")) { USAGE }
                val input = Path.of(args[1])
                val output = Path.of(args[2])
                val base = args.getOrNull(4)?.let(Path::of)
                val converter = KmeerConverter()
                if (input.fileName.toString().endsWith(".zip", ignoreCase = true)) {
                    JsonObject(converter.convertArchive(input, output, base).mapValues { it.value.toJson() })
                } else converter.convert(input, output, base).toJson()
            }
            "library" -> {
                require(args.size == 3) { USAGE }
                val reports = KmeerLibraryImporter().import(Path.of(args[1]), Path.of(args[2]))
                JsonObject(reports.mapValues { it.value.toJson() })
            }
            "inspect" -> {
                require(args.size == 2) { USAGE }
                val path = Path.of(args[1])
                when {
                    path.fileName.toString().endsWith(".zip", ignoreCase = true) ->
                        JsonObject(KmeerLibraryImporter().read(path).mapValues { describe(it.value) })
                    path.fileName.toString().endsWith(".realm", ignoreCase = true) ->
                        describe(KmeerTheme.readRealm(MiniRealmReader(path.readKmeerInput())))
                    else -> withKmeerStaging { describe(KmeerTheme.read(path, it)) }
                }
            }
            else -> throw KmeerFormatException(USAGE)
        }
        print(ThemeJson.format(result))
    } catch (e: Exception) {
        if (e !is IllegalArgumentException && e !is IOException &&
            e !is io.github.kazewwk.kmeext.theme.ThemeFormatException) throw e
        System.err.println(e.message)
        exitProcess(2)
    }
}

private fun describe(theme: KmeerTheme) = buildJsonObject {
    put("name", theme.info.name)
    theme.info.author?.let { put("author", it) }
    theme.info.hostModule?.let { put("hostModule", it) }
    theme.info.description?.let { put("description", it) }
    put("hostOverrides", JsonObject(theme.info.hostOverrides.mapValues { JsonPrimitive(it.value) }))
    put("schemaVersion", theme.schemaVersion)
    put("resourceCount", theme.resources.size)
    put("settingCount", theme.settings.size)
    put("videoCount", theme.resources.values.count { it.assets.values.any { asset -> asset.media()?.video == true } })
    put("resources", JsonObject(theme.resources.toSortedMap().mapValues { (_, resource) ->
        JsonObject(resource.sizes.mapKeys { it.key.field }.mapValues { JsonPrimitive(it.value) })
    }))
    put("settingIds", JsonArray(theme.settings.keys.sorted().map(::JsonPrimitive)))
}

private const val USAGE = """
Usage:
  convert <in.cmo.png|theme.zip> <out-directory|out.kxtheme> [--base-dir <compatible-base-directory>]
  library <adaptation.zip> <out-directory>
  inspect <in.cmo.png|adaptation.zip|decrypted.realm>
"""
