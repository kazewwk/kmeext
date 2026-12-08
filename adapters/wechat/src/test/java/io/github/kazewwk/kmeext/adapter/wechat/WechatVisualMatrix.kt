package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Rect
import android.view.View
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.VisualState
import io.github.kazewwk.kmeext.visuallint.Finding
import io.github.kazewwk.kmeext.visuallint.WallpaperArea
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.SceneKey
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.screenshot
import io.github.kazewwk.kmeext.visuallint.withoutFrameworkAnimations
import org.robolectric.RuntimeEnvironment
import java.nio.file.Path

internal fun WechatScreenshotTest.matrix(name: String, id: String, directory: Path, report: VisualReport) =
    withoutFrameworkAnimations(RuntimeEnvironment.getApplication()) { stillMatrix(name, id, directory, report) }

private fun WechatScreenshotTest.stillMatrix(name: String, id: String, directory: Path, report: VisualReport) {
    val themeFilter = System.getenv("KMEEXT_VISUAL_LINT_THEMES").orEmpty().split(',').filter(String::isNotBlank)
    if (themeFilter.isNotEmpty() && name !in themeFilter) return
    val pageFilter = System.getenv("KMEEXT_VISUAL_LINT_PAGES").orEmpty().split(',').filter(String::isNotBlank)
    val normal = bundle(id, name, directory)
    val stress = bundle(id, "$name-pressure", directory, pressure = true)
    val alternate = if (id == "kmeext.sub.sakura") "kmeext.base.glass" else "kmeext.sub.sakura"
    val other = bundle(alternate, "$name-alternate")
    val pages = (WechatRules.tabPages + listOf("chat", "pull-start", "pull-half", "pull-open"))
        .filter { pageFilter.isEmpty() || it in pageFilter }
    for (page in pages) {
        val light = mutableMapOf<String, Frame>()
        for (dark in listOf(false, true)) {
            val pull = page.takeIf { it.startsWith("pull-") }?.removePrefix("pull-")
            val hostPage = if (pull == null) page else "main"
            fun record(state: String, frame: Frame, extra: List<Finding> = emptyList()) {
                val modes = if (dark) light.remove(state)?.let { VisualLint.compareModes(it, frame) }.orEmpty()
                    else { light[state] = frame; emptyList() }
                report.write(SceneKey("wechat", page, name, dark, state), frame, modes + extra)
            }
            scene(hostPage, dark, pull = pull, geometryChat = true, stillFrames = true) { scene, window, decor ->
                var native = VisualLint.controlGeometry(scene.visualScene(decor))
                val scroll = checkNotNull(scene.viewport)
                scroll.scrollTo(0, scene.dp(50))
                val nativeScrolled = VisualLint.controlGeometry(scene.visualScene(decor))
                scroll.scrollTo(0, 0)
                val back = scene.title.tree().firstOrNull { it.contentDescription == "Back" }
                val nativeBack = back?.let { receivesBackTap(decor, scene, it) } == true
                window.publish(normal)
                fun capture() = snapshot(decor, null, native, warmSoftware = true) {
                    scene.visualScene(decor, dark).copy(
                        wallpaper = scene.exposedWallpaper(decor, window.selected().model.surface(hostPage).background, window.wallpaper()),
                    )
                }
                fun warmUpDraw() {
                    settleArtwork(decor)
                    // Chrome can schedule another paint from its first draw against restored artwork.
                    screenshot(decor).recycle()
                }
                fun captureReuse(): Frame {
                    warmUpDraw()
                    return capture()
                }
                val first = capture()
                val lostTap = if (back != null && nativeBack && !receivesBackTap(decor, scene, back)) listOf(
                    VisualLint.rejectedTap(decor, back, "native Back did not receive its center tap after styling"),
                ) else emptyList()
                record("first", first, lostTap)
                for (position in listOf(24, 104, 50)) scroll.scrollTo(0, scene.dp(position))
                native = nativeScrolled
                val scrolled = captureReuse()
                scene.messages.forEach { (row, self) -> window.rebind(row, self) }
                if (page != "chat") {
                    scene.rebindListRows()
                    window.refresh()
                }
                val rebound = captureReuse()
                val reuse = VisualLint.compareReuse(scrolled, rebound, "scroll/rebind").toMutableList()
                if (dark) {
                    RuntimeEnvironment.setQualifiers("+notnight")
                    window.refresh()
                    check(!window.selected().dark)
                    warmUpDraw()
                    RuntimeEnvironment.setQualifiers("+night")
                    window.refresh()
                    check(window.selected().dark)
                    reuse += VisualLint.compareReuse(rebound, captureReuse(), "night round trip")
                    window.publish(other)
                    warmUpDraw()
                    window.publish(normal)
                    reuse += VisualLint.compareReuse(rebound, captureReuse(), "theme round trip")
                }
                record("scrolled", rebound, reuse)
            }
            scene(hostPage, dark, stress = true, pull = pull, geometryChat = true, stillFrames = true) { scene, window, decor ->
                val native = VisualLint.controlGeometry(scene.visualScene(decor))
                window.publish(stress)
                scene.applyPressureFont(window.pressureTypeface())
                record("long", snapshot(decor, null, native, warmSoftware = true) {
                    scene.visualScene(decor).copy(
                        wallpaper = scene.exposedWallpaper(decor, window.selected().model.surface(hostPage).background, window.wallpaper()),
                    )
                })
            }
        }
    }
}


private fun Wechat3220Scene.exposedWallpaper(decor: View, background: Background?, backdrop: View?): WallpaperArea? {
    fun hasImage(value: Background?): Boolean = when (val current = value?.forState(VisualState.NORMAL)) {
        is Background.Image -> !current.aboveWallpaperMask
        is Background.Animated, is Background.Video, is Background.Slideshow -> true
        is Background.Layers -> current.layers.any(::hasImage)
        else -> false
    }
    if (!hasImage(background) || pullPanel != null) return null
    val list = viewport ?: return null
    val origin = IntArray(2).also(decor::getLocationOnScreen)
    val bounds = Rect()
    if (!list.getGlobalVisibleRect(bounds)) return null
    fun bottom(view: View): Int = Rect().takeIf(view::getGlobalVisibleRect)?.bottom ?: bounds.top
    val occupied = conversationRows + menuRows + messages.map { it.first } + listOfNotNull(timestamp)
    val top = (occupied.maxOfOrNull(::bottom) ?: bounds.top) + dp(4)
    if (bounds.bottom - top < dp(48)) return null
    return WallpaperArea(Rect(bounds.left, top, bounds.right, bounds.bottom - dp(4)).apply {
        offset(-origin[0], -origin[1])
    }, backdrop = backdrop)
}
