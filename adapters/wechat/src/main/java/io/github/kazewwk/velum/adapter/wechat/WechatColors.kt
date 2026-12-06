package io.github.kazewwk.velum.adapter.wechat

import io.github.kazewwk.velum.engine.ColorMapSpec
import io.github.kazewwk.velum.theme.ThemeJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object WechatColors {
    const val BRAND_GREEN = 0x07C160
    const val BRAND_TOKEN = "#07C160"

    val spec: ColorMapSpec by lazy {
        val json = checkNotNull(WechatColors::class.java.getResourceAsStream("/velum-wechat-colors.json"))
            .bufferedReader().use { it.readText() }
        ColorMapSpec(
            resources = ThemeJson.parse(json, "velum-wechat-colors.json").jsonObject.mapValues { it.value.jsonPrimitive.content },
            tokens = mapOf(BRAND_TOKEN to "primary"),
        )
    }
}
