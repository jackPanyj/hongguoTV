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
    private class Request(val target: HeroTarget, val result: HeroLoad) {
        var cancelled = false
        fun done(bitmap: Bitmap?) = result.done(bitmap)
        fun miss() = result.miss()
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
            load = { t, result ->
                val r = Request(t, result)
                requests += r
                if (syncLoad) result.done(syncBitmap)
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

    @Test fun cacheMissShowsTheCopyButRetriesOnTheNextFocus() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().miss()
        assertEquals("Copy and gradients appear at once", listOf(a), shown)
        controller.focus(a)
        advance(249)
        assertEquals(1, requests.size)
        advance(1)
        assertEquals("A miss is not 'shown': the same series is requested again", 2, requests.size)
        requests.last().done(null)
        controller.focus(a)
        advance(300)
        assertEquals("…but a final result is", 2, requests.size)
    }

    @Test fun cacheMissRetriesWhenTheVisibilityComesBack() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().miss()
        controller.onVisibilityChanged()
        assertEquals(2, requests.size)
    }

    @Test fun missThenAnotherSeriesThenBackReloadsTheFirst() {
        val a = target("a"); val b = target("b")
        controller.focus(a)
        advance(250)
        requests.single().done(null)
        controller.focus(b)
        advance(250)
        requests.last().miss()
        controller.focus(a)
        advance(250)
        assertEquals("The hero shows b's copy now, so a must be loaded again", listOf(a, b, a), requests.map { it.target })
    }

    @Test fun coverArrivingAfterAMissRequestsTheBlurAgainAtOnce() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().miss()
        controller.coverReady(a)
        assertEquals("No extra debounce: the series has already settled", 2, requests.size)
        requests.last().done(syncBitmap)
        controller.coverReady(a)
        assertEquals("Once shown, a later cover load does nothing", 2, requests.size)
    }

    @Test fun coverReadyForAStaleOrUnsettledSeriesDoesNothing() {
        val a = target("a"); val b = target("b")
        controller.focus(a)
        advance(250)
        requests.single().miss()
        controller.focus(b)
        controller.coverReady(a)
        assertEquals("Focus has moved on", 1, requests.size)
        advance(250)
        assertEquals(listOf(a, b), requests.map { it.target })
        controller.dispose()
        requests.last().miss()
        controller.coverReady(b)
        assertEquals(2, requests.size)
    }

    @Test fun coverArrivingWhileTheBlurIsLoadingRetriesIfThatLoadMissed() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        val first = requests.single()
        controller.coverReady(a) // the cover landed after the worker had already looked
        assertEquals("The in-flight load is kept", 1, requests.size)
        assertTrue(!first.cancelled)
        first.miss()
        assertEquals("…and retried once it reports the miss", 2, requests.size)
        requests.last().miss()
        assertEquals("No loop without a new cover event", 2, requests.size)
    }

    @Test fun hiddenHeroDoesNotRetryOnCoverReady() {
        val a = target("a")
        controller.focus(a)
        advance(250)
        requests.single().miss()
        visible = false
        controller.coverReady(a)
        assertEquals(1, requests.size)
    }
}
