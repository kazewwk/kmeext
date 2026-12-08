package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.kazewwk.kmeext.render.DecorationLayerView
import io.github.kazewwk.kmeext.render.DecorationSpec
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse

/** Compares settled host views with the independently assembled Kmeer reference. */
internal class HomeAcceptance(private val module: String, private val dark: Boolean, private val density: Float) {
    private data class Measurement(
        val group: String, val feature: String, val live: List<Int>, val reference: List<Int>,
    ) {
        val delta = live.zip(reference) { left, right -> abs(left - right) }.max()
    }

    private val measures = mutableListOf<Measurement>()
    private val missing = mutableListOf<String>()

    fun read(
        content: ViewGroup, header: ViewGroup, fixture: QqRenderFixture, reference: QqRenderFixture,
        cardRoles: Map<String, String>,
    ) {
        val native = fixture.tab
        assertEquals("$module QQ strip", View.INVISIBLE, native.visibility)
        assertFalse("$module QQ strip receives touch", native.isShown)
        for (role in listOf("avatar", "search", "messageBox", "logo")) {
            val tag = if (role == "search" && module == "usagi") "kmeer-rabbit-search" else "kmeer-head-$role"
            val peer = reference.root.findViewWithTag<View>(tag) ?: continue
            val live = if (role == "logo") header.findViewWithTag<View>("qq-home-logo") else header.renderedTree().firstOrNull {
                it.isClickable && it.contentDescription?.toString()?.substringBefore('，') ==
                    mapOf("avatar" to "头像", "search" to "搜索", "messageBox" to "消息盒子").getValue(role)
            }
            if (live == null) missing += "$module missing $role (header: ${header.renderedTree().filter(View::isClickable).map { it.contentDescription }.toList()})"
            else add("头部", role, liveBox(live, content), sourceBox(peer, reference.root))
        }

        val list = checkNotNull(fixture.list)
        val expectedList = checkNotNull(reference.root.findViewWithTag<View>("kmeer-list-viewport"))
        add("视口", "top", listOf(liveBox(list, content)[1]), listOf(sourceBox(expectedList, reference.root)[1]))
        add("视口", "first row", listOf(liveBox(fixture.rows.first().row, content)[1]),
            listOf(sourceBox(reference.rows.first().row, reference.root)[1]))

        val cardRegions = content.renderedTree().filterIsInstance<DecorationLayerView>().flatMap { layer ->
            (0 until layer.childCount).asSequence().mapNotNull { index ->
                val child = layer.getChildAt(index)
                val spec = QqReflect.read(child, "spec") as? DecorationSpec ?: return@mapNotNull null
                val region = QqReflect.read(child, "region") as? RectF ?: return@mapNotNull null
                val paths = with(spec.asset) { listOfNotNull(path, qhd, fhd, hd) }
                val role = paths.firstNotNullOfOrNull(cardRoles::get) ?: return@mapNotNull null
                val anchor = liveBox(child, content)
                role to listOf(anchor[0] + region.left.roundToInt(), anchor[1] + region.top.roundToInt(),
                    region.width().roundToInt(), region.height().roundToInt())
            }
        }.toMap()
        for (role in listOf("top-card", "page-card", "page-foreground")) {
            val peer = reference.root.findViewWithTag<View>("kmeer-$role")
                ?: reference.root.findViewWithTag<View>("kmeer-flan-header-card").takeIf { role == "top-card" }
            val live = cardRegions[role]
            if ((peer == null) != (live == null)) missing += "$module $role present (host=${live != null}, reference=${peer != null}, regions=$cardRegions)"
            if (peer != null && live != null) add("页卡", role, live, sourceBox(peer, reference.root))
        }

        for ((index, pair) in fixture.rows.zip(reference.rows).take(5).withIndex()) {
            val (row, peer) = pair
            add("会话行", "$index.rowHeight", listOf(row.row.height), listOf(peer.row.height))
            add("会话行", "$index.avatar", liveBox(row.avatar, content), sourceBox(peer.avatar, reference.root))
            val labels = row.fill.tree().filterIsInstance<TextView>().filter(TextView::isShown).toList()
            val originals = peer.fill.tree().filterIsInstance<TextView>().toList()
            assertFalse("$module shows native membership or pin", labels.any { it.text.toString().trim() in setOf("会员", "置顶") })
            val summary = listOf("周末的计划发给你了", "明天见！", "照片已整理")[index % 3]
            val clock = if (module == "rrine") mapOf("time.hour" to "09", "time.minute" to "${42 - index}")
                else mapOf("time" to "09:${42 - index}")
            for ((key, value) in mapOf("title" to row.name.text, "summary" to summary) + clock) {
                val live = labels.single { it.text.toString() == value.toString() }
                val baseline = originals.single { it.text.toString() == value.toString() }
                val left = liveBox(live, content)
                val right = sourceBox(baseline, reference.root)
                fun textEdge(view: TextView) = view.compoundPaddingLeft - view.scrollX + if (key.startsWith("time"))
                    view.layout.getLineRight(0).roundToInt() else view.layout.getLineLeft(0).roundToInt()
                add("会话行", "$index.$key.baseline", listOf(left[0] + textEdge(live), left[1] + live.baseline),
                    listOf(right[0] + textEdge(baseline), right[1] + baseline.baseline))
            }
            if (index < 2 && module in setOf("hana", "usagi")) {
                val chip = labels.single { it.text.toString() == "TOP" }
                assertEquals(10f * chip.resources.displayMetrics.scaledDensity, chip.textSize, .01f)
                val fill = chip.background as GradientDrawable
                assertEquals(0xffffc3b2.toInt(), fill.color!!.defaultColor)
                assertEquals(9f * density, fill.cornerRadius, .01f)
            } else if (module == "scarlet") assertFalse(labels.any { it.text.toString() == "TOP" })
        }

        val navigation = content.renderedTree().filterIsInstance<QqKmeerNavigationView>().single()
        val expected = checkNotNull(reference.root.findViewWithTag<ViewGroup>("kmeer-bottom-nav"))
        val rail = expected.findViewWithTag<ViewGroup>("kmeer-rail")
        if (rail == null) {
            val live = navigation.renderedTree().first { it.contentDescription == "展开快捷导航" }
            add("底栏", "launcher", liveBox(live, content), sourceBox(expected.getChildAt(0), reference.root))
        } else {
            val liveRail = navigation.getChildAt(0) as ViewGroup
            add("底栏", "rail", liveBox(liveRail, content), sourceBox(rail, reference.root))
            assertEquals(rail.childCount, liveRail.childCount)
            for (index in 0 until rail.childCount) {
                val cell = (liveRail.getChildAt(index) as ViewGroup).getChildAt(0)
                val peer = (rail.getChildAt(index) as ViewGroup).getChildAt(0)
                add("底栏", "rail.$index", liveBox(cell, content), sourceBox(peer, reference.root))
            }
        }
    }

