package io.github.kazewwk.kmeext.adapter.wechat

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import com.tencent.mm.ui.widget.MMNeat7extView
import io.github.kazewwk.kmeext.render.RenderThreads
import io.github.kazewwk.kmeext.visuallint.Bubble
import io.github.kazewwk.kmeext.visuallint.Column
import io.github.kazewwk.kmeext.visuallint.Control
import io.github.kazewwk.kmeext.visuallint.DECORATION_TAG
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.SceneKey
import io.github.kazewwk.kmeext.visuallint.Seam
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.VisualScene
import io.github.kazewwk.kmeext.visuallint.screenshot
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

internal fun WechatScreenshotTest.w5Matrix(name: String, id: String, directory: Path, local: Boolean) {
    fun allowed(variable: String, value: String): Boolean {
        val filter = System.getenv(variable).orEmpty().split(',').filter(String::isNotBlank)
        return filter.isEmpty() || value in filter
    }
    if (!allowed("KMEEXT_W5_THEMES", name)) return
    val stage = checkNotNull(System.getenv("KMEEXT_W5_STAGE"))
    require(stage in setOf("before", "after", "probe"))
    val report = VisualReport(project.toFile(), local, project.resolve(".collab/visual-lint/wx-w5/$stage").toFile())
    val output = Files.createDirectories(project.resolve(".collab/shots/wx/all/$stage"))
    val theme = bundle(id, "w5-$name", directory, pressure = true)
    val pages = (WechatRules.tabPages + listOf("chat", "pull-start", "pull-half", "pull-open"))
        .filter { allowed("KMEEXT_W5_PAGES", it) }
    try {
        for (page in pages) {
            val baseline = mutableMapOf<String, Frame>()
            for (dark in listOf(false, true)) {
                val isPull = page.startsWith("pull-")
                scene(if (isPull) "main" else page, dark, geometryChat = true, audit = true) { scene, window, decor ->
                    val panel = if (isPull) scene.PullDown() else null
                    if (panel != null) {
                        val height = when (page) { "pull-start" -> 72; "pull-half" -> 320; else -> 760 }
                        drag(scene, height)
                        frame(decor)
                    }
                    val native = VisualLint.controlGeometry(scene.qaScene(decor, panel))
                    window.publish(theme)
                    fun settle() {
                        frame(decor)
                        repeat(2) {
                            RenderThreads.io.submit {}.get(90, TimeUnit.SECONDS)
                            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
                            frame(decor)
                        }
                    }
                    settle()
                    val face = window.pressureTypeface()
                    scene.root.tree().filterIsInstance<TextView>().forEach { it.setTypeface(face, it.typeface?.style ?: 0) }
                    scene.messageLabels.forEach { it.setPressureTypeface(face) }
                    settle()
                    fun capture(state: String) {
                        val key = SceneKey("wechat", page, name, dark, state)
                        val bitmap = screenshot(decor)
                        val checked = try {
                            WechatScreenshotPng.write(bitmap, output.resolve("${key.name}.png"))
                            VisualLint(scene.qaScene(decor, panel), bitmap, native).inspect()
                        } finally {
                            bitmap.recycle()
                        }
                        val light = if (dark) baseline.remove(state) else null
                        if (!dark) baseline[state] = checked
                        report.write(key, checked, if (light == null) emptyList() else VisualLint.compareModes(light, checked))
                        println("W5 $stage ${key.name} ${checked.findings.size} findings")
                    }
                    capture("first")
                    if (page == "chat") {
                        val viewport = requireNotNull(scene.auditViewport)
                        viewport.scrollTo(0, scene.dp(335))
                        settle()
                        capture("long")
                    }
                }
            }
        }
    } finally {
        report.updateSummary()
    }
}

private fun Wechat3220Scene.qaScene(decor: View, panel: Wechat3220Scene.PullDown?): VisualScene {
    decor.tree().filter { it.javaClass.simpleName in setOf("DecorationLayerView", "ParticleLayerView", "TouchEffectLayer") }
        .forEach { it.setTag(DECORATION_TAG, true) }
    val controls = buildList {
        if (panel == null) title.tree().filterIsInstance<ImageView>().forEach { add(Control(it, "title-${it.contentDescription}", it)) }
        if (page != "chat") WechatViews { null }.tabItems(tabs).forEach { add(Control(it.container, "tab-${it.index}", it.icon)) }
        auditFooter?.let { footer ->
            footer.tree().filterIsInstance<EditText>().forEach { add(Control(it, "editor")) }
            footer.tree().filterIsInstance<ImageView>().forEach { add(Control(it, "footer-${it.contentDescription}", it)) }
        }
        if (panel != null) {
            add(Control(panel.back, "panel-back", panel.back))
            panel.appIcons.forEachIndexed { index, icon -> add(Control(icon, "app-$index", icon)) }
        }
    }
    val columns = buildList {
        for (row in conversationRows) {
            for ((index, role) in listOf("avatar", "title", "preview", "time").withIndex()) {
                add(Column("conversations", role, row.getChildAt(index), right = role == "time"))
            }
        }
        for (row in menuRows) {
            add(Column(page, "icon", row.getChildAt(0)))
            add(Column(page, "title", row.getChildAt(1)))
            add(Column(page, "disclosure", row.getChildAt(2), right = true))
        }
    }
    val bubbles = messages.mapNotNull { (row, self) ->
        val view = (row.tag as? Wechat3220Scene.BubbleHolder)?.getMainContainerView() ?: return@mapNotNull null
        val separateSkin = view.tree().firstOrNull { it !== view && it.background is io.github.kazewwk.kmeext.render.KmeerBubbleDrawable }
        val skin = separateSkin ?: view
        Bubble(row, skin, skin.tree().filter { it is TextView || it is MMNeat7extView || it is ImageView }.toList(), self,
            view.contentDescription?.toString() ?: "text")
    }
    val viewport = auditViewport
    val footer = auditFooter ?: tabs.takeIf { page != "chat" }
    val seams = buildList {
        val top = panel?.container ?: viewport
        if (top != null && page != "profile") add(Seam(title, top))
        if (panel != null && viewport != null) add(Seam(panel.container, viewport))
        if (viewport != null && footer != null) add(Seam(viewport, footer))
    }
    val protected = avatars + listOfNotNull(timestamp) + root.tree().filter { it.contentDescription == "unread" }.toList()
    val ellipsis = listOfNotNull(titleLabel) + columns.filter { it.role in setOf("title", "preview") }.mapNotNull { it.view as? TextView }
    return VisualScene(decor, root, controls, columns, bubbles, seams, ellipsis.toSet(), protected.toSet(),
        setOfNotNull(title, tabs, auditFooter), viewport, dark,
        { messageLabels.filter { it.parent != null }.mapNotNull(MMNeat7extView::layoutForLint) })
}
