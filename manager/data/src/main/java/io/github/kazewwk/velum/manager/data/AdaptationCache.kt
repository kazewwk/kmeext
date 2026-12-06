package io.github.kazewwk.velum.manager.data

import android.content.pm.ApplicationInfo
import io.github.kazewwk.velum.manager.api.HostApp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.luckypray.dexkit.DexKitBridge
import java.io.File

/** An adapter supplies one ordered finder set for each host. */
interface FinderCatalog {
    fun forHost(app: HostApp): FinderSet

    data class FinderSet(
        val version: Int,
        val finders: List<Finder>,
        val apkFingerprint: (ApplicationInfo, List<File>) -> String = { _, _ -> "" },
    )
    data class Finder(
        val key: String,
        val title: String,
        /** Return candidate descriptors for this APK. Repeated descriptors are deduplicated across APKs. */
        val candidates: (DexKitBridge) -> List<String>,
    )

    companion object {
        val Empty: FinderCatalog = object : FinderCatalog {
            override fun forHost(app: HostApp) = FinderSet(0, emptyList())
        }
    }
}

internal class AdaptationCache private constructor(val app: HostApp, val versionCode: Long, val json: JsonObject) {
    companion object {
        private const val OBJECT = "L[^./;\\[\\s]+(?:/[^./;\\[\\s]+)*;"
        private const val TYPE = "(?:\\[)*(?:[ZBSCIJFD]|$OBJECT)"
        private const val MEMBER = "[^\\s();:]+"
        private val descriptor = Regex("$OBJECT(?:->(?:$MEMBER:$TYPE|$MEMBER\\((?:$TYPE)*\\)(?:V|$TYPE)))?")
        fun parse(json: JsonObject): AdaptationCache {
            require(json.number("schema") == 1L) { "适配修正文件的 schema 必须为 1" }
            val app = HostApp.entries.firstOrNull { it.packageName == json.text("pkg") }
                ?: error("适配修正文件仅支持 QQ 或微信")
            val versionCode = nonNegative(json, "versionCode")
            nonNegative(json, "apkSize")
            nonNegative(json, "apkMtime")
            nonNegative(json, "finderSetVersion")
            require(json.text("patchFingerprint") != null) { "缺少 patchFingerprint 字符串" }
            require(!json.text("velumVersion").isNullOrBlank()) { "缺少 velumVersion" }
            val results = json.objectAt("results") ?: error("results 应为对象")
            val failures = json.objectAt("failures") ?: error("failures 应为对象")
            require(results.keys.intersect(failures.keys).isEmpty()) { "同一 finder 不能同时成功和失败" }
            require(results.keys.all { it.isNotBlank() && results.text(it)?.matches(descriptor) == true }) {
                "results 含无效的 Dex 描述符"
            }
            require(failures.keys.all { it.isNotBlank() && failures.text(it) in setOf("missing", "ambiguous") }) {
                "failures 只接受 missing 或 ambiguous"
            }
            return AdaptationCache(app, versionCode, json)
        }

        private fun nonNegative(json: JsonObject, key: String) =
            json.number(key)?.takeIf { it >= 0 } ?: error("$key 应为非负整数")

        fun create(
            app: HostApp, versionCode: Long, apkSize: Long, apkMtime: Long, finderSetVersion: Int,
            velumVersion: String, results: Map<String, String>, failures: Map<String, String>, patchFingerprint: String = "",
        ): AdaptationCache = parse(buildJsonObject {
            put("schema", 1)
            put("pkg", app.packageName)
            put("versionCode", versionCode)
            put("apkSize", apkSize)
            put("apkMtime", apkMtime)
            put("patchFingerprint", patchFingerprint)
            put("finderSetVersion", finderSetVersion)
            put("velumVersion", velumVersion)
            put("results", buildJsonObject { results.forEach { (key, value) -> put(key, value) } })
            put("failures", buildJsonObject { failures.forEach { (key, value) -> put(key, value) } })
        })
    }
}
