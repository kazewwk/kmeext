package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.InsetCardDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

/** Window-relative geometry for the controls that correspond to the Kmeer reference. */
internal class QqPageAcceptance(private val actual: View, private val reference: View) {
    private val density = actual.resources.displayMetrics.density

    data class Point(
        val name: String, val actual: List<Int>, val reference: List<Int>, val deltaDp: Float?,
        val acceptedDeltaDp: Float?, val exception: String?,
    )

    val points = mutableListOf<Point>()

    fun compare(
        name: String, live: View?, original: View?, coordinates: List<Int> = listOf(0, 1, 2, 3),
        adjustment: List<Int> = emptyList(), exception: String? = null,
    ) {
        val a = live?.let { bounds(it, actual) }.orEmpty()
        val b = original?.let { bounds(it, reference) }.orEmpty()
        compare(name, coordinates.mapNotNull(a::getOrNull), coordinates.mapNotNull(b::getOrNull), adjustment, exception)
    }

    fun compare(
        name: String, live: List<Int>, original: List<Int>, adjustment: List<Int> = emptyList(),
        exception: String? = null,
    ) {
        require(adjustment.isEmpty() || exception != null)
        fun delta(expected: List<Int>) = if (live.isNotEmpty() && live.size == expected.size) {
            live.zip(expected) { a, b -> abs(a - b) }.max() / density
        } else null
        val adjusted = original.mapIndexed { i, px -> px + (adjustment.getOrNull(i) ?: 0) }
        points += Point(name, live, original, delta(original), delta(adjusted), exception)
    }

    fun contacts(fixture: QqRenderFixture, clearFlanLauncher: Boolean = false) {
        if (clearFlanLauncher) {
            val launcher = actual.qqRenderedViews().firstOrNull { it.contentDescription == "展开快捷导航" }
            val peer = reference.tree().firstOrNull { it.contentDescription == "展开底栏" }
            compare("contacts.launcher", launcher, peer, adjustment = listOf(0, actual.dp(30), 0, 0),
                exception = "The centered Flan launcher clears the inactive-groups label")
        }
        val refCards = reference.tree().filter { it.tag == "kmeer-contacts-top-card" }.toList()
        for ((i, key) in listOf("friends", "groups").withIndex()) {
            val card = actual.findViewWithTag<ViewGroup>("kmeext-contact-entry-$key")
            val peer = refCards.getOrNull(i) as? ViewGroup
            compare("top-card.$key", card, peer)
            compare("top-card.$key.icon", card?.getChildAt(0), peer?.getChildAt(0))
            compare("top-card.$key.caption", card?.getChildAt(1), peer?.getChildAt(1), listOf(0, 1, 3))
            compare("top-card.$key.arrow", card?.getChildAt(2), peer?.getChildAt(2))
        }
        val label = if (fixture.contactGroups) "groups" else "friends"
        val liveViewport = QqViewSignals(fixture.activity).contactsPager
        val peerViewport = reference.findViewWithTag<View>("kmeer-contacts-viewport")
        compare("$label.viewport", liveViewport, peerViewport, listOf(0, 1, 2))
        compare("$label.viewport.bottom", liveViewport?.let { listOf(bounds(it, actual)[1] + it.height - it.paddingBottom) }.orEmpty(),
            peerViewport?.let { listOf(bounds(it, reference)[1] + it.height) }.orEmpty())
        val peerRows = reference.tree().filter { it.tag in setOf("kmeer-contact-row", "kmeer-contact-group") }.toList()
        val liveRows = fixture.contactRows.filter { it.view.isShown }
        for ((i, row) in liveRows.withIndex()) {
            val peer = peerRows.getOrNull(i)
            compare("$label.row.$i", row.view, peer)
            compareText("$label.row.$i.name", row.name, peer?.tree()?.filterIsInstance<TextView>()?.firstOrNull())
            if (row.avatar != null) compare("$label.row.$i.avatar", row.avatar,
                peer?.tree()?.filterIsInstance<ImageView>()?.firstOrNull())
            val originalCard = peer?.findViewWithTag<View>("kmeer-contact-card")
            val liveCard = row.view.background as? InsetCardDrawable
            if (liveCard != null || originalCard != null) {
                val box = liveCard?.let {
                    val prior = Rect(it.bounds)
                    it.setBounds(0, 0, row.view.width, row.view.height)
                    try {
                        it.drawable?.bounds?.toBox()
                    } finally { it.bounds = prior }
                }.orEmpty()
                val key = "$label.row.$i.card"
                val expected = originalCard?.let { bounds(it, checkNotNull(peer)) }.orEmpty()
                compare(key, box, expected)
            }
        }
    }

