package io.github.kazewwk.kmeext.theme

/** 宿主应用。[key] 是主题包里使用的标识（`targets`、`apps.<key>`）。 */
enum class HostTarget(val key: String) {
    QQ("qq"),
    WECHAT("wechat");

    companion object {
        fun fromKey(key: String): HostTarget? = entries.firstOrNull { it.key == key }
    }
}
