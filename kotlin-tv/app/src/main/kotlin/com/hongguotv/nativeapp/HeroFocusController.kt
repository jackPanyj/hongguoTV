package com.hongguotv.nativeapp

import android.graphics.Bitmap
import android.os.Handler
import com.hongguotv.core.Series

internal data class HeroTarget(val series: Series, val shelfTitle: String, val entry: HomeScreen.Entry?) {
    fun sameAs(other: HeroTarget?): Boolean =
        other != null && series.id == other.series.id && shelfTitle == other.shelfTitle
}

/** Result of one hero backdrop load; exactly one of these is called, on the handler's thread. */
internal interface HeroLoad {
    /** Final: [bitmap] is the blur, or null when the series has none (empty cover). */
    fun done(bitmap: Bitmap?)

    /**
     * The cover is not in the cache yet (the blur never fetches it). The copy and plain gradients
     * are shown, but the series is not marked shown: the next focus, visibility edge or
     * [HeroFocusController.coverReady] asks again.
     */
    fun miss()
}

/**
 * Debounces home-hero changes while focus moves across posters (spec 5.3.1).
 * All methods and callbacks run on the handler's thread.
 */
internal class HeroFocusController(
    private val handler: Handler,
    private val visible: () -> Boolean,
    private val load: (HeroTarget, HeroLoad) -> Cancellable,
    private val show: (HeroTarget, Bitmap?) -> Unit,
    private val delayMs: Long = 250,
) {
    private var latest: HeroTarget? = null
    private var shown: HeroTarget? = null
    private var loading: HeroTarget? = null
    private var inFlight: Cancellable? = null
    /** The hero's cover arrived while [loading] was in flight; a miss from that load retries. */
    private var coverArrived = false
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

    /**
     * The hero's own (normal, network-backed) cover load for [target] has finished, so the
     * cache-only blur can now find it. Retries at once for the settled series if it still lacks
     * its blur; stale, hidden or already-shown targets are ignored.
     */
    fun coverReady(target: HeroTarget) {
        if (disposed || !target.sameAs(latest) || target.sameAs(shown)) return
        if (target.sameAs(loading)) {
            coverArrived = true
            return
        }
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
        coverArrived = false
        var finished = false
        val handle = load(target, object : HeroLoad {
            override fun done(bitmap: Bitmap?) = finish(bitmap, missed = false)

            override fun miss() = finish(null, missed = true)

            private fun finish(bitmap: Bitmap?, missed: Boolean) {
                if (disposed || mine != token) return
                finished = true
                loading = null
                inFlight = null
                // A miss leaves nothing marked shown, so refocusing this series (or any other)
                // always reloads instead of trusting a hero that lacks its blur.
                shown = if (missed) null else target
                show(target, bitmap)
                if (missed && coverArrived) apply()
            }
        })
        if (!finished && mine == token && !disposed) inFlight = handle
    }

    private fun cancelLoad() {
        token++
        loading = null
        inFlight?.cancel()
        inFlight = null
    }
}
