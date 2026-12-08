package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Rect
import android.view.View
import io.github.kazewwk.kmeext.theme.HostTarget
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
    reference: List<Rect?> = emptyList(),
) {
    val kmeerHome = theme.view(HostTarget.QQ, dark).model.layout["main"]?.kmeerModule != null
    val native = newFixture(screen, dark)
    layout(native.root, content.width, content.height)
    var controls = VisualLint.controlGeometry(native.visualScene(native.root, screen, kmeerHome = kmeerHome))
    val decor = activity.window.decorView
    fun capture(current: QqRenderFixture, night: Boolean = dark, useReference: Boolean = false): Frame {
        val bitmap = screenshot(decor)
        val scene = current.visualScene(decor, screen, night, kmeerHome)
        val measured = scene.copy(
            bubbles = if (useReference && reference.isNotEmpty()) scene.bubbles.mapIndexed { index, bubble ->
                bubble.copy(reference = reference.getOrNull(index))
            } else scene.bubbles,
            textBackingComponents = scene.textBackingComponents + kmeerSummaryChips(),
        )
        return try { VisualLint(measured, bitmap, controls).inspect() }
        finally { bitmap.recycle() }
    }
    fun record(state: String, frame: Frame, reuse: List<Finding> = emptyList()) {
        val modes = if (dark) light.remove(state)?.let { VisualLint.compareModes(it, frame) }.orEmpty()
            else { light[state] = frame; emptyList() }
        report.write(SceneKey("qq", screen, label, dark, state), frame, modes + reuse)
    }
    // The matrix exercises an idle composer. Leave the caret animation to input tests.
    fixture.editor?.isCursorVisible = false
    val first = capture(fixture, useReference = true)
    record("first", first)
    val scroll = fixture.scrollTarget()
    for (position in listOf(24, 104, 50)) scroll.scrollTo(0, fixture.dp(position))
    if (fixture.chatViewport != null) {
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(scroll.viewTreeObserver, "dispatchOnScrollChanged")
    }
    native.scrollTarget().scrollTo(0, native.dp(50))
    controls = VisualLint.controlGeometry(native.visualScene(native.root, screen, kmeerHome = kmeerHome))
    awaitMatrixArtwork()
    val scrolled = capture(fixture)
    // Complete the redraw after the inspection's temporary visibility changes.
    if (fixture.chatViewport != null) screenshot(decor).recycle()
    rebind(fixture)
    awaitMatrixArtwork()
    val rebound = capture(fixture)
    val reuse = VisualLint.compareReuse(scrolled, rebound, "scroll/rebind").toMutableList()
    if (dark && screen != "channel") {
        mode(false)
        awaitMatrixArtwork()
        screenshot(decor).recycle()
        mode(true)
        awaitMatrixArtwork()
        reuse += VisualLint.compareReuse(rebound, capture(fixture), "night round trip")
        if (other != null) {
            publish(other)
            awaitMatrixArtwork()
            screenshot(decor).recycle()
            publish(theme)
            awaitMatrixArtwork()
            reuse += VisualLint.compareReuse(rebound, capture(fixture), "theme round trip")
        }
    }
    record("scrolled", rebound, reuse)
    val nativeLong = newFixture(screen, dark, stress = true)
    layout(nativeLong.root, content.width, content.height)
    controls = VisualLint.controlGeometry(nativeLong.visualScene(nativeLong.root, screen, kmeerHome = kmeerHome))
    publish(stress)
    val long = show(screen, dark, stress = true)
    long.editor?.isCursorVisible = false
    awaitMatrixArtwork()
    if (screen.startsWith("chat")) {
        check(long.messages.first().text.typeface !== nativeLong.messages.first().text.typeface) {
            "Pressure theme font was not applied to the QQ message fixture"
        }
    }
    record("long", capture(long))
    publish(theme)
}
