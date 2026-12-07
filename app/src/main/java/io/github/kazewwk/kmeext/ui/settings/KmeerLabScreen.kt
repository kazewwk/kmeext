package io.github.kazewwk.kmeext.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.manager.api.*
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.TextAction
import io.github.kazewwk.kmeext.ui.components.scrollEdgeFade
import io.github.kazewwk.kmeext.ui.library.ManagerPageHeader
import io.github.kazewwk.kmeext.ui.studio.*
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.math.roundToInt

private val scalableModules = setOf(KmeerModule.HANA, KmeerModule.AMAI, KmeerModule.SCARLET, KmeerModule.BREEZE, KmeerModule.RRINE)

@Composable
internal fun KmeerLabScreen(onBack: () -> Unit) {
    val manager = LocalManager.current
    val repository = manager.kmeerLab
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val overrides by repository.settings.collectAsStateWithLifecycle()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val themes by manager.themes.themes.collectAsStateWithLifecycle()
    var themeDefaults by remember { mutableStateOf(KmeerLab()) }
    var dialog by rememberSaveable { mutableStateOf<LabDialog?>(null) }

    LaunchedEffect(scheme) {
        themeDefaults = manager.scheme.preview(HostApp.QQ, dark = false).theme.labDefaults()
    }
    fun report(persisted: Result<KmeerLab>, previous: KmeerLab) {
        scope.launch {
            val next = persisted.getOrElse {
                snackbar.showSnackbar("无法保存实验室设置")
                return@launch
            }
            // The repository delivers host changes with live sync. Request explicit delivery
            // for manager-only changes and when the user edits Lab with live sync off.
            if (next != previous && (!manager.scheme.liveSync.value || next.toHostJson() == previous.toHostJson())) {
                manager.scheme.publishNow().onFailure { snackbar.showSnackbar("设置已保存，方案发布失败") }
            }
        }
    }
    fun update(edit: (KmeerLab) -> KmeerLab) {
        scope.launch {
            val previous = repository.settings.value
            report(repository.update(edit), previous)
        }
    }
    fun reset(item: KmeerLabItem) {
        scope.launch {
            val previous = repository.settings.value
            report(repository.reset(item), previous)
        }
    }

    val current = overrides.withDefaults(themeDefaults)
    val rotation = current.rotation!!
    val sufficient = rotationCandidates(themes, scheme, rotation.scope!!).size >= 3
    val display = current.display!!
    val experimental = current.experimental!!
    val scroll = rememberScrollState()
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("Kmeer 实验室", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().scrollEdgeFade({ scroll.value / edge })
            .verticalScroll(scroll).testTag("kmeer-lab-scroll")
            .padding(horizontal = Space.m).padding(bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            LabNote("这些选项对应 Kmeer 实验室，作用于当前使用的 Kmeer 主题。")
            val blur = current.blur!!
            ControlGroup("背景") {
                LabNote("高斯模糊")
                SwitchRow("首页", blur.home == true, { v -> update { it.copy(blur = (it.blur ?: KmeerLab.Blur()).copy(home = v)) } },
                    overridden = overrides.blur?.home != null, onReset = { reset(KmeerLabItem.BLUR_HOME) })
                LabDivider()
                SwitchRow("聊天", blur.chat == true, { v -> update { it.copy(blur = (it.blur ?: KmeerLab.Blur()).copy(chat = v)) } },
                    overridden = overrides.blur?.chat != null, onReset = { reset(KmeerLabItem.BLUR_CHAT) })
                LabDivider()
                SwitchRow("侧栏", blur.side == true, { v -> update { it.copy(blur = (it.blur ?: KmeerLab.Blur()).copy(side = v)) } },
                    overridden = overrides.blur?.side != null, onReset = { reset(KmeerLabItem.BLUR_SIDE) })
                LabDivider()
                SwitchRow("其他", blur.other == true, { v -> update { it.copy(blur = (it.blur ?: KmeerLab.Blur()).copy(other = v)) } },
                    overridden = overrides.blur?.other != null, onReset = { reset(KmeerLabItem.BLUR_OTHER) })
                LabNote("开启后背景图按 Kmeer 的方式模糊，宿主重启后生效")
            }
            val fade = current.fade!!
            ControlGroup("渐隐") {
                FadeControl("首页顶部", fade.homeTop!!, overrides.fade?.homeTop != null, { reset(KmeerLabItem.FADE_HOME_TOP) }) { v ->
                    update { it.copy(fade = (it.fade ?: KmeerLab.Fade()).copy(homeTop = v)) }
                }
                LabDivider()
                FadeControl("首页底部", fade.homeBottom!!, overrides.fade?.homeBottom != null, { reset(KmeerLabItem.FADE_HOME_BOTTOM) }) { v ->
                    update { it.copy(fade = (it.fade ?: KmeerLab.Fade()).copy(homeBottom = v)) }
                }
                LabDivider()
                FadeControl("聊天顶部", fade.chatTop!!, overrides.fade?.chatTop != null, { reset(KmeerLabItem.FADE_CHAT_TOP) }) { v ->
                    update { it.copy(fade = (it.fade ?: KmeerLab.Fade()).copy(chatTop = v)) }
                }
                LabDivider()
                FadeControl("聊天底部", fade.chatBottom!!, overrides.fade?.chatBottom != null, { reset(KmeerLabItem.FADE_CHAT_BOTTOM) }) { v ->
                    update { it.copy(fade = (it.fade ?: KmeerLab.Fade()).copy(chatBottom = v)) }
                }
                LabNote(OVERRIDE_NOTE)
            }
            val margin = current.bubbleMargin!!
            ControlGroup("气泡边距") {
                MarginStepper("上边距", margin.top!!, overrides.bubbleMargin?.top != null, { reset(KmeerLabItem.BUBBLE_MARGIN_TOP) }) { v ->
                    update { it.copy(bubbleMargin = (it.bubbleMargin ?: KmeerLab.BubbleMargin()).copy(top = v)) }
                }
                LabDivider()
                MarginStepper("下边距", margin.bottom!!, overrides.bubbleMargin?.bottom != null, { reset(KmeerLabItem.BUBBLE_MARGIN_BOTTOM) }) { v ->
                    update { it.copy(bubbleMargin = (it.bubbleMargin ?: KmeerLab.BubbleMargin()).copy(bottom = v)) }
                }
                LabDivider()
                MarginStepper("左边距", margin.left!!, overrides.bubbleMargin?.left != null, { reset(KmeerLabItem.BUBBLE_MARGIN_LEFT) }) { v ->
                    update { it.copy(bubbleMargin = (it.bubbleMargin ?: KmeerLab.BubbleMargin()).copy(left = v)) }
                }
                LabDivider()
                MarginStepper("右边距", margin.right!!, overrides.bubbleMargin?.right != null, { reset(KmeerLabItem.BUBBLE_MARGIN_RIGHT) }) { v ->
                    update { it.copy(bubbleMargin = (it.bubbleMargin ?: KmeerLab.BubbleMargin()).copy(right = v)) }
                }
                LabNote("数值越大，气泡背景向内收得越多")
            }
            if (KmeerModule.forBase(scheme.baseId) in scalableModules) ControlGroup("顶部区域") {
                SegmentedRow("顶部缩放", listOf(0, 50, 100, 150).map { Choice(it, "$it%") }, current.topScale,
                    { v -> update { it.copy(topScale = v) } }, fillWidth = true)
            }
            val fold = current.fold!!
            ControlGroup("首页折叠") {
                SegmentedRow(null, listOf(Choice(3, "樱桃"), Choice(4, "柠檬"), Choice(5, "柚子"), Choice(6, "西瓜")),
                    fold.cutSize, { v -> update { it.copy(fold = (it.fold ?: KmeerLab.Fold()).copy(cutSize = v)) } }, fillWidth = true)
                LabDivider()
                SwitchRow("打开 QQ 时默认折叠", fold.initialFold == true,
                    { v -> update { it.copy(fold = (it.fold ?: KmeerLab.Fold()).copy(initialFold = v)) } })
            }
            val chat = current.chat!!
            ControlGroup("聊天") {
                SwitchRow("隐藏对方头像", chat.hidePeerAvatar == true,
                    { v -> update { it.copy(chat = (it.chat ?: KmeerLab.Chat()).copy(hidePeerAvatar = v)) } })
                LabDivider()
                SwitchRow("隐藏自己头像", chat.hideSelfAvatar == true,
                    { v -> update { it.copy(chat = (it.chat ?: KmeerLab.Chat()).copy(hideSelfAvatar = v)) } })
                LabDivider()
                SwitchRow("长按发送进入语音", chat.longPressSendVoice == true,
                    { v -> update { it.copy(chat = (it.chat ?: KmeerLab.Chat()).copy(longPressSendVoice = v)) } })
                LabDivider()
                LabAction("输入框提示", overrides.chat?.inputHint ?: "跟随主题") { dialog = LabDialog.HINT }
            }
            val egg = current.egg!!
            val keywords = egg.keywords.orEmpty()
            ControlGroup("彩蛋") {
                SwitchRow("启用聊天彩蛋", egg.enabled == true,
                    { v -> update { it.copy(egg = (it.egg ?: KmeerLab.Egg()).copy(enabled = v)) } })
                LabDivider()
                SwitchRow("反转彩蛋", egg.reverse == true,
                    { v -> update { it.copy(egg = (it.egg ?: KmeerLab.Egg()).copy(reverse = v)) } })
                LabDivider()
                KeywordEditor(keywords, overrides.egg?.keywords != null, { reset(KmeerLabItem.EGG_KEYWORDS) }, { word ->
                    update { it.copy(egg = (it.egg ?: KmeerLab.Egg()).copy(keywords = it.egg?.keywords.orInherited(keywords) - word)) }
                }, { dialog = LabDialog.KEYWORD })
                LabNote("主题默认：${themeDefaults.egg?.keywords.orInherited(KmeerLab.DEFAULT_EGG_KEYWORDS).joinToString("、")}")
            }
            ControlGroup("显示") {
                SwitchRow("显示聊天背景", display.chatBackground == true,
                    { v -> update { it.copy(display = (it.display ?: KmeerLab.Display()).copy(chatBackground = v)) } })
                LabDivider()
                SwitchRow("显示相机入口", display.cameraEntry == true,
                    { v -> update { it.copy(display = (it.display ?: KmeerLab.Display()).copy(cameraEntry = v)) } })
            }
            ControlGroup("主题轮换") {
                SwitchRow("自动轮换主题", rotation.enabled == true && sufficient, enabled = sufficient,
                    onChange = { v -> update { it.copy(rotation = (it.rotation ?: KmeerLab.Rotation()).copy(enabled = v)) } })
                if (!sufficient) LabNote("候选范围内至少需要 3 个可用主题")
                LabDivider()
                SegmentedRow("候选范围", listOf(Choice(KmeerLab.Rotation.Scope.MODULE, "当前模块"),
                    Choice(KmeerLab.Rotation.Scope.ALL, "全部主题")), rotation.scope, { v ->
                    val enough = rotationCandidates(themes, scheme, v).size >= 3
                    update { lab -> lab.copy(rotation = (lab.rotation ?: KmeerLab.Rotation()).let {
                        it.copy(scope = v, enabled = if (enough) it.enabled else false)
                    }) }
                }, fillWidth = true)
                LabDivider()
                IntervalSlider(rotation.intervalHours!!, enabled = rotation.enabled == true && sufficient) { v ->
                    update { it.copy(rotation = (it.rotation ?: KmeerLab.Rotation()).copy(intervalHours = v)) }
                }
            }
            ControlGroup("实验") {
                SwitchRow("防撤回（实验）", experimental.antiRevoke == true, onChange = { enabled ->
                    if (enabled) dialog = LabDialog.ANTI_REVOKE
                    else update { it.copy(experimental = (it.experimental ?: KmeerLab.Experimental()).copy(antiRevoke = false)) }
                })
            }
            ControlGroup("维护") {
                LabAction("修复子主题", summary = "重建 Kmeext 的主题索引与缓存，不会删除 QQ 数据") {
                    dialog = LabDialog.REPAIR
                }
            }
        }
    }
    when (dialog) {
        LabDialog.ANTI_REVOKE -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("开启防撤回") },
            text = { Text("会在本机保留对方撤回前的消息内容，可能增加账号风险，关闭后立即清除缓存") },
            confirmButton = { TextButton(onClick = {
                dialog = null
                update { it.copy(experimental = (it.experimental ?: KmeerLab.Experimental()).copy(antiRevoke = true)) }
            }) { Text("开启") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } },
        )
        LabDialog.REPAIR -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("修复子主题") },
            text = { Text("重建 Kmeext 的主题索引与缓存，不会删除 QQ 数据") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    scope.launch {
                        val result = manager.themes.rebuildIndex()
                        snackbar.showSnackbar(if (result.isSuccess) "主题索引与缓存已重建" else "修复子主题失败")
                    }
                }) { Text("修复") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } },
        )
        LabDialog.HINT -> LabTextDialog("输入框提示", overrides.chat?.inputHint.orEmpty(), { dialog = null }) { value ->
            dialog = null
            update { it.copy(chat = (it.chat ?: KmeerLab.Chat()).copy(inputHint = value.ifBlank { null })) }
        }
        LabDialog.KEYWORD -> LabTextDialog("添加关键词", "", { dialog = null }) { value ->
            dialog = null
            if (value.isNotBlank()) update {
                it.copy(egg = (it.egg ?: KmeerLab.Egg()).copy(keywords =
                    (it.egg?.keywords.orInherited(current.egg?.keywords.orEmpty()) + value).distinct()))
            }
        }
        null -> Unit
    }
}

