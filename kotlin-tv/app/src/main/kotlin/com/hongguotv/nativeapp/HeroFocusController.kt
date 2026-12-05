package com.hongguotv.nativeapp

import android.graphics.Bitmap
import android.os.Handler
import com.hongguotv.core.Series

internal data class HeroTarget(val series: Series, val shelfTitle: String, val entry: HomeScreen.Entry?) {
    fun sameAs(other: HeroTarget?): Boolean =
        other != null && series.id == other.series.id && shelfTitle == other.shelfTitle
}

/**
 * Debounces home-hero changes while focus moves across posters (spec 5.3.1).
 * All methods and callbacks run on the handler's thread.
 */
internal class HeroFocusController(
    private val handler: Handler,
    private val visible: () -> Boolean,
    private val load: (HeroTarget, (Bitmap?) -> Unit) -> Cancellable,
    private val show: (HeroTarget, Bitmap?) -> Unit,
    private val delayMs: Long = 250,
) {
    private var latest: HeroTarget? = null
    private var shown: HeroTarget? = null
    private var loading: HeroTarget? = null
    private var inFlight: Cancellable? = null
    private var token = 0
    private var disposed = false
    private val timer = Runnable { apply() }

    fun focus(target: HeroTarget) {
        if (disposed) return
        latest = target
        handler.removeCallbacks(timer)
        if (target.sameAs(shown)) {
            cancelLoad()
            return
        }
        if (target.sameAs(loading)) return
        cancelLoad()
        handler.postDelayed(timer, delayMs)
    }

    fun onVisibilityChanged() {
        if (disposed || !visible()) return
        handler.removeCallbacks(timer)
        apply()
    }

    fun dispose() {
        disposed = true
        handler.removeCallbacks(timer)
        cancelLoad()
    }

    private fun apply() {
        val target = latest ?: return
        if (disposed || !visible() || target.sameAs(shown) || target.sameAs(loading)) return
        cancelLoad()
        val mine = token
        loading = target
        var finished = false
        val handle = load(target) { bitmap ->
            if (disposed || mine != token) return@load
            finished = true
            loading = null
            inFlight = null
            shown = target
            show(target, bitmap)
        }
        if (!finished && mine == token && !disposed) inFlight = handle
    }

    private fun cancelLoad() {
        token++
        loading = null
        inFlight?.cancel()
        inFlight = null
    }
}
