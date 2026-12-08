package io.github.kazewwk.kmeext.adapter.qq

import android.view.View
import io.github.kazewwk.kmeext.theme.ResolvedTheme
import io.github.kazewwk.kmeext.visuallint.Finding
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.SceneKey
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.screenshot

internal fun QqRenderBenchTest.Host.lintMatrix(
    fixture: QqRenderFixture,
    content: View,
    screen: String,
    label: String,
    dark: Boolean,
    light: MutableMap<String, Frame>,
    report: VisualReport,
    theme: ResolvedTheme,
    stress: ResolvedTheme,
    other: ResolvedTheme?,
) {
    val native = newFixture(screen, dark)
    layout(native.root, content.width, content.height)
    var controls = VisualLint.controlGeometry(native.visualScene(native.root, screen))
    val decor = activity.window.decorView
    fun capture(current: QqRenderFixture, night: Boolean = dark): Frame {
        val bitmap = screenshot(decor)
        return try { VisualLint(current.visualScene(decor, screen, night), bitmap, controls).inspect() }
        finally { bitmap.recycle() }
    }
    fun record(state: String, frame: Frame, reuse: List<Finding> = emptyList()) {
        val modes = if (dark) light.remove(state)?.let { VisualLint.compareModes(it, frame) }.orEmpty()
            else { light[state] = frame; emptyList() }
        report.write(SceneKey("qq", screen, label, dark, state), frame, modes + reuse)
    }
    val first = capture(fixture)
    record("first", first)
    val scroll = fixture.scrollTarget()
    for (position in listOf(24, 104, 50)) scroll.scrollTo(0, fixture.dp(position))
    native.scrollTarget().scrollTo(0, native.dp(50))
    controls = VisualLint.controlGeometry(native.visualScene(native.root, screen))
    awaitArtwork()
    val scrolled = capture(fixture)
    rebind(fixture)
    awaitArtwork()
    val rebound = capture(fixture)
    val reuse = VisualLint.compareReuse(scrolled, rebound, "scroll/rebind").toMutableList()
    if (dark) {
        mode(false)
        capture(fixture, false)
        mode(true)
        reuse += VisualLint.compareReuse(rebound, capture(fixture), "night round trip")
        if (other != null) {
            publish(other)
            awaitArtwork()
            capture(fixture)
            publish(theme)
            awaitArtwork()
            reuse += VisualLint.compareReuse(rebound, capture(fixture), "theme round trip")
        }
    }
    record("scrolled", rebound, reuse)
    val nativeLong = newFixture(screen, dark, stress = true)
    layout(nativeLong.root, content.width, content.height)
    controls = VisualLint.controlGeometry(nativeLong.visualScene(nativeLong.root, screen))
    publish(stress)
    val long = show(screen, dark, stress = true)
    awaitArtwork()
    if (screen.startsWith("chat")) {
        check(long.messages.first().text.typeface !== nativeLong.messages.first().text.typeface) {
            "Pressure theme font was not applied to the QQ message fixture"
        }
    }
    record("long", capture(long))
    publish(theme)
}
