package io.github.kazewwk.kmeext.render

import android.view.View
import android.view.ViewTreeObserver
import java.util.WeakHashMap

/** Glass drawables sharing a window also share its invalidation marker. */
internal class GlassFrameRequests(private val observer: ViewTreeObserver) : ViewTreeObserver.OnDrawListener {
    private var requested = false
    private var subscribers = 0
    var selfRequested = false
        private set

    fun request() { requested = true }

    override fun onDraw() {
        selfRequested = requested
        requested = false
    }

    fun detach(root: View) {
        if (--subscribers > 0) return
        if (observer.isAlive) observer.removeOnDrawListener(this)
        if (windows[root] === this) windows.remove(root)
    }

    companion object {
        // Entries are removed when the last drawable detaches.
        private val windows = WeakHashMap<View, GlassFrameRequests>()
        fun attach(root: View, observer: ViewTreeObserver): GlassFrameRequests {
            val previous = windows[root]
            val requests = if (previous?.observer === observer) previous else GlassFrameRequests(observer).also {
                windows[root] = it
                observer.addOnDrawListener(it)
            }
            requests.subscribers++
            return requests
        }
    }
}
