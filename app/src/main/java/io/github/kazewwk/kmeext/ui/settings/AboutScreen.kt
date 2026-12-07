package io.github.kazewwk.kmeext.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import io.github.kazewwk.kmeext.manager.data.KmeextReleases
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.library.ManagerPageHeader
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.launch

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().ifBlank { "0.1.0" }
    }
    val icon = remember(context) { context.packageManager.getApplicationIcon(context.applicationInfo).toBitmap(192, 192).asImageBitmap() }
    val project = KmeextReleases.projectUrl
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<KmeextReleases.Status.Available?>(null) }
    fun open(url: String) {
        runCatching { uriHandler.openUri(url) }.onFailure { status = "无法打开链接" }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("帮助与关于", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.s), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Image(icon, null, Modifier.size(64.dp))
                Text("Kmeext", style = MaterialTheme.typography.headlineSmall)
                Text("版本 $version", color = Kmeext.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                KmeextButton("检查更新", enabled = !busy, onClick = {
                    busy = true
                    status = "正在检查更新"
                    release = null
                    scope.launch {
                        try {
                            status = KmeextReleases.latest(version).fold({ result ->
                                when (result) {
                                    KmeextReleases.Status.Current -> "已是最新版本"
                                    KmeextReleases.Status.NoRelease -> "暂无已发布版本"
                                    is KmeextReleases.Status.Available -> {
                                        release = result
                                        "发现新版本 ${result.tag}"
                                    }
                                }
                            }, { "检查更新失败，请稍后重试" })
                        } finally {
                            busy = false
                        }
                    }
                })
                status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary) }
                release?.let { TextButton(onClick = { open(it.url) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("查看发布页") } }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("致谢 Kmeer", style = MaterialTheme.typography.titleMedium)
                Text("作者：Kmeer", Modifier.padding(top = Space.xxs), style = MaterialTheme.typography.bodyMedium)
                Text("经原作者许可，Kmeext 移植部分 Kmeer 代码并分发指定素材。",
                    Modifier.padding(vertical = Space.xs), style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
                TextButton(onClick = { open("https://space.bilibili.com/563149821") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("作者主页")
                }
            }
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                AboutLink("项目主页", "GitHub") { open(project) }
                Divider()
                AboutLink("第三方许可") { open("$project/blob/main/NOTICE.md") }
                Divider()
                AboutLink("问题反馈", "GitHub Issues") { open("$project/issues") }
            }
        }
    }
}

@Composable
private fun AboutLink(title: String, summary: String? = null, onClick: () -> Unit) {
    ListRow(title, summary = summary, onClick = onClick) {
        androidx.compose.material3.Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textSecondary)
    }
}
