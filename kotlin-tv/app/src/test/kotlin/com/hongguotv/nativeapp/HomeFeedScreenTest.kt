package com.hongguotv.nativeapp

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.hongguotv.core.*
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [21, 23, 26], qualifiers = "w960dp-h540dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class HomeFeedScreenTest {
    @Test fun softwareOverloadRefreshesTheFeedSourceAndKeepsPositionWithoutOverridingPause() {
        var reductions = 0
        TrialRecoveryFixture(softwareReduction = { ++reductions == 1 }) { _, _ -> null }.use { f ->
            f.player.status?.invoke(TrialStatus.READY)
            f.player.saved = 12_345L
            val reads = f.reads()
            val original = get(f.screen, "clip")
            f.player.onSoftwareOverload?.invoke()
            pump(f.screen)
            assertNotSame(original, get(f.screen, "clip"))
            assertEquals(reads + 1, f.reads())
            assertEquals(12_345L, f.player.saved)
            assertTrue(f.player.playing)
            f.player.status?.invoke(TrialStatus.READY)
            f.togglePause()
            f.player.onSoftwareOverload?.invoke()
            pump(f.screen)
            assertFalse(f.player.playing)
            assertEquals("A queued overload cannot interrupt a user pause", 1, reductions)
            f.togglePause()
            f.player.onSoftwareOverload?.invoke()
            pump(f.screen)
            assertEquals(2, reductions)
            assertEquals("No usable lower tier means no reload", reads + 1, f.reads())
        }
    }

    @Test fun manualQualityDoesNotReloadFeedAfterOverloadOrVideoDecoderFailure() {
        TrialRecoveryFixture(autoQualityDowngrade = false,
            softwareReduction = { error("Automatic reduction must not run") }) { _, _ -> null }.use { f ->
            f.player.status?.invoke(TrialStatus.READY)
            f.player.saved = 12_345L
            val reads = f.reads()
            f.player.onSoftwareOverload?.invoke()
            pump(f.screen)
            assertEquals(reads, f.reads())
            assertEquals(12_345L, f.player.saved)
            f.player.onError?.invoke(androidx.media3.common.PlaybackException("injected video failure", null,
                androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED))
            f.player.status?.invoke(TrialStatus.ERROR)
            pump(f.screen)
            assertEquals(reads, f.reads())
            assertEquals(0, get(f.screen, "healAttempts"))
        }
    }

    @Test fun softwareFallbackReopensSourceAndKeepsEpisodePositionAndPause() {
        TrialRecoveryFixture { _, _ -> null }.use { f ->
            f.player.status?.invoke(TrialStatus.READY)
            f.player.saved = 12_345L
            f.togglePause()
            assertFalse(f.player.playing)
            val original = get(f.screen, "clip") as TrialClip
            val reads = f.reads()
            f.player.softwareFallbackAvailable = true
            f.player.onError?.invoke(androidx.media3.common.PlaybackException("injected video failure", null,
                androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED))
            f.player.status?.invoke(TrialStatus.ERROR)
            pump(f.screen)
            val recovered = get(f.screen, "clip") as TrialClip
            assertNotSame(original, recovered)
            assertEquals(original.episodeId, recovered.episodeId)
            assertEquals(reads + 1, f.reads())
            assertEquals(1, f.player.softwareFallbacks)
            assertEquals(12_345L, f.player.saved)
            assertFalse("A decoder retry must not resume a user-paused video", f.player.playing)
            f.player.status?.invoke(TrialStatus.ERROR)
            pump(f.screen)
            assertEquals("A second failure must not repeat the software retry", 1, f.player.softwareFallbacks)
            assertEquals(reads + 1, f.reads())
        }
    }

    @Test fun stalledBufferReloadsSameEpisodeAndPositionThenStopsAfterBoundedRetries() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState().apply {
            append(CatalogPage(listOf(Series("1", "第一部")), false), 1)
            episodeIndex = 1
        }
        val player = Playback(activity, prefetchEnabled = false)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, Backend(), player)
        try {
            activity.setContentView(screen); screen.start(true, false); pump(screen)
            player.status?.invoke(TrialStatus.READY)
            player.saved = 12_345
            repeat(2) { attempt ->
                player.status?.invoke(TrialStatus.BUFFERING)
                ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS); pump(screen)
                assertEquals(attempt + 2, player.loads)
                assertEquals("1", player.loaded)
                assertEquals(2, (get(screen, "clip") as TrialClip).trialEpisodeIndex)
                assertEquals("102", (get(screen, "clip") as TrialClip).episodeId)
                assertEquals(12_345L, player.saved)
                player.status?.invoke(TrialStatus.READY)
            }
            player.status?.invoke(TrialStatus.BUFFERING)
            ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS); pump(screen)
            assertEquals(3, player.loads)
            assertFalse(player.playing)
            assertNull(get(screen, "clip"))
            player.status?.invoke(TrialStatus.READY)
            assertEquals(true, get(screen, "failed"))
            assertTrue((get(screen, "status") as TextView).text.contains("加载超时"))
            ShadowLooper.idleMainLooper(60, TimeUnit.SECONDS); pump(screen)
            assertEquals("No endless background retry", 3, player.loads)
            (get(screen, "stage") as View).performClick(); pump(screen)
            assertEquals("Explicit retry is still available", 4, player.loads)
            assertEquals(12_345L, player.saved)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun bufferingRecoveryIgnoresPauseAndCancelsWhenReadyOrPageCloses() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState().apply { append(CatalogPage(listOf(Series("1", "第一部")), false), 1) }
        val player = Playback(activity, prefetchEnabled = false)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, Backend(), player)
        try {
            activity.setContentView(screen); screen.start(true, false); pump(screen)
            player.status?.invoke(TrialStatus.BUFFERING)
            (get(screen, "stage") as View).performClick()
            ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
            assertEquals(1, player.loads)
            (get(screen, "stage") as View).performClick()
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
            assertEquals(1, player.loads)
            player.status?.invoke(TrialStatus.BUFFERING)
            screen.pause()
            ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
            assertEquals(1, player.loads)
            screen.resume()
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS)
            screen.close()
            ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
            assertEquals(1, player.loads)
            assertTrue(player.released)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun bufferingWithAdvancingPositionDoesNotTriggerFalseRecovery() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState().apply { append(CatalogPage(listOf(Series("1", "第一部")), false), 1) }
        val player = Playback(activity, prefetchEnabled = false)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, Backend(), player)
        try {
            activity.setContentView(screen); screen.start(true, false); pump(screen)
            player.status?.invoke(TrialStatus.BUFFERING)
            repeat(4) {
                ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS)
                player.saved += 5000
            }
            assertEquals(1, player.loads)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun pendingNextCardKeepsCurrentVideoAndCoalescesRapidRightPresses() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val state = DramaFeedState().apply { append(CatalogPage(listOf(Series("1", "第一部")), false), 1) }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val backend = object : Backend() {
            override fun recommendations(page: Int, cursor: RecommendationCursor): CatalogPage {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                return CatalogPage((2..9).map { Series("$it", "作品$it") }, true)
            }
        }
        val player = Playback(activity.get(), prefetchEnabled = false)
        val screen = HomeFeedScreen(activity.get(), state, listOf(TextView(activity.get())), {}, backend, player)
        try {
            activity.get().setContentView(screen); screen.start(true, false); pump(screen)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val stage = get(screen, "stage") as View
            repeat(3) { stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)) }
            assertEquals("1", state.current?.id)
            assertEquals(View.VISIBLE, (get(screen, "info") as View).visibility)
            assertEquals("1", player.loaded)
            release.countDown()
            (get(screen, "catalogJob") as? Future<*>)?.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper(); pump(screen)
            assertEquals("2", state.current?.id)
            assertEquals("3", state.next?.id)
        } finally { release.countDown(); screen.close(); activity.pause().stop().destroy() }
    }

    @Test fun movingLeftCancelsThePendingRightAdvance() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val state = DramaFeedState().apply {
            append(CatalogPage(listOf(Series("1", "一"), Series("2", "二")), false), 1)
            move(1)
        }
        val release = java.util.concurrent.CountDownLatch(1)
        val backend = object : Backend() {
            override fun recommendations(page: Int, cursor: RecommendationCursor): CatalogPage {
                check(release.await(5, TimeUnit.SECONDS))
                return CatalogPage((3..10).map { Series("$it", "作品$it") }, true)
            }
        }
        val screen = HomeFeedScreen(activity.get(), state, listOf(TextView(activity.get())), {}, backend, Playback(activity.get(), prefetchEnabled = false))
        try {
            activity.get().setContentView(screen); screen.start(true, false); pump(screen)
            val stage = get(screen, "stage") as View
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            pump(screen)
            assertEquals("1", state.current?.id)
            release.countDown()
            (get(screen, "catalogJob") as? Future<*>)?.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper(); pump(screen)
            assertEquals("1", state.current?.id)
            assertEquals(10, state.items.size)
        } finally { release.countDown(); screen.close(); activity.pause().stop().destroy() }
    }

    @Test fun metadataContinuesWhenVideoPreparationFailsAndTailBatchEnds() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val state = DramaFeedState().apply { append(CatalogPage(listOf(Series("1", "第一部")), false), 1) }
        val backend = object : Backend() {
            override fun recommendations(page: Int, cursor: RecommendationCursor) =
                CatalogPage((2..9).map { Series("$it", "作品$it") }, false)
            override fun prepare(detail: Detail): TrialClip = throw java.io.IOException("视频暂不可用")
        }
        val screen = HomeFeedScreen(activity.get(), state, listOf(TextView(activity.get())), {}, backend, Playback(activity.get(), prefetchEnabled = false))
        try {
            activity.get().setContentView(screen); screen.start(true, false); pump(screen)
            (get(screen, "catalogJob") as? Future<*>)?.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper()
            assertEquals("1", state.current?.id)
            assertEquals("2", state.next?.id)
            assertEquals(9, state.items.size)
            assertEquals(View.VISIBLE, (get(screen, "info") as View).visibility)
        } finally { screen.close(); activity.pause().stop().destroy() }
    }

    @Test fun warmedNextEpisodeIsUsedAtBoundaryAndReleasedOnClose() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val backend = Backend(4)
        val player = Playback(activity)
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            backend, player)
        try {
            activity.setContentView(screen); screen.start(true, false); pump(screen)
            player.totalDuration = 60000; player.saved = 54000
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(2250, TimeUnit.MILLISECONDS); finishPrefetch(screen)
            val warmed = get(screen, "nextEpisode") as TrialClip
            assertEquals(2, warmed.trialEpisodeIndex)
            val prepares = backend.prepares
            val clears = player.clears
            val previous = get(screen, "clip") as TrialClip
            player.status?.invoke(TrialStatus.ENDED); pump(screen)
            assertSame(warmed, get(screen, "clip"))
            assertEquals(prepares, backend.prepares)
            assertNull(get(screen, "nextEpisode"))
            assertEquals(clears, player.clears)
            assertTrue(get(previous.video, "closed") as Boolean)
            assertNull(get(screen, "heldEpisode"))
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun waitingForNextEpisodeKeepsOldSourceUntilReplacement() = pendingEpisode(false)

    @Test fun leavingWhileNextEpisodeLoadsClosesOldAndLateSources() = pendingEpisode(true)

    private fun pendingEpisode(leave: Boolean) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        var late: TrialClip? = null
        val backend = object : Backend(1) {
            override fun episode(series: Series, index: Int): TrialClip {
                if (index == 1) {
                    entered.countDown()
                    // Model a response already arriving when cancellation happens.
                    while (true) {
                        try { release.await(); break } catch (_: InterruptedException) {}
                    }
                }
                return super.episode(series, index).also { if (index == 1) late = it }
            }
        }
        val player = Playback(activity, prefetchEnabled = false)
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            backend, player)
        try {
            activity.setContentView(screen); screen.start(true, false); pump(screen)
            val previous = get(screen, "clip") as TrialClip
            val clears = player.clears
            player.status?.invoke(TrialStatus.ENDED)
            ShadowLooper.idleMainLooper()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertEquals(clears, player.clears)
            assertSame(previous, get(screen, "heldEpisode"))
            assertFalse(get(previous.video, "closed") as Boolean)
            if (leave) screen.close()
            release.countDown()
            if (leave) {
                (get(screen, "worker") as java.util.concurrent.ExecutorService).awaitTermination(5, TimeUnit.SECONDS)
                ShadowLooper.idleMainLooper()
                assertTrue(get(late!!.video, "closed") as Boolean)
                assertNull(get(screen, "clip"))
            } else {
                pump(screen)
                assertEquals(2, (get(screen, "clip") as TrialClip).trialEpisodeIndex)
                assertEquals(clears, player.clears)
            }
            assertTrue(get(previous.video, "closed") as Boolean)
            assertNull(get(screen, "heldEpisode"))
        } finally { release.countDown(); screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun finalCheckpointCallbackCannotReenterClose() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        var saves = 0
        lateinit var screen: HomeFeedScreen
        screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            Backend(), player,
            saveProgress = { _, _, _ -> saves++; screen.close() })
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.status?.invoke(TrialStatus.READY)
            player.saved = 12000
            screen.close()
            assertEquals(1, saves)
            screen.close()
            assertEquals(1, saves)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    // GradientDrawable.getColor() needs API 24.
    @Test @Config(sdk = [26]) fun categoryCapsulesStayReadableAndTheStageKeepsItsPicture() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            Backend(), player)
        fun fill(view: View) = (view.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            val recommend = texts(screen).first { it.text == "推荐" }
            val comic = texts(screen).first { it.text == "漫剧" }
            recommend.requestFocus()
            assertEquals(TvStyle.focus, fill(recommend))
            assertTrue(TvStyle.contrast(recommend.currentTextColor, TvStyle.focus) >= 4.5)
            comic.requestFocus()
            // The current category is raised with body text (no accent); capsules everywhere.
            assertEquals(TvStyle.raised, fill(recommend))
            assertEquals(TvStyle.text, recommend.currentTextColor)
            assertEquals(999 * activity.resources.displayMetrics.density,
                (recommend.background as android.graphics.drawable.GradientDrawable).cornerRadius, .5f)
            val stage = get(screen, "stage") as View
            val hero = get(screen, "hero") as android.widget.FrameLayout
            stage.requestFocus()
            assertTrue(stage.hasFocus())
            assertNotEquals("hero must not turn white", TvStyle.focus,
                (hero.background as? android.graphics.drawable.GradientDrawable)?.color?.defaultColor)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    /** 随心看 is immersive: the video fills the page under a small caption that fades while playing. */
    @Test fun feedGoesFullScreenAndItsCaptionFadesWhilePlaying() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        var backdropFor = ""
        val immersive = mutableListOf<Boolean>()
        val drawn = android.graphics.drawable.ColorDrawable(android.graphics.Color.RED)
        val player = Playback(activity)
        val nav = TextView(activity).apply { isFocusable = true }
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(nav), {}, Backend(), player,
            backdrop = { series, done -> backdropFor = series.id; done(drawn); Cancellable {} },
            immersive = { immersive += it })
        try {
            activity.setContentView(android.widget.LinearLayout(activity).apply { addView(nav); addView(screen) })
            screen.start(true, false)
            pump(screen)
            val stage = get(screen, "stage") as View
            val info = get(screen, "info") as ViewGroup
            val types = get(screen, "types") as View
            assertSame(stage.parent, info.parent)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, stage.layoutParams.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, stage.layoutParams.height)
            // No synopsis and no buttons: just which drama and which episode.
            assertFalse(texts(screen).any { it.text == "播放全集" || it.isFocusable && info === it.parent })
            assertEquals("1", backdropFor)
            assertSame(drawn, screen.background)
            assertEquals(listOf(true), immersive)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)
            assertEquals(View.INVISIBLE, info.visibility)
            assertEquals(View.INVISIBLE, types.visibility)
            // RIGHT reaches the (hidden) categories; BACK returns to the picture.
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals(View.VISIBLE, types.visibility)
            assertTrue(texts(screen).first { it.text == "推荐" }.hasFocus())
            assertTrue(screen.back())
            assertTrue(stage.hasFocus())
            assertFalse(screen.back())
            // LEFT leaves to the menu and ends full screen.
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
            assertTrue(nav.hasFocus())
            assertEquals(false, immersive.last())
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun upAndDownFlipDramasAndOkOpensTheOneOnScreen() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val player = Playback(activity)
        var opened = ""
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), { opened = it.id }, Backend(), player)
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            val stage = get(screen, "stage") as View
            assertEquals("1", state.current?.id)
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            pump(screen)
            assertEquals("2", state.current?.id)
            assertTrue(stage.hasFocus())
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            pump(screen)
            assertEquals("1", state.current?.id)
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            pump(screen)
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            assertEquals("2", opened)
            assertFalse(player.playing)
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun watchingPersistsOnlyReadyPlaybackAndRestoresExactEpisode() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        val saved = mutableListOf<WatchProgress>()
        val prior = WatchProgress(Series("1", "作品1"), "102", 1, 12000, 60000, false, 1)
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            Backend(), player,
            restoreProgress = { if (it == "1") prior else null },
            saveProgress = { progress, _, _ -> saved += progress })
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertEquals("102", (get(screen, "clip") as TrialClip).episodeId)
            assertEquals(12000L, player.saved)
            screen.pause()
            assertTrue("Preparing a clip must not create history", saved.isEmpty())
            screen.resume()
            player.status?.invoke(TrialStatus.READY)
            player.saved = 18000
            (get(screen, "stage") as View).performClick()
            assertEquals("102", saved.last().episodeId)
            assertEquals(1, saved.last().episodeIndex)
            assertEquals(18000L, saved.last().position)
            assertFalse(saved.last().completed)
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test fun disabledAutoNextStopsAtEpisodeBoundaryAndRecordsCompletion() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        val saved = mutableListOf<WatchProgress>()
        val state = DramaFeedState()
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {},
            Backend(), player, autoNext = false,
            saveProgress = { progress, _, _ -> saved += progress })
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.status?.invoke(TrialStatus.READY)
            player.saved = 60000
            player.status?.invoke(TrialStatus.ENDED)
            pump(screen)
            assertTrue(state.ended)
            assertEquals(0, state.episodeIndex)
            assertTrue(saved.last().completed)
            screen.pause()
            screen.resume()
            pump(screen)
            assertEquals(0, state.episodeIndex)
            assertTrue(texts(screen).any { it.text.contains("已关闭自动下一集") })
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    private open class Backend(private val count: Int = 2) : FeedBackend {
        private val prepareCount = java.util.concurrent.atomic.AtomicInteger()
        val prepares
            get() = prepareCount.get()

        val preparedIds = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val displayedIds = java.util.concurrent.ConcurrentLinkedQueue<String>()
        var closed = false
        var recommendationReads = 0

        override fun recommendations(page: Int, cursor: RecommendationCursor): CatalogPage {
            recommendationReads++
            return catalog(DramaCategory.COMIC, page)
        }

        override fun catalog(category: DramaCategory, page: Int) =
            CatalogPage((1..count).map { Series("$it", "作品$it") }, false)

        override fun detail(series: Series) =
            Detail(series, listOf("${series.id}01", "${series.id}02"))

        override fun prepare(detail: Detail): TrialClip {
            prepareCount.incrementAndGet()
            preparedIds += detail.series.id
            return TrialClip(
                detail,
                RemoteVideo(OkHttpClient(), StreamInfo("https://example.com/video", null, "test")),
            )
        }

        override fun close() {
            closed = true
        }

        override fun noteDisplayed(series: Series, cursor: RecommendationCursor, category: DramaCategory?) {
            displayedIds += series.id
        }
    }

    private class Playback(activity: Activity, private val prefetchEnabled: Boolean = true) : TrialPlayback {
        override fun canPrefetch() = prefetchEnabled
        override val view = View(activity)
        override var status: ((TrialStatus) -> Unit)? = null
        override var onError: ((androidx.media3.common.PlaybackException) -> Unit)? = null
        override var onSoftwareOverload: (() -> Unit)? = null
        var softwareFallbackAvailable = false
        var softwareFallbacks = 0
        override fun trySoftwareFallback(clip: TrialClip, error: androidx.media3.common.PlaybackException): Boolean {
            if (!softwareFallbackAvailable) return false
            softwareFallbackAvailable = false
            softwareFallbacks++
            return true
        }
        val queued = mutableMapOf<String, TrialClip>()
        var selections = 0
        var clears = 0
        var loads = 0
        var loaded = ""
        var saved = 0L
        var playing = false
        var released = false

        override fun load(clip: TrialClip, position: Long, autoplay: Boolean) {
            loads++
            queued.clear()
            queued[clip.detail.series.id] = clip
            loaded = clip.detail.series.id
            saved = position
            playing = autoplay
        }

        override fun queue(clip: TrialClip, index: Int) {
            queued[clip.detail.series.id] = clip
        }

        override fun remove(seriesId: String) {
            queued.remove(seriesId)
        }

        override fun select(clip: TrialClip, position: Long, autoplay: Boolean): Boolean {
            if (clip.detail.series.id !in queued) return false
            selections++
            loaded = clip.detail.series.id
            saved = position
            playing = autoplay
            return true
        }

        var totalDuration = 0L
        override fun duration() = totalDuration
        override fun position() = saved

        override fun pause() {
            playing = false
        }

        override fun resume() {
            playing = true
        }

        override fun restart() {
            saved = 0
            playing = true
        }

        override fun clear() {
            clears++
            queued.clear()
            loaded = ""
            playing = false
        }

        override fun release() {
            released = true
        }
    }

    private fun get(target: Any, name: String) =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private fun pump(screen: HomeFeedScreen) {
        repeat(4) {
            if (get(screen, "pendingTrial") != null) ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
            (get(screen, "job") as? Future<*>)?.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper()
        }
    }

    private fun finishPrefetch(screen: HomeFeedScreen) {
        repeat(8) {
            val pending = get(screen, "prefetchJob") as? Future<*> ?: return
            pending.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper()
        }
        fail("首页预缓存任务未完成")
    }

    private fun texts(view: View): List<TextView> =
        if (view is ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else if (view is TextView) listOf(view) else emptyList()

    private inner class TrialRecoveryFixture(
        autoPreview: Boolean = true,
        softwareReduction: () -> Boolean = { false },
        autoQualityDowngrade: Boolean = true,
        failure: (String, Int) -> Throwable?,
    ) : java.io.Closeable {
        private val controller = Robolectric.buildActivity(Activity::class.java).setup()
        private val activity = controller.get()
        private val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
        val state = DramaFeedState()
        val player = Playback(activity)
        private val backend = object : Backend() {
            override fun lowerSoftwareQuality(clip: TrialClip) = softwareReduction()
            override fun trial(series: Series): TrialClip {
                val count = counts.computeIfAbsent(series.id) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
                failure(series.id, count)?.let { throw it }
                return super.trial(series)
            }
        }
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, backend, player, autoPreview, autoQualityDowngrade = autoQualityDowngrade)

        init {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
        }

        fun reads(id: String = "1") = counts[id]?.get() ?: 0
        fun advance(seconds: Long) {
            ShadowLooper.idleMainLooper(seconds, TimeUnit.SECONDS)
            pump(screen)
        }
        fun hasText(part: String) = texts(screen).any { it.text.contains(part) }
        fun clickStage() {
            (get(screen, "stage") as View).performClick()
            pump(screen)
        }
        /** Pause / resume the preview the way the feed's own play state does (OK now opens a playing drama). */
        fun togglePause() {
            screen.javaClass.getDeclaredMethod("toggle").apply { isAccessible = true }.invoke(screen)
            pump(screen)
        }
        override fun close() {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun rapidSwitchesOnlyPrepareTheFinalUncachedWorkAndLeavingCancelsTheDelay() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val backend = Backend(5)
        // This test isolates foreground debounce; prefetch has its own tests below.
        // Otherwise a concurrent preload of work 4 can race with the close assertion.
        val player = Playback(activity, prefetchEnabled = false)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, backend, player)
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            val stage = get(screen, "stage") as View
            repeat(2) { stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)) }
            assertEquals("3", state.current?.id)
            ShadowLooper.idleMainLooper(299, TimeUnit.MILLISECONDS)
            assertEquals(listOf("1"), backend.preparedIds.toList())
            pump(screen)
            assertEquals(listOf("1", "3"), backend.preparedIds.toList())
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            screen.close()
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertEquals(listOf("1", "3"), backend.preparedIds.toList())
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun firstInstallRegistrationEmptyResponseRecoversOnFeedWithoutAnotherDrama() {
        val previous = ContentRepository.deviceStore
        val registrations = java.util.concurrent.atomic.AtomicInteger()
        ContentRepository.deviceStore = object : PlayerDeviceStore {
            @Volatile var saved: String? = null
            override fun load() = saved
            override fun save(value: String?) { saved = value }
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val compatible = request.url.encodedPath == "/novel/player/video_model/v1/"
            val registering = request.url.encodedPath == "/service/2/device_register/"
            val optional = request.url.encodedPath in listOf("/service/2/app_alert_check/", "/reading/crypt/registerkey")
            val body = when {
                registering -> if (registrations.incrementAndGet() == 1) "" else
                    """{"device_id":"7000000000001234567","install_id":"7000000000007654321"}"""
                compatible -> """{"code":0,"data":{"101":{"video_model":{"video_list":{"video_1":{"vheight":720,"codec_type":"h264","main_url":"https://example.com/recovered.mp4"}}}}}}"""
                else -> ""
            }
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(if (registering || compatible || optional) 200 else 403).message("fixture")
                .body(okhttp3.ResponseBody.create(null, body)).build()
        }.build()
        val repository = ContentRepository(http, playbackSession = PlaybackDeviceSession())
        try {
            TrialRecoveryFixture { _, _ -> runCatching { repository.streamLadderWithCompatibility("101") }.exceptionOrNull() }.use { f ->
                assertEquals(1, registrations.get())
                assertTrue(f.hasText("2 秒后自动恢复"))
                assertFalse(f.hasText("character"))
                f.advance(2)
                assertEquals(2, registrations.get())
                assertEquals(2, f.reads())
                assertEquals("1", f.player.loaded)
                assertTrue(f.player.playing)
            }
        } finally { ContentRepository.deviceStore = previous }
    }

    @Test
    fun emptyTrialAutomaticallyRecoversTwiceWithoutManualClicks() {
        TrialRecoveryFixture { _, count -> if (count <= 2) EmptyPlaybackResponseException() else null }.use { f ->
            assertEquals(1, f.reads())
            assertTrue(f.hasText("2 秒后自动恢复 1/2"))
            assertEquals("", f.player.loaded)
            f.advance(2)
            assertEquals(2, f.reads())
            assertTrue(f.hasText("5 秒后自动恢复 2/2"))
            f.advance(5)
            assertEquals(3, f.reads())
            assertEquals("1", f.player.loaded)
            assertTrue(f.player.playing)
            f.advance(20)
            assertEquals(3, f.reads())
        }
    }

    @Test
    fun persistentEmptyTrialStopsAfterTwoRecoveriesAndManualRetryStartsNewBudget() {
        TrialRecoveryFixture { _, _ -> EmptyPlaybackResponseException("G:b=200/0B/h2") }.use { f ->
            f.advance(2)
            f.advance(5)
            assertEquals(3, f.reads())
            assertTrue(f.hasText("播放恢复未成功"))
            assertFalse(f.hasText("G:b=200/0B/h2"))
            f.advance(60)
            assertEquals(3, f.reads())
            f.clickStage()
            assertEquals(4, f.reads())
            assertTrue(f.hasText("自动恢复 1/2"))
        }
    }

    @Test
    fun bothEmptyModelsWaitForNativePlaybackPastTheInitialDeadline() {
        TrialRecoveryFixture { _, count ->
            EmptyPlaybackResponseException("stage=mobile-model", allPlaybackModelsEmpty = true).takeIf { count <= 3 }
        }.use { fixture ->
            fixture.advance(2)
            fixture.advance(5)
            assertEquals(3, fixture.reads())
            assertTrue(fixture.hasText("15 秒后自动恢复 3/7"))
            fixture.advance(14)
            assertEquals(3, fixture.reads())
            fixture.advance(1)
            assertEquals(4, fixture.reads())
            assertEquals("1", fixture.player.loaded)
            assertTrue(fixture.player.playing)
        }
    }

    @Test
    fun switchingWorksCancelsPendingTrialRecovery() {
        TrialRecoveryFixture { id, _ -> if (id == "1") EmptyPlaybackResponseException() else null }.use { f ->
            f.screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            pump(f.screen)
            assertEquals("2", f.player.loaded)
            f.advance(20)
            assertEquals(1, f.reads("1"))
            assertEquals(1, f.reads("2"))
        }
    }

    @Test
    fun pausingAndClosingCancelTrialRecoveryAndResumingGetsNewBudget() {
        TrialRecoveryFixture { _, _ -> EmptyPlaybackResponseException() }.use { f ->
            f.screen.pause()
            f.advance(20)
            assertEquals(1, f.reads())
            f.screen.resume()
            pump(f.screen)
            assertEquals(2, f.reads())
            assertTrue(f.hasText("自动恢复 1/2"))
            f.screen.close()
            f.advance(20)
            assertEquals(2, f.reads())
        }
    }

    @Test
    fun recoveredTrialHonorsDisabledAutoplay() {
        TrialRecoveryFixture(autoPreview = false) { _, count -> if (count == 1) EmptyPlaybackResponseException() else null }.use { f ->
            f.advance(2)
            assertEquals("1", f.player.loaded)
            assertFalse(f.player.playing)
            assertTrue((get(f.screen, "stage") as View).contentDescription.contains("确定播放"))
        }
    }

    @Test
    fun immediateManualRetryCancelsOldCountdown() {
        TrialRecoveryFixture { _, count -> if (count == 1) EmptyPlaybackResponseException() else null }.use { f ->
            f.clickStage()
            assertEquals("1", f.player.loaded)
            f.advance(20)
            assertEquals(2, f.reads())
        }
    }

    @Test
    fun nonEmptyResponseErrorsDoNotTriggerTrialRecovery() {
        TrialRecoveryFixture { _, _ -> ContentHttpException(403) }.use { f ->
            f.advance(20)
            assertEquals(1, f.reads())
            assertFalse(f.hasText("自动恢复"))
            assertTrue((get(f.screen, "stage") as View).contentDescription.contains("重试播放"))
        }
    }

    @Test
    fun disabledAutoplayStaysPausedAcrossSwitchesButAllowsManualPlay() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val prefetchEntered = java.util.concurrent.CountDownLatch(1)
        val finishPreload = java.util.concurrent.CountDownLatch(1)
        val backend = object : Backend() {
            override fun preload(series: Series): TrialClip {
                if (series.id == "2") {
                    prefetchEntered.countDown()
                    check(finishPreload.await(5, TimeUnit.SECONDS))
                }
                return super.preload(series)
            }
        }
        val state = DramaFeedState()
        val playback = Playback(activity)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, backend, playback, autoPreview = false)
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertFalse(playback.playing)
            (get(screen, "stage") as View).performClick()
            assertTrue(playback.playing)
            screen.pause()
            screen.resume()
            assertTrue(playback.playing)
            // 用闸门固定 CI 中的时序：切换作品时，第二部作品仍在后台预加载。
            ShadowLooper.idleMainLooper(2250, TimeUnit.MILLISECONDS)
            assertTrue(prefetchEntered.await(5, TimeUnit.SECONDS))
            screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            assertEquals("2", state.current?.id)
            finishPreload.countDown()
            // pump 只等待前台 job；晋升的预加载由 prefetchJob 交付，必须单独等待。
            finishPrefetch(screen)
            pump(screen)
            assertEquals("2", playback.loaded)
            assertFalse(playback.playing)
            screen.pause()
            screen.resume()
            assertFalse(playback.playing)
        } finally {
            finishPreload.countDown()
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun refreshAfterExhaustionStartsFreshInsteadOfReusingStuckCursor() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        state.recommendationCursor.restore("""{"session":"stuck","offset":500,"seen":["1"]}""")
        var reset = false
        val backend = object : Backend() {
            override fun resetRecommendations(category: DramaCategory?) {
                assertNull(category)
                reset = true
            }
            override fun recommendations(page: Int, cursor: RecommendationCursor): CatalogPage {
                if (org.json.JSONObject(cursor.snapshot()).optString("session").isNotBlank())
                    throw NoNewRecommendationsException()
                val seen = org.json.JSONObject(cursor.snapshot()).getJSONArray("seen")
                assertEquals("1", seen.getString(0))
                return CatalogPage(listOf(Series("2", "新作品")), false)
            }
        }
        val player = Playback(activity)
        val screen = HomeFeedScreen(activity, state, listOf(TextView(activity)), {}, backend, player)
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertTrue(texts(screen).any { it.text.contains("推荐接口未返回新作品") })
            texts(screen).first { it.text == "换一批" }.performClick()
            pump(screen)
            assertTrue(reset)
            assertEquals("2", player.loaded)
            assertEquals(0, org.json.JSONObject(state.recommendationCursor.snapshot()).optInt("offset"))
        } finally { screen.close(); controller.pause().stop().destroy() }
    }

    @Test
    fun transportCleanupRunsOffUiThreadAndOnlyOnce() {
        val finished = java.util.concurrent.CountDownLatch(1)
        val shutdowns = java.util.concurrent.atomic.AtomicInteger()
        var cleanupThread: Thread? = null
        val executor =
            object :
                java.util.concurrent.ThreadPoolExecutor(
                    0,
                    1,
                    1,
                    TimeUnit.SECONDS,
                    java.util.concurrent.LinkedBlockingQueue<Runnable>(),
                ) {
                override fun shutdown() {
                    cleanupThread = Thread.currentThread()
                    shutdowns.incrementAndGet()
                    super.shutdown()
                    finished.countDown()
                }
            }
        val http = OkHttpClient.Builder().dispatcher(okhttp3.Dispatcher(executor)).build()
        val backend = PublicFeedBackend(720, http)
        val ui = Thread.currentThread()
        backend.close()
        backend.close()
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertNotSame(ui, cleanupThread)
        assertEquals(1, shutdowns.get())
    }

    @Test
    fun remoteSwitchesWorksAndCompletionDoesNotAdvance() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val backend = Backend()
        val player = Playback(activity)
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                {},
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertEquals("1", player.loaded)
            assertTrue(player.playing)
            // 可以提前读取推荐元数据，但此时只准备当前作品的视频。
            assertEquals(1, backend.prepares)
            val stage = get(screen, "stage") as View
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            pump(screen)
            assertEquals("2", player.loaded)
            player.status?.invoke(TrialStatus.ENDED)
            assertEquals("2", state.current?.id)
            assertTrue(state.ended)
            player.status?.invoke(TrialStatus.ENDED)
            pump(screen)
            assertEquals("2", state.current?.id)
            assertEquals(1, state.episodeIndex)
            assertEquals("202", (get(screen, "clip") as TrialClip).episodeId)
            assertTrue(player.playing)
            assertFalse(state.ended)
            player.status?.invoke(TrialStatus.ENDED)
            pump(screen)
            assertTrue(state.ended)
            assertEquals(1, state.episodeIndex)
            assertFalse(screen.back())
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            pump(screen)
            assertEquals("1", state.current?.id)
            assertEquals(0, state.episodeIndex)
            assertEquals("101", (get(screen, "clip") as TrialClip).episodeId)
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
        assertTrue(player.released)
        assertTrue(backend.closed)
    }

    @Test
    fun primaryMetadataCooldownDefersNewPreloadsWhileTheCurrentClipPlays() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        var deferred = true
        val backend = object : Backend() {
            override fun shouldDeferPlaybackPrefetch(): Boolean = deferred
        }
        val player = Playback(activity)
        val screen = HomeFeedScreen(activity, DramaFeedState(), listOf(TextView(activity)), {},
            backend, player)
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertEquals(listOf("1"), backend.preparedIds.toList())
            assertTrue(player.playing)

            deferred = false
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            finishPrefetch(screen)
            assertEquals(listOf("1", "2"), backend.preparedIds.toList())
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun progressivelyPrebuffersThreeWorksAndReusesCachedNextAndPrevious() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val backend = Backend(6)
        val player = Playback(activity)
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                {},
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertEquals(1, backend.prepares)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(499, TimeUnit.MILLISECONDS)
            assertEquals(1, backend.prepares)
            ShadowLooper.idleMainLooper(251, TimeUnit.MILLISECONDS)
            finishPrefetch(screen)
            assertEquals(2, backend.prepares)
            assertEquals(setOf("2"), (get(screen, "cachedTrials") as Map<*, *>).keys)
            ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS)
            finishPrefetch(screen)
            assertEquals(setOf("2", "3"), (get(screen, "cachedTrials") as Map<*, *>).keys)
            ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS)
            finishPrefetch(screen)
            assertEquals(4, backend.prepares)
            assertEquals(setOf("2", "3", "4"), (get(screen, "cachedTrials") as Map<*, *>).keys)
            val clears = player.clears
            val loads = player.loads
            val stage = get(screen, "stage") as View
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            pump(screen)
            assertEquals("2", player.loaded)
            assertEquals(4, backend.prepares)
            assertEquals(clears, player.clears)
            assertEquals(loads, player.loads)
            assertEquals(1, player.selections)
            assertTrue("预加载直切也必须记录当前展示作品", "2" in backend.displayedIds)
            stage.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            pump(screen)
            assertEquals("1", player.loaded)
            assertEquals(4, backend.prepares)
            assertEquals(clears, player.clears)
            assertEquals(loads, player.loads)
            assertEquals(2, player.selections)
            screen.close()
            assertTrue((get(screen, "cachedTrials") as Map<*, *>).isEmpty())
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun switchingToInFlightPreloadDoesNotCancelOrResolveItTwice() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val backend =
            object : Backend(5) {
                override fun preload(series: Series): TrialClip {
                    if (series.id == "2") {
                        entered.countDown()
                        check(finish.await(5, TimeUnit.SECONDS))
                    }
                    return super.preload(series)
                }
            }
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        val state = DramaFeedState()
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                {},
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(2250, TimeUnit.MILLISECONDS)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val pending = get(screen, "prefetchJob") as Future<*>
            (get(screen, "stage") as View).dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
            )
            assertEquals("2", state.current?.id)
            assertFalse(pending.isCancelled)
            assertEquals(1, backend.prepares)
            finish.countDown()
            finishPrefetch(screen)
            pump(screen)
            assertEquals("2", player.loaded)
            assertEquals(1, backend.preparedIds.count { it == "2" })
            assertTrue(player.playing)
        } finally {
            finish.countDown()
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun promotedPreloadFailureFallsBackToForegroundRequest() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val backend =
            object : Backend(3) {
                override fun preload(series: Series): TrialClip {
                    if (series.id == "2") {
                        entered.countDown()
                        check(finish.await(5, TimeUnit.SECONDS))
                        throw java.io.IOException("预加载失败")
                    }
                    return super.preload(series)
                }
            }
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val player = Playback(activity)
        val screen =
            HomeFeedScreen(
                activity,
                DramaFeedState(),
                listOf(TextView(activity)),
                {},
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.status?.invoke(TrialStatus.READY)
            ShadowLooper.idleMainLooper(2250, TimeUnit.MILLISECONDS)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            (get(screen, "stage") as View).dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
            )
            finish.countDown()
            finishPrefetch(screen)
            pump(screen)
            assertEquals("2", player.loaded)
            assertTrue(player.playing)
            assertEquals(1, backend.preparedIds.count { it == "2" })
        } finally {
            finish.countDown()
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun recommendationRefreshRemainsSeparateFromCategoryBrowsing() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val backend = Backend(10)
        val player = Playback(activity)
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                {},
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            assertTrue(state.recommendation)
            assertEquals(1, backend.recommendationReads)
            texts(screen).first { it.text == "真人剧" }.performClick()
            pump(screen)
            assertFalse(state.recommendation)
            assertEquals(1, backend.recommendationReads)
            texts(screen).first { it.text == "推荐" }.performClick()
            pump(screen)
            assertTrue(state.recommendation)
            assertEquals(1, backend.recommendationReads)
            player.saved = 1200
            texts(screen).first { it.text == "换一批" }.performClick()
            pump(screen)
            assertEquals(2, backend.recommendationReads)
            assertEquals(0L, player.saved)
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun openingFullSeriesAndReturningRestoresTrialPosition() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val backend = Backend()
        val player = Playback(activity)
        var watched = ""
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                { watched = it.id },
                backend,
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.saved = 12345
            (get(screen, "stage") as View).performClick()
            assertEquals("1", watched)
            assertEquals(12345L, state.position)
            assertFalse(player.playing)
            screen.resume()
            assertTrue(player.playing)
            screen.close()
            val nextPlayer = Playback(activity)
            val next =
                HomeFeedScreen(
                    activity,
                    state,
                    listOf(TextView(activity)),
                    {},
                    Backend(),
                    nextPlayer,
                )
            try {
                activity.setContentView(next)
                next.start(true, false)
                pump(next)
                assertEquals(12345L, nextPlayer.saved)
            } finally {
                next.close()
            }
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun lifecyclePauseAndTypeSwitchStopPreviousTrial() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val state = DramaFeedState()
        val player = Playback(activity)
        val screen =
            HomeFeedScreen(
                activity,
                state,
                listOf(TextView(activity)),
                {},
                Backend(),
                player,
            )
        try {
            activity.setContentView(screen)
            screen.start(true, false)
            pump(screen)
            player.saved = 456
            screen.pause()
            assertFalse(player.playing)
            assertEquals(456L, state.position)
            screen.resume()
            assertTrue(player.playing)
            val comic = texts(screen).first { it.text == "漫剧" }
            val real = texts(screen).first { it.text == "真人剧" }
            val recommended = texts(screen).first { it.text == "推荐" }
            assertTrue(recommended.isSelected)
            assertFalse(comic.isSelected)
            assertFalse(real.isSelected)
            // resume 会启动其他作品的后台准备；仅统计当前播放器重载，
            // 避免后台任务的完成时机影响重复选择分类的断言。
            val loadsBefore = player.loads
            recommended.performClick()
            pump(screen)
            assertEquals(loadsBefore, player.loads)
            finishPrefetch(screen)
            assertEquals("1", player.loaded)
            assertEquals(456L, player.saved)
            real.performClick()
            pump(screen)
            assertTrue(real.isSelected)
            assertFalse(comic.isSelected)
            assertEquals(DramaCategory.REAL, state.category)
            assertEquals(0L, player.saved)
            comic.performClick()
            pump(screen)
            assertEquals(DramaCategory.COMIC, state.category)
            assertTrue(comic.isSelected)
            assertFalse(real.isSelected)
        } finally {
            screen.close()
            controller.pause().stop().destroy()
        }
    }
}
