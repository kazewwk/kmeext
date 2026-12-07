package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.ColorMapSpec
import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object WechatColors {
    const val BRAND_GREEN = 0x07C160
    const val BRAND_TOKEN = "#07C160"

    val spec: ColorMapSpec by lazy {
        val json = checkNotNull(WechatColors::class.java.getResourceAsStream("/kmeext-wechat-colors.json"))
            .bufferedReader().use { it.readText() }
        ColorMapSpec(
            resources = ThemeJson.parse(json, "kmeext-wechat-colors.json").jsonObject.mapValues { it.value.jsonPrimitive.content },
            tokens = mapOf(BRAND_TOKEN to "primary"),
        )
    }
}
