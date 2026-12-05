package com.hongguotv.nativeapp

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.hongguotv.core.Series
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HeroFocusControllerTest {
    private class Request(val target: HeroTarget, val done: (Bitmap?) -> Unit) {
        var cancelled = false
    }

    private val requests = mutableListOf<Request>()
    private val shown = mutableListOf<HeroTarget>()
    private var visible = true
    private var syncBitmap: Bitmap? = null
    private var syncLoad = false
    private lateinit var controller: HeroFocusController

    private fun target(id: String, shelf: String = "热播") = HeroTarget(
        Series(id = id, title = "t$id"),
        shelf,
        null,
    )

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before fun setUp() {
        controller = HeroFocusController(
            handler = Handler(Looper.getMainLooper()),
            visible = { visible },
            load = { t, done ->
                val r = Request(t, done)
                requests += r
                if (syncLoad) done(syncBitmap)
                Cancellable { r.cancelled = true }
            },
            show = { t, _ -> shown += t },
        )
    }

    @After fun tearDown() = controller.dispose()

    @Test fun onlyTheSeriesFocusedForQuarterSecondIsShown() {
        val a = target("a"); val b = target("b")
        controller.focus(a)
        advance(100)
        controller.focus(b)
        advance(249)
        assertTrue(requests.isEmpty())
        advance(1)
        assertEquals(listOf(b), requests.map { it.target })
        requests.single().done(null)
        assertEquals(listOf(b), shown)
    }

    @Test fun lateResultForAnEarlierSeriesIsDropped() {
        val a = target("a"); val b = target("b")
        controller.focus(a)
        advance(250)
        val ra = requests.single()
        controller.focus(b)
        assertTrue(ra.cancelled)
        ra.done(null)
        assertTrue(shown.isEmpty())
        advance(250)
        requests.last().done(null)
        assertEquals(listOf(b), shown)
    }

    @Test fun hiddenHeroDefersUntilVisibleAgain() {
        val a = target("a")
        visible = false
        controller.focus(a)
        advance(300)
        assertTrue(requests.isEmpty())
        controller.onVisibilityChanged() // still hidden: no-op
        assertTrue(requests.isEmpty())
        visible = true
        controller.onVisibilityChanged()
        assertEquals(listOf(a), requests.map { it.target }) // immediately, no extra wait
        requests.single().done(null)
        assertEquals(listOf(a), shown)
    }

    @Test fun disposeCancelsPendingWork() {
        controller.focus(target("a"))
        controller.dispose()
        advance(300)
        assertTrue(requests.isEmpty())
    }

    @Test fun disposeCancelsInFlightLoadAndDropsItsResult() {
        controller.focus(target("a"))
        advance(250)
        val r = requests.single()
        controller.dispose()
        assertTrue(r.cancelled)
        r.done(null)
        assertTrue(shown.isEmpty())
    }

    @Test fun refocusingTheShownSeriesDoesNothing() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().done(null)
        controller.focus(target("x"))
        controller.focus(a) // back before the timer fired
        advance(300)
        assertEquals(1, requests.size)
        assertEquals(listOf(a), shown)
    }

    @Test fun sameSeriesInAnotherShelfIsADifferentTarget() {
        controller.focus(target("a", "热播"))
        advance(250)
        requests.single().done(null)
        controller.focus(target("a", "接着看"))
        advance(250)
        assertEquals(2, requests.size)
    }

    @Test fun focusOnTargetAlreadyLoadingKeepsTheInFlightLoad() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        val r = requests.single()
        controller.focus(a)
        advance(300)
        assertTrue(!r.cancelled)
        assertEquals(1, requests.size)
        r.done(null)
        assertEquals(listOf(a), shown)
    }

    @Test fun synchronousCacheHitShowsInsideTimerCallback() {
        syncLoad = true
        val a = target("a")
        controller.focus(a)
        advance(250)
        assertEquals(listOf(a), shown)
        controller.focus(a)
        advance(300)
        assertEquals(1, requests.size)
    }

    @Test fun visibilityChangeWithNothingNewDoesNotReload() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().done(null)
        controller.onVisibilityChanged()
        assertEquals(1, requests.size)
    }
}
