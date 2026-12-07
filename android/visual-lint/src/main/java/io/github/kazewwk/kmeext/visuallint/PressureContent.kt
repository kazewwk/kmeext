package io.github.kazewwk.kmeext.visuallint

object PressureContent {
    const val nickname = "周末计划讨论组｜Weekend planning 🎨📚【全角标点】ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val shortName = "雨"
    const val emoji = "😀🎈🎉🌈🚀"
    const val system = "系统消息：已加入群聊"
    const val quote = "引用 · Mira：上一条消息已更新"
    const val file = "设计草稿与会议纪要 Layout-notes-20261208.pdf"
    const val mention = "@雨 请查收"
    const val unread = "99+"
    const val pinned = "置顶"
    const val muted = "免打扰"
    val longMessage = (1..22).joinToString("\n") { "第 ${it} 行　20261208 ProjectStatus and documentation" }
}
