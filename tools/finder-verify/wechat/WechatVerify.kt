package io.github.kazewwk.kmeext.tools

import io.github.kazewwk.kmeext.adapter.wechat.WechatFinders
import io.github.kazewwk.kmeext.engine.FinderRunner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.security.MessageDigest

fun main(args: Array<String>) {
    require(args.size == 1 || args.size == 3 && args[1] in setOf("--check", "--write")) {
        "Usage: <wechat.apk> [--check|--write <snapshot.json>]"
    }
    val apk = File(args[0])
    require(apk.isFile) { "APK not found: $apk" }
    val digest = MessageDigest.getInstance("SHA-256")
    apk.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    println("SHA-256 ${digest.digest().toHexString()}")

    System.loadLibrary("dexkit")
    val specs = WechatFinders.specs
    val candidates = linkedMapOf<String, List<String>>()
    val report = DexKitBridge.create(apk.absolutePath).use { bridge ->
        FinderRunner.collect(specs) { spec ->
            spec.query(bridge).distinct().sorted().also { candidates[spec.key] = it }
        }
    }
    println("key | result | descriptor or reason")
    for (spec in specs) {
        val descriptors = candidates.getValue(spec.key)
        val result = report.failures[spec.key]?.wire ?: "hit"
        println("${spec.key} | $result | ${descriptors.joinToString().ifEmpty { "no candidates" }}")
    }
    println("${report.results.size}/${specs.size} uniquely matched")
    val snapshot = JsonObject(report.results.toSortedMap().mapValues { JsonPrimitive(it.value) })
    if (args.size == 3) {
        val file = File(args[2])
        if (args[1] == "--write") {
            file.parentFile?.mkdirs()
            file.writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), snapshot) + "\n")
        } else {
            val expected = Json.parseToJsonElement(file.readText())
            check(expected == snapshot) { "Finder snapshot differs: $file" }
        }
    }
    val requiredFailures = specs.filter { !it.allowFailure && it.key in report.failures }
    check(requiredFailures.isEmpty()) { "Required finders failed: ${requiredFailures.joinToString { it.key }}" }
}