    private fun View.renderedTree(): Sequence<View> = sequence {
        yield(this@renderedTree)
        if (this@renderedTree is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).renderedTree())
        }
    }

    private fun add(group: String, feature: String, live: List<Int>, reference: List<Int>) {
        measures += Measurement(group, feature, live, reference)
    }

    private fun liveBox(view: View, root: View): List<Int> {
        val child = IntArray(2).also(view::getLocationInWindow)
        val anchor = IntArray(2).also(root::getLocationInWindow)
        return listOf(child[0] - anchor[0], child[1] - anchor[1], view.width, view.height)
    }

    private fun sourceBox(view: View, root: View): List<Int> {
        val parents = view.parents().takeWhile { it !== root }.toList()
        return listOf(parents.sumOf { it.left }, parents.sumOf { it.top }, view.width, view.height)
    }

    fun errors() = missing + measures.filter { it.delta / density > 4f }.map {
        "$module ${if (dark) "dark" else "light"} ${it.group}/${it.feature}: ${it.live} vs ${it.reference} (${format(it.delta / density)} dp)"
    }

    fun tsv() = buildString {
        appendLine("category\tfeature\tKmeextPx\tKmeerPx\tmaxDeltaDp")
        for (error in missing) appendLine("缺失	$error")
        for (m in measures) appendLine("${m.group}\t${m.feature}\t${m.live.joinToString(",")}\t${m.reference.joinToString(",")}\t${format(m.delta / density)}")
    }

    private fun maxDelta(group: String) = measures.filter { it.group == group }.maxOfOrNull { it.delta / density }

    companion object {
        private fun format(value: Float) = "%.2f".format(Locale.ROOT, value)

        fun summary(results: List<HomeAcceptance>) = buildString {
            val columns = listOf("头部", "视口", "页卡", "会话行", "底栏")
            appendLine("# 七个底包浅色首页几何对照")
            appendLine()
            appendLine("单位为 dp。每列取项目坐标、尺寸或文字基线的最大绝对偏差。— 表示该模块没有独立页卡。")
            appendLine()
            appendLine("| 底包 | ${columns.joinToString(" | ")} | QQ 四标签栏 |")
            appendLine("| --- | ---: | ---: | ---: | ---: | ---: | --- |")
            for (result in results) {
                append("| ${result.module} | ")
                append(columns.joinToString(" | ") { result.maxDelta(it)?.let(::format) ?: "—" })
                appendLine(" | 不可见 |")
            }
        }
    }
}