private enum class LabDialog { ANTI_REVOKE, REPAIR, HINT, KEYWORD }

private fun List<String>?.orInherited(fallback: List<String>) = this ?: fallback

@Composable
private fun LabDivider() = Divider(inset = 0.dp)

@Composable
private fun LabNote(text: String) {
    Text(text, Modifier.padding(vertical = Space.xxs), color = Kmeext.colors.textSecondary,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun LabAction(title: String, value: String? = null, summary: String? = null, onClick: () -> Unit) {
    ListRow(title, summary = summary, onClick = onClick, contentPadding = PaddingValues(vertical = Space.xs)) {
        if (value != null) Text(value, Modifier.widthIn(max = 150.dp), maxLines = 2,
            style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
        Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textSecondary)
    }
}

private const val OVERRIDE_NOTE = "带圆点的项已单独调整，点旁边的按钮恢复主题设定"

@Composable
private fun FadeControl(label: String, value: Int, overridden: Boolean, reset: () -> Unit, edit: (Int) -> Unit) {
    val range = 0..300
    var pending by remember(value) { mutableIntStateOf(value.coerceIn(range)) }
    SliderRow(label, value.coerceIn(range).toFloat(), range.first.toFloat()..range.last.toFloat(),
        onChange = { pending = it.roundToInt() }, format = { "${it.roundToInt()} px" },
        overridden = overridden, onReset = reset, onChangeFinished = { edit(pending) })
}

private val intervalSteps = listOf(1, 2, 3, 4, 6, 8, 12, 24, 48, 72)

private fun intervalLabel(hours: Int) = when {
    hours == 24 -> "每天"
    hours > 24 && hours % 24 == 0 -> "每 ${hours / 24} 天"
    else -> "每 $hours 小时"
}

/** Snaps to sensible intervals instead of a 72-position slider. */
@Composable
private fun IntervalSlider(hours: Int, enabled: Boolean, edit: (Int) -> Unit) {
    val index = intervalSteps.indices.minBy { abs(intervalSteps[it] - hours) }
    var pending by remember(index) { mutableIntStateOf(index) }
    SliderRow("间隔", index.toFloat(), 0f..intervalSteps.lastIndex.toFloat(), steps = intervalSteps.size - 2,
        onChange = { pending = it.roundToInt() },
        format = { intervalLabel(intervalSteps[it.roundToInt().coerceIn(intervalSteps.indices)]) },
        onChangeFinished = { edit(intervalSteps[pending.coerceIn(intervalSteps.indices)]) }, enabled = enabled)
}

@Composable
private fun MarginStepper(label: String, value: Int, overridden: Boolean, reset: () -> Unit, edit: (Int) -> Unit) {
    StepperRow(label, value, -5..5, edit, unit = "dp", overridden = overridden, onReset = reset)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeywordEditor(words: List<String>, overridden: Boolean, reset: () -> Unit, remove: (String) -> Unit, add: () -> Unit) {
    val c = Kmeext.colors
    Column(Modifier.fillMaxWidth().padding(vertical = Space.xxs)) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("触发词", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (overridden) TextAction("恢复默认", reset)
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(bottom = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            words.forEach { word ->
                Row(
                    Modifier.height(40.dp).clip(CircleShape).background(c.raised).border(1.dp, c.divider, CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "删除 $word") { remove(word) }
                        .padding(start = Space.s, end = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(word, style = MaterialTheme.typography.labelLarge, color = c.textPrimary, maxLines = 1)
                    Spacer(Modifier.width(Space.xxs))
                    Icon(Icons.Rounded.Close, "删除 $word", tint = c.textTertiary, modifier = Modifier.size(16.dp))
                }
            }
            Row(
                Modifier.height(40.dp).clip(CircleShape).background(c.accentSoft)
                    .clickable(role = Role.Button, onClick = add).padding(start = Space.xs, end = Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, null, tint = c.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.xxs))
                Text("添加", style = MaterialTheme.typography.labelLarge, color = c.accent)
            }
        }
    }
}

@Composable
private fun LabTextDialog(title: String, initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var value by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { OutlinedTextField(value, { value = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { save(value.trim()) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}

private fun JsonObject.labDefaults(): KmeerLab {
    val layout = this["layout"] as? JsonObject
    val main = layout?.get("main") as? JsonObject
    val chatLayout = layout?.get("chat") as? JsonObject
    val chat = (this["surfaces"] as? JsonObject)?.get("chat") as? JsonObject
    val components = this["components"] as? JsonObject
    val bubble = components?.get("bubble") as? JsonObject
    val selfBubble = bubble?.get("self") as? JsonObject
    val margins = selfBubble?.get("drawableInset") as? JsonArray
    val specials = chat?.get("special") as? JsonArray
    val words = specials?.flatMap {
        ((it as? JsonObject)?.get("keywords") as? JsonArray).orEmpty().mapNotNull { word ->
            (word as? JsonPrimitive)?.contentOrNull
        }
    }?.distinct()
    fun JsonObject?.int(name: String) = (this?.get(name) as? JsonPrimitive)?.intOrNull
    fun JsonObject?.flag(name: String) = (this?.get(name) as? JsonPrimitive)?.booleanOrNull
    fun margin(index: Int) = (margins?.getOrNull(index) as? JsonPrimitive)?.intOrNull
    return KmeerLab(
        bubbleMargin = KmeerLab.BubbleMargin(margin(1), margin(3), margin(0), margin(2)),
        fold = KmeerLab.Fold(initialFold = main.flag("foldedByDefault")),
        chat = KmeerLab.Chat(hidePeerAvatar = chatLayout.flag("peerAvatarVisible")?.not(),
            hideSelfAvatar = chatLayout.flag("selfAvatarVisible")?.not()),
        fade = KmeerLab.Fade(main.int("listTopFade"), main.int("listBottomFade"),
            chatLayout.int("listTopFade"), chatLayout.int("listBottomFade")),
        egg = KmeerLab.Egg(keywords = words),
    ).normalized()
}
