package io.github.kazewwk.kmeext.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.manager.data.KmeextReleases
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.library.ManagerPageHeader
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().ifBlank { "0.1.0" }
    }
    val project = KmeextReleases.projectUrl
    var busy by remember { mutableStateOf(false) }
    var retryAt by remember { mutableLongStateOf(KmeextReleases.retryAtMillis) }
    var checkedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    fun rateMessage(at: Long) = "请求过于频繁，请在 ${releaseTime.format(Instant.ofEpochMilli(at))} 后再试"
    var status by remember { mutableStateOf(if (retryAt > checkedAt) rateMessage(retryAt) else null) }
    LaunchedEffect(retryAt) {
        val remaining = retryAt - System.currentTimeMillis()
        if (remaining > 0) delay(remaining)
        checkedAt = System.currentTimeMillis()
    }
    var release by remember { mutableStateOf<KmeextReleases.Status.Available?>(null) }
    fun open(url: String) {
        runCatching { uriHandler.openUri(url) }.onFailure { status = "无法打开链接" }
    }
    var licenses by rememberSaveable { mutableStateOf(false) }
    if (licenses) {
        BackHandler { licenses = false }
        LicensesScreen(project, onOpenUrl = { open(it) }, onBack = { licenses = false })
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("帮助与关于", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.s), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                AppMark(72.dp)
                Spacer(Modifier.height(Space.xs))
                Text("Kmeext", style = MaterialTheme.typography.headlineSmall)
                Text("版本 $version · 兼容 Kmeer 主题", color = Kmeext.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Space.xs))
                KmeextButton("检查更新", style = ButtonStyle.Tonal, icon = Icons.Rounded.Update, loading = busy, enabled = checkedAt >= retryAt, onClick = {
                    busy = true
                    status = "正在检查更新"
                    release = null
                    scope.launch {
                        try {
                            status = when (val result = KmeextReleases.latest(version)) {
                                KmeextReleases.Status.Current -> "已是最新版本"
                                KmeextReleases.Status.NoRelease -> "暂无已发布版本"
                                KmeextReleases.Status.AddressUnavailable -> "发布地址暂不可用"
                                KmeextReleases.Status.NetworkUnavailable -> "网络不可用，请稍后再试"
                                KmeextReleases.Status.InvalidResponse -> "无法读取发布信息"
                                is KmeextReleases.Status.RateLimited -> {
                                    retryAt = result.retryAtMillis
                                    rateMessage(retryAt)
                                }
                                is KmeextReleases.Status.Available -> {
                                    release = result
                                    "发现新版本 ${result.tag}"
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                })
                status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary) }
                release?.let { TextButton(onClick = { open(it.url) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("查看发布页") } }
            }
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                Column(Modifier.padding(start = Space.m, end = Space.m, top = Space.m, bottom = Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                    Text("致谢 Kmeer", style = MaterialTheme.typography.titleMedium)
                    Text("经原作者 Kmeer 许可，Kmeext 移植部分 Kmeer 代码并分发指定素材。",
                        style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
                }
                Divider()
                AboutLink("作者主页", "Kmeer") { open(KMEER_AUTHOR_URL) }
            }
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                AboutLink("项目主页", "GitHub") { open(project) }
                Divider()
                AboutLink("第三方许可", "GPL-3.0 · 随应用分发的组件") { licenses = true }
                Divider()
                AboutLink("问题反馈", "GitHub Issues") { open("$project/issues") }
            }
        }
    }
}

/** Kmeer's own homepage link, as published by the author. */
private val releaseTime = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

private const val KMEER_AUTHOR_URL = "https://space.bilibili.com/563149821"

/**
 * The launcher icon drawn from its adaptive layers. The layers are 108dp with a 72dp visible
 * window, so they render at 1.5x and are clipped, matching what the launcher shows.
 */
@Composable
private fun AppMark(size: Dp) {
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        Modifier.size(size).shadow(10.dp, shape, ambientColor = Kmeext.colors.accent, spotColor = Kmeext.colors.accent).clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(size * 1.5f))
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}

@Composable
private fun AboutLink(title: String, summary: String? = null, onClick: () -> Unit) {
    ListRow(title, summary = summary, onClick = onClick) {
        androidx.compose.material3.Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textSecondary)
    }
}
