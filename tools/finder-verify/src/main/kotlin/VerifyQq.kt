package io.github.kazewwk.kmeext.finder

import io.github.kazewwk.kmeext.adapter.qq.QqFinders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.luckypray.dexkit.DexKitBridge
import java.io.File

fun main(args: Array<String>) {
    require(args.size in 2..4) {
        "Usage: verifyQq <desktop DexKit native library> <QQ APK> [snapshot output] [expected snapshot]"
    }
    System.load(File(args[0]).canonicalPath)
    val apk = File(args[1]).canonicalFile
    require(apk.isFile) { "APK not found: $apk" }

    val results = linkedMapOf<String, JsonPrimitive>()
    var requiredFailures = 0
    DexKitBridge.create(apk.path).use { bridge ->
        for ((region, queries) in QqFinders.queries.groupBy { it.region }) {
            println("\n### $region\n\n| key | 命中 | 描述符或失败原因 |\n| --- | --- | --- |")
            for (query in queries) {
                val candidates = query.candidates(bridge).distinct().sorted()
                val detail = when (candidates.size) {
                    0 -> "missing"
                    1 -> candidates.single().also { results[query.key] = JsonPrimitive(it) }
                    else -> "ambiguous: ${candidates.joinToString()}"
                }
                if (candidates.size != 1 && !query.allowFailure) requiredFailures++
                println("| ${query.key} | ${candidates.size} | $detail |")
            }
        }
    }
    val snapshot = JsonObject(results)
    if (args.size >= 3) File(args[2]).apply {
        parentFile?.mkdirs()
        writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), snapshot) + "\n")
    }
    println("\n${results.size}/${QqFinders.queries.size} unique hits, $requiredFailures required failures")
    if (args.size == 4) check(Json.parseToJsonElement(File(args[3]).readText()) == snapshot) { "QQ finder snapshot changed" }
    check(requiredFailures == 0) { "Required QQ finders failed" }
}
