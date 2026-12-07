// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.kmeer

/**
 * Layout constants from HomeMarginTop.m1090, ChatMarginTop constructors, NTHomeBG.m1112,
 * NTHomeCutListView and AbstractC1913.m3953–m3960. Insets supplied by the host stay separate.
 */
internal enum class KmeerDisplayDefaults(
    val module: String,
    val homeHeight: Int?,
    val chatHeight: Int,
    val chatOffset: Int,
    val preferenceSuffix: String?,
    val collapsedList: Boolean = false,
    val defaultHomeMode: Int = 0,
    val defaultChatMode: Int = 0,
    val defaultDrawerMode: Int = 0,
    val bubbleColor: String = "#E6FFEBEB",
    val bubbleText: String = "#FF666666",
    val bubblePressedText: String = "#E6666666",
) {
    USAGI("usagi", null, 0, 70, null, collapsedList = true, defaultDrawerMode = 1),
    HANA("hana", 160, 160, 70, "f", defaultHomeMode = 1, defaultDrawerMode = 1),
    AMAI("amai", 190, 190, 0, "s", defaultHomeMode = 1, defaultDrawerMode = 1),
    OCHA("ocha", null, 0, 60, null, collapsedList = true, bubbleColor = "#EFFFFFFF"),
    SCARLET("scarlet", 60, 0, 53, "fl", defaultHomeMode = 1, bubbleText = "#FFFFFFFF", bubblePressedText = "#FFFFFFFF"),
    BREEZE("breeze", 10, 0, 61, "b", defaultHomeMode = 1,
        bubbleText = "#FF444444", bubblePressedText = "#E6444444"),
    RRINE("rrine", null, 140, 0, "l", collapsedList = true, defaultChatMode = 1,
        bubbleText = "#FF444444", bubblePressedText = "#E6444444");

    companion object {
        // AbstractC1913's input watcher defaults when chat_sp_bg_key is empty.
        val specialKeywords = KmeerValues.keywords(
            "GHS/ghs/Ghs/涩涩/色色/彩蛋/SP/涩图/R18/不可以/羞羞/嘿嘿/开车/18+/诱惑/福利",
        )
        fun forHost(host: String?) = entries.firstOrNull { it.module == KmeerSlots.module(host) } ?: USAGI

        fun scaledHeight(dp: Int, percent: Int): Int = (dp / 100f * percent).toInt()
        fun collapsedHeight(rows: Int): Int = 5 + rows * 80
    }
}
