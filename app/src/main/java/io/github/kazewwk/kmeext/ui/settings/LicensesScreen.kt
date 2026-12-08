package io.github.kazewwk.kmeext.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.scrollEdgeFade
import io.github.kazewwk.kmeext.ui.library.ManagerPageHeader
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One bundled notice file under `assets/licenses`. */
internal data class BundledLicense(val file: String, val title: String, val summary: String?)

/**
 * Lists the license and notice files shipped in the APK and opens each one in place, so the
 * notices travel with the binary instead of depending on a network link. When the APK carries
 * no notice files, only the project links are shown.
 */
@Composable
internal fun LicensesScreen(projectUrl: String, onOpenUrl: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val licenses by produceState<List<BundledLicense>?>(null, context) {
        value = withContext(Dispatchers.IO) { bundledLicenses(context) }
    }
    val current = open?.let { name -> licenses?.firstOrNull { it.file == name } }
    if (current != null) {
        BackHandler { open = null }
        LicenseText(context, current) { open = null }
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("第三方许可", onBack)
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).scrollEdgeFade({
                if (list.firstVisibleItemIndex > 0) 1f else list.firstVisibleItemScrollOffset / 48f
            }),
            state = list,
            contentPadding = PaddingValues(Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item {
                GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    LicenseLink("Kmeext", "GPL-3.0") { onOpenUrl("$projectUrl/blob/main/LICENSE") }
                    Divider()
                    LicenseLink("Kmeer 代码与素材", "经原作者许可收录") { onOpenUrl("$projectUrl/blob/main/NOTICE.md") }
                }
            }
            val bundled = licenses.orEmpty()
            if (bundled.isNotEmpty()) item {
                Text(
                    "随应用分发的组件",
                    Modifier.padding(start = Space.xs, top = Space.xs),
                    style = MaterialTheme.typography.labelLarge,
                    color = Kmeext.colors.textSecondary,
                )
            }
            if (bundled.isNotEmpty()) item {
                GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    bundled.forEachIndexed { index, license ->
                        if (index > 0) Divider()
                        ListRow(license.title, summary = license.summary, onClick = { open = license.file }) {
                            Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseLink(title: String, summary: String, onClick: () -> Unit) {
    ListRow(title, summary = summary, onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = Kmeext.colors.textSecondary)
    }
}

/** The notice body as selectable paragraphs; Markdown headings and emphasis are reduced to plain type. */
@Composable
private fun LicenseText(context: Context, license: BundledLicense, onBack: () -> Unit) {
    val paragraphs by produceState<List<String>?>(null, license.file) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("$LICENSE_DIR/${license.file}").bufferedReader().use { it.readText() } }
                .getOrNull()?.let(::paragraphsOf)
        }
    }
    val markdown = license.file.endsWith(".md", ignoreCase = true)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader(license.title, onBack)
        val list = rememberLazyListState()
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize().scrollEdgeFade({
                    if (list.firstVisibleItemIndex > 0) 1f else list.firstVisibleItemScrollOffset / 48f
                }),
                state = list,
                contentPadding = PaddingValues(horizontal = Space.m + Space.xs, vertical = Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                when (val body = paragraphs) {
                    null -> item {
                        Text("正在读取…", style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary)
                    }
                    else -> items(body) { paragraph ->
                        val heading = markdown && paragraph.startsWith("#")
                        Text(
                            if (markdown) plainMarkdown(paragraph) else paragraph,
                            style = when {
                                heading -> MaterialTheme.typography.titleMedium
                                markdown -> MaterialTheme.typography.bodyMedium
                                else -> MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
                            },
                            fontWeight = if (heading) FontWeight.SemiBold else null,
                            color = if (heading) Kmeext.colors.textPrimary else Kmeext.colors.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

private const val LICENSE_DIR = "licenses"

internal fun bundledLicenses(context: Context): List<BundledLicense> {
    val files = runCatching { context.assets.list(LICENSE_DIR) }.getOrNull().orEmpty()
        .filter { it.endsWith(".txt", true) || it.endsWith(".md", true) }
    return files.map { file ->
        val head = runCatching {
            context.assets.open("$LICENSE_DIR/$file").bufferedReader().use { reader -> reader.readLines().take(12) }
        }.getOrDefault(emptyList())
        describeLicense(file, head)
    }.sortedWith(compareBy({ !it.file.endsWith(".md", true) }, { it.title.lowercase() }))
}

/** Names a notice file from its filename and first lines without hard-coding component versions. */
internal fun describeLicense(file: String, head: List<String>): BundledLicense {
    val stem = file.substringBeforeLast('.')
    val text = head.joinToString("\n")
    val title = when {
        file.endsWith(".md", true) -> head.firstOrNull { it.startsWith("#") }?.trimStart('#', ' ')?.takeIf { it.isNotBlank() } ?: "许可说明"
        stem.startsWith("realm-java", true) -> "Realm Java"
        stem.startsWith("realm-core", true) -> "Realm Core"
        stem.startsWith("openssl", true) -> "OpenSSL"
        else -> stem.replace('-', ' ').replace('_', ' ')
    }
    val summary = when {
        file.equals("NOTICE.md", ignoreCase = true) -> "收录说明"
        file.endsWith(".md", true) -> "说明"
        stem.contains("NOTICE", true) -> "第三方声明"
        text.contains("Apache License", true) -> "Apache-2.0"
        text.contains("MIT License", true) -> "MIT"
        text.contains("BSD", false) -> "BSD"
        else -> null
    }
    return BundledLicense(file, title, summary)
}

/** Splits on blank lines and keeps each paragraph's own line breaks, which license texts rely on. */
internal fun paragraphsOf(text: String): List<String> =
    text.replace("\r\n", "\n").split(Regex("\n\\s*\n")).map { it.trimEnd() }.filter { it.isNotBlank() }

/** Drops heading marks, emphasis and link targets so Markdown notices read as plain prose. */
internal fun plainMarkdown(paragraph: String): String =
    paragraph.lines().joinToString("\n") { line ->
        line.trimStart('#', ' ').let { if (line.startsWith("#")) it else line }
            .replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1（$2）")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("^- "), "• ")
    }