    fun secondary(fixture: QqRenderFixture, peer: QqRenderFixture, assistant: Boolean) {
        val nav = QqViewSignals(fixture.activity).secondaryNav
        val contentShift = if (assistant) emptyList() else listOf(0, actual.dp(50), 0, 0)
        val exception = "Space for the forward-history heading and reachable back action"
        val forward = exception.takeUnless { assistant }
        if (assistant) {
            val header = actual.findViewWithTag<View>("kmeext-qzs-header")
            val original = reference.findViewWithTag<View>("kmeer-assistant-header")
            compare("secondary.header", header, original)
            compare("secondary.back", header?.tree()?.firstOrNull { it.contentDescription == "返回" },
                original?.tree()?.firstOrNull { it.contentDescription == "返回" })
            compare("secondary.fold", header?.findViewWithTag("kmeext-qzs-fold"),
                original?.tree()?.firstOrNull { it.contentDescription == "折叠" })
            compareText("secondary.title", header?.findViewWithTag("kmeext-qzs-title"),
                original?.tree()?.filterIsInstance<TextView>()?.firstOrNull())
        } else {
            val original = reference.tree().firstOrNull { it.isType(QqPages.SECONDARY_NAV) }
            val visibleReferenceHeight = original?.takeIf { it.visibility == View.VISIBLE }?.height ?: 0
            compare("secondary.forward-header", nav?.takeIf(View::isShown)?.let { listOf(it.height) }.orEmpty(),
                listOf(visibleReferenceHeight), listOf(actual.dp(64)), exception)
        }
        compare("secondary.list", fixture.list, peer.list,
            adjustment = if (assistant) emptyList() else listOf(0, actual.dp(50), 0, -actual.dp(50)), exception = forward)
        val rows = fixture.list?.tree()?.filter { it.isType(QqFinders.SWIPE) }?.take(4)?.toList().orEmpty()
        val originals = peer.list?.tree()?.filter { it.isType(QqFinders.SWIPE) }?.take(4)?.toList().orEmpty()
        for ((i, row) in rows.withIndex()) {
            val original = originals.getOrNull(i)
            compare("secondary.row.$i", row, original, adjustment = contentShift, exception = forward)
            compare("secondary.avatar.$i", row.tree().filterIsInstance<ImageView>().firstOrNull(),
                original?.tree()?.filterIsInstance<ImageView>()?.firstOrNull(), adjustment = contentShift, exception = forward)
            val title = row.tree().filterIsInstance<TextView>().firstOrNull()
            val peerTitle = original?.tree()?.filterIsInstance<TextView>()?.firstOrNull()
            compareText("secondary.row.$i.title", title, peerTitle, contentShift.take(2), forward)
            if (assistant) {
                val liveBox = (row.background as? InsetCardDrawable)?.drawable?.bounds?.toBox().orEmpty()
                val peerBox = (original?.background as? InsetCardDrawable)?.drawable?.bounds?.toBox().orEmpty()
                compare("secondary.row.$i.art", liveBox, peerBox)
            }
        }
    }

    fun channel(fixture: QqRenderFixture, peer: QqRenderFixture) {
        compare("channel.container", actual.tree().firstOrNull { it.javaClass.simpleName == "GuildMainFrameLayout" },
            reference.tree().firstOrNull { it.javaClass.simpleName == "GuildMainFrameLayout" })
        compareText("channel.title", fixture.title, peer.title)
        for ((i, tab) in fixture.tabButtons.withIndex()) compare("channel.tab.$i", tab, peer.tabButtons.getOrNull(i))
    }

    fun miniApps(fixture: QqRenderFixture, peer: QqRenderFixture, open: Boolean) {
        if (open) {
            val panel = fixture.panel
            val refPanel = peer.panel
            compare("miniapp.panel", panel, refPanel)
            val labels = refPanel?.tree()?.filterIsInstance<TextView>()?.toList().orEmpty()
            for (label in labels) {
                val live = panel?.tree()?.filterIsInstance<TextView>()?.firstOrNull { it.text == label.text }
                compare("miniapp." + label.text, live, label)
                if (live?.parents()?.drop(1)?.firstOrNull()?.isClickable == true) {
                    compare("miniapp.icon." + label.text,
                        (live.parent as? ViewGroup)?.tree()?.filterIsInstance<ImageView>()?.firstOrNull(),
                        (label.parent as? ViewGroup)?.tree()?.filterIsInstance<ImageView>()?.firstOrNull())
                }
            }
        } else {
            compare("miniapp-off.first-row", fixture.rows.first().row, peer.rows.first().row)
            compare("miniapp-off.first-avatar", fixture.rows.first().avatar, peer.rows.first().avatar)
        }
    }

    fun report() = buildString {
        appendLine("element\tKmeextPx\tKmeerPx\tdeltaDp\tresidualDp\texception")
        points.forEach { p ->
            appendLine(listOf(p.name, p.actual.joinToString(","), p.reference.joinToString(","),
                p.deltaDp ?: "missing", p.acceptedDeltaDp ?: "missing", p.exception.orEmpty()).joinToString("\t"))
        }
    }

    private fun compareText(
        name: String, live: TextView?, peer: TextView?, adjustment: List<Int> = emptyList(), exception: String? = null,
    ) {
        fun textOrigin(view: TextView?, pane: View) = view?.let {
            val box = bounds(it, pane)
            val lineStart = it.layout?.takeIf { layout -> layout.lineCount > 0 }?.getLineLeft(0)?.roundToInt() ?: 0
            listOf(box[0] + it.compoundPaddingLeft + lineStart, box[1] + it.baseline)
        }.orEmpty()
        compare(name, textOrigin(live, actual), textOrigin(peer, reference), adjustment, exception)
    }

    private fun bounds(view: View, root: View): List<Int> {
        val rect = Rect(0, 0, view.width, view.height)
        (root as ViewGroup).offsetDescendantRectToMyCoords(view, rect)
        return rect.toBox()
    }

    private fun Rect.toBox() = listOf(left, top, width(), height())
}
