// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.TextView
import com.hongguotv.core.Series
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-mdpi")
class HomeSpotlightTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    private fun spotlight(opened: MutableList<Pair<HeroTarget, Boolean>> = mutableListOf()) =
        HomeSpotlight(activity, { _, _ -> }) { target, resume -> opened += target to resume }

    private fun descendants(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    private fun layers(drawable: Drawable?): List<Drawable> = when (drawable) {
        null -> emptyList()
        is LayerDrawable -> (0 until drawable.numberOfLayers).flatMap { layers(drawable.getDrawable(it)) }
        else -> listOf(drawable)
    }

    private fun backdropDrawables(hero: HomeSpotlight): List<Drawable> =
        (0 until hero.backdrop.childCount).flatMap { layers(hero.backdrop.getChildAt(it).background) }

    private val resumeSeries = Series("s1", "灵葫仙缘", cover = "https://example.invalid/a.jpg", badge = "237 集", tags = "玄幻")
    private val resumeEntry = HomeScreen.Entry(resumeSeries, "第 4 集 · 00:13", resume = true, progress = 30)

    @Test fun heroShowsShelfEyebrowAndResumeLabel() {
        val hero = spotlight()
        hero.show(HeroTarget(resumeSeries, "接着看", resumeEntry), null)
        assertEquals("接着看", hero.eyebrow.text.toString())
        assertEquals(TvStyle.accent, hero.eyebrow.currentTextColor)
        assertEquals("灵葫仙缘", hero.title.text.toString())
        assertEquals("▶ 继续观看", hero.play.text.toString())
        assertEquals("查看详情", hero.detail.text.toString())
    }

    @Test fun heroWithoutProgressOffersPlay() {
        val hero = spotlight()
        hero.show(HeroTarget(Series("h1", "热播剧", badge = "全 60 集"), "热门发现", null), null)
        assertEquals("热门发现", hero.eyebrow.text.toString())
        assertEquals("▶ 播放", hero.play.text.toString())
        assertEquals("查看详情", hero.detail.text.toString())
    }

    @Test fun emptyCoverClearsThePreviousBackdrop() {
        val hero = spotlight()
        val bitmap = Bitmap.createBitmap(48, 68, Bitmap.Config.ARGB_8888)
        hero.show(HeroTarget(resumeSeries, "接着看", resumeEntry), bitmap)
        advance(250)
        assertTrue(backdropDrawables(hero).any { it is BitmapDrawable })
        hero.show(HeroTarget(Series("b", "无封面", cover = ""), "热门发现", null), null)
        advance(250)
        assertEquals("无封面", hero.title.text.toString())
        assertEquals("Only one backdrop layer remains after the crossfade", 1, hero.backdrop.childCount)
        assertFalse("Old blur must not linger", backdropDrawables(hero).any { it is BitmapDrawable })
        assertTrue("Gradients stay as the plain fallback", backdropDrawables(hero).isNotEmpty())
    }

    @Test fun heroReservesHeightBeforeContentArrives() {
        val hero = spotlight()
        assertTrue(hero.layoutParams.height > 0)
        assertEquals((activity.resources.displayMetrics.heightPixels * .55f).toInt(), hero.layoutParams.height)
        assertTrue("A plain gradient backdrop is there from the start", backdropDrawables(hero).isNotEmpty())
    }

    @Test fun showTextSwitchesCopyAtOnceAndKeepsTheOldBackdropUntilTheBlurArrives() {
        val hero = spotlight()
        val bitmap = Bitmap.createBitmap(48, 68, Bitmap.Config.ARGB_8888)
        hero.show(HeroTarget(resumeSeries, "接着看", resumeEntry), bitmap)
        advance(250)
        val next = HeroTarget(Series("n", "下一部", cover = "https://example.invalid/n.jpg", tags = "都市"), "热门发现", null)
        hero.showText(next)
        assertEquals("下一部", hero.title.text.toString())
        assertEquals("热门发现", hero.eyebrow.text.toString())
        assertEquals("▶ 播放", hero.play.text.toString())
        assertTrue("Backdrop waits for the new blur", backdropDrawables(hero).any { it is BitmapDrawable })
        val blurred = Bitmap.createBitmap(48, 68, Bitmap.Config.ARGB_8888)
        hero.show(next, blurred)
        advance(250)
        assertEquals(1, hero.backdrop.childCount)
        assertSame(blurred, backdropDrawables(hero).filterIsInstance<BitmapDrawable>().single().bitmap)
    }

    @Test fun showingTheSameBackdropAgainDoesNotStackLayers() {
        val hero = spotlight()
        val target = HeroTarget(Series("n", "无封面"), "热门发现", null)
        hero.showText(target)
        hero.show(target, null)
        hero.show(target, null)
        advance(250)
        assertEquals(1, hero.backdrop.childCount)
    }

    @Test fun metaUsesOnlyCardData() {
        assertEquals("第 4 集 · 00:13 · 玄幻 · 237 集", HomeSpotlight.meta(HeroTarget(resumeSeries, "接着看", resumeEntry)))
        val hot = Series("h", "热播", badge = "全 60 集", tags = "古装·逆袭")
        assertEquals("古装 · 逆袭 · 全 60 集", HomeSpotlight.meta(HeroTarget(hot, "热门发现", HomeScreen.Entry(hot, "全 60 集"))))
        val later = Series("l", "稍后", tags = "都市")
        assertEquals("都市", HomeSpotlight.meta(HeroTarget(later, "稍后看", HomeScreen.Entry(later, "稍后看 · 长按管理"))))
    }

    @Test fun buttonsOpenTheShownSeriesAndPaintFocusedTextOnFocusColor() {
        val opened = mutableListOf<Pair<HeroTarget, Boolean>>()
        val hero = spotlight(opened)
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(hero)
        val target = HeroTarget(resumeSeries, "接着看", resumeEntry)
        hero.show(target, null)
        hero.play.requestFocus()
        assertEquals(TvStyle.onFocus, hero.play.currentTextColor)
        assertEquals(TvStyle.text, hero.detail.currentTextColor)
        hero.play.performClick()
        hero.detail.requestFocus()
        assertEquals(TvStyle.text, hero.play.currentTextColor)
        hero.detail.performClick()
        assertEquals(listOf(target to true, target to false), opened)
    }

    private fun home(selected: (com.hongguotv.core.Series, String, String, HomeScreen.Entry?) -> Unit = { _, _, _, _ -> }): HomeScreen {
        val top = TextView(activity).apply { id = View.generateViewId(); isFocusable = true }
        val home = HomeScreen(activity, top, { _, _ -> }, selected, { _, _ -> }, { _, _ -> }, {})
        activity.setContentView(home)
        home.render(
            listOf(
                HomeScreen.Shelf("resume", "接着看", listOf(resumeEntry)),
                HomeScreen.Shelf("hot", "热门发现", (1..4).map { HomeScreen.Entry(Series("h$it", "热 $it"), "全 $it 集") }),
            ),
            "", false, null,
        )
        home.measure(View.MeasureSpec.makeMeasureSpec(848, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
        home.layout(0, 0, 848, 540)
        advance(50)
        return home
    }

    @Test fun posterRowsDoNotClipScaledCards() {
        val home = home()
        val density = activity.resources.displayMetrics.density
        val rows = descendants(home).filterIsInstance<HorizontalScrollView>()
        assertEquals(2, rows.size)
        rows.forEach { row ->
            val line = row.getChildAt(0) as ViewGroup
            for (container in listOf(row, line)) {
                assertFalse(container.clipChildren)
                assertFalse(container.clipToPadding)
            }
            assertTrue(row.paddingLeft >= 120 * density * .04f)
            assertTrue(row.paddingRight >= 120 * density * .04f)
            assertTrue("Room above for the 1.08x poster", row.paddingTop >= 170 * density * .04f)
        }
    }

    @Test fun posterCardsAreFixedSizeWithTwoCaptionLines() {
        val home = home()
        val density = activity.resources.displayMetrics.density
        val card = home.findViewWithTag<ViewGroup>("resume:s1")
        val poster = card.getChildAt(0)
        assertEquals((120 * density).toInt(), poster.width)
        assertEquals((170 * density).toInt(), poster.height)
        val captions = descendants(card).filterIsInstance<TextView>()
        assertEquals(listOf("灵葫仙缘", "第 4 集 · 00:13"), captions.map { it.text.toString() })
        assertEquals(12.5f, captions[0].textSize / activity.resources.displayMetrics.scaledDensity, .01f)
        assertEquals(11.5f, captions[1].textSize / activity.resources.displayMetrics.scaledDensity, .01f)
        assertEquals(TvStyle.tertiary, captions[1].currentTextColor)
        assertTrue(captions.all { it.maxLines == 1 })
        val progress = descendants(card).filterIsInstance<android.widget.ProgressBar>().single()
        assertEquals(View.VISIBLE, progress.visibility)
        assertSame("Progress sits inside the poster", poster, progress.parent)
        val hot = home.findViewWithTag<ViewGroup>("hot:h1")
        assertNotEquals(View.VISIBLE, descendants(hot).filterIsInstance<android.widget.ProgressBar>().single().visibility)
    }

    @Test fun focusedPosterReportsShelfAndEntryAndDrawsACachedRing() {
        val seen = mutableListOf<List<Any?>>()
        val home = home { series, label, shelf, entry -> seen += listOf(series.id, label, shelf, entry) }
        val card = home.findViewWithTag<ViewGroup>("hot:h2")
        val poster = card.getChildAt(0) as FrameLayout
        assertNull(poster.foreground)
        card.requestFocus()
        assertEquals(listOf("h2", "全 2 集", "热门发现", HomeScreen.Entry(Series("h2", "热 2"), "全 2 集")), seen.last())
        val ring = poster.foreground
        assertNotNull("Focus ring is drawn over the artwork", ring)
        assertNull("Poster cards keep no focus fill", card.background)
        home.findViewWithTag<View>("hot:h3").requestFocus()
        assertNull(poster.foreground)
        card.requestFocus()
        assertSame("The ring drawable is reused, not rebuilt per key press", ring, poster.foreground)
    }

    @Test fun artworkLoaderExposesAnAlreadyDecodedCover() {
        val loader = ArtworkLoader(activity)
        try {
            val source = Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888)
            val bytes = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val url = "https://example.invalid/peek.png"
            ArtworkCache(File(activity.applicationContext.cacheDir, "artwork-v1")).put(url, bytes)
            assertNull(loader.cached(url))
            val view = android.widget.ImageView(activity)
            activity.setContentView(FrameLayout(activity).apply { addView(view, FrameLayout.LayoutParams(30, 40)) })
            activity.window.decorView.apply {
                measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
                layout(0, 0, 960, 540)
            }
            loader.load(view, url, ArtworkLoader.PRIORITY_FOCUSED)
            val deadline = System.currentTimeMillis() + 5_000
            while (view.drawable == null && System.currentTimeMillis() < deadline) { Thread.sleep(20); advance(10) }
            assertNotNull(loader.cached(url))
            assertNull(loader.cached("https://example.invalid/other.png"))
            val small = loader.decodeCached(url, 15, 20)
            assertNotNull("Disk-cached bytes decode without a view", small)
            assertNotEquals(Bitmap.Config.HARDWARE, small!!.config)
        } finally { loader.close() }
    }

    private fun field(target: Any, name: String): Any? =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private fun setField(target: Any, name: String, value: Any?) =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)

    @Test fun mainHomeHeroFollowsPosterFocusButNotItsOwnButtons() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = controller.get()
        try {
            val library = field(main, "library") as Library
            (field(library, "loader") as java.util.concurrent.ExecutorService).submit {}.get(5, TimeUnit.SECONDS)
            advance(1)
            setField(main, "tab", 0)
            setField(main, "catalog", listOf(Series("hot1", "精选作品", tags = "都市"), Series("hot2", "第二部")))
            MainActivity::class.java.getDeclaredMethod("showCatalog", Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, false, false, false)
            val decor = main.window.decorView
            decor.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, 960, 540)
            advance(10)
            val hero = descendants(decor).filterIsInstance<HomeSpotlight>().single()
            assertEquals("Initial hero = first row's first series, shown without waiting", "精选作品", hero.title.text.toString())
            assertEquals("热门发现", hero.eyebrow.text.toString())
            assertTrue("Without history focus starts on the first poster", decor.findViewWithTag<View>("hot:hot1").hasFocus())
            assertEquals(View.VISIBLE, hero.visibility)
            val shell = field(main, "catalogShell") as CatalogShell
            assertEquals("Hero bleeds over the shell body's side padding", shell.body.width, hero.width)
            val at = IntArray(2).also(hero::getLocationInWindow)
            val bodyAt = IntArray(2).also(shell.body::getLocationInWindow)
            assertEquals(bodyAt[0], at[0])
            val shelves = descendants(field(main, "homeScreen") as View).filterIsInstance<android.widget.ScrollView>().single()
            assertEquals("…and its top padding (metrics may scroll it a little in tests)", bodyAt[1], at[1] + shelves.scrollY)
            assertFalse(shell.body.clipToPadding)

            decor.findViewWithTag<View>("hot:hot2").requestFocus()
            advance(100)
            assertEquals("Debounced: no switch before 250ms", "精选作品", hero.title.text.toString())
            advance(200)
            assertEquals("第二部", hero.title.text.toString())
            assertEquals("热门发现", hero.eyebrow.text.toString())
            assertEquals("▶ 播放", hero.play.text.toString())

            hero.play.requestFocus()
            advance(400)
            assertEquals("Up into the hero keeps the last series", "第二部", hero.title.text.toString())
            assertNotNull(field(main, "heroController"))
            MainActivity::class.java.getDeclaredMethod("releaseCatalogViews").apply { isAccessible = true }.invoke(main)
            assertNull("Leaving the page disposes the controller", field(main, "heroController"))
            assertTrue("Leaving restores the shell's padding clip explicitly", shell.body.clipToPadding)
            shell.body.getChildAt(0)?.let { page ->
                val lp = page.layoutParams as ViewGroup.MarginLayoutParams
                assertEquals(listOf(0, 0, 0, 0), listOf(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin))
            }
            shell.body.removeAllViews()
            assertTrue("Other pages get the shell's padding clip back", shell.body.clipToPadding)
        } finally { controller.destroy() }
    }

    /** Accepts connections and never answers: any network use would hang until a timeout. */
    private fun stalledServer() = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))

    @Test fun cachedDecodeNeverGoesToTheNetwork() {
        val loader = ArtworkLoader(activity)
        stalledServer().use { server ->
            server.soTimeout = 1
            try {
                val url = "http://127.0.0.1:${server.localPort}/never.png"
                val started = System.nanoTime()
                assertNull(loader.decodeCached(url, 150, 214))
                assertTrue("A miss returns at once", System.nanoTime() - started < 1_000_000_000L)
                val connected = try { server.accept().close(); true } catch (_: java.net.SocketTimeoutException) { false }
                assertFalse("No request was made for an uncached cover", connected)
            } finally { loader.close() }
        }
    }

    private class Recorder : HeroLoad {
        var result: Bitmap? = null
        var missed = false
        var finished = false
        override fun done(bitmap: Bitmap?) { result = bitmap; finished = true }
        override fun miss() { missed = true; finished = true }
    }

    @Test fun aStalledOrMissingCoverDoesNotDelayTheNextHeroBlur() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = controller.get()
        stalledServer().use { server ->
            try {
                val hero = HomeSpotlight(main, { _, _ -> }) { _, _ -> }
                val load = MainActivity::class.java.getDeclaredMethod("loadHeroBackdrop",
                    HomeSpotlight::class.java, HeroTarget::class.java, HeroLoad::class.java).apply { isAccessible = true }
                val source = Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888)
                val bytes = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                val cachedUrl = "https://example.invalid/hero-b.png"
                ArtworkCache(File(main.applicationContext.cacheDir, "artwork-v1")).put(cachedUrl, bytes)
                val a = HeroTarget(Series("a", "未缓存", cover = "http://127.0.0.1:${server.localPort}/slow.png"), "热门发现", null)
                val b = HeroTarget(Series("b", "已缓存", cover = cachedUrl), "热门发现", null)
                val ra = Recorder(); val rb = Recorder()
                load.invoke(main, hero, a, ra)
                load.invoke(main, hero, b, rb)
                val deadline = System.currentTimeMillis() + 3_000
                while (!(ra.finished && rb.finished) && System.currentTimeMillis() < deadline) { Thread.sleep(10); advance(10) }
                assertTrue("An uncached cover reports a cache miss, not a final 'no blur'", ra.missed)
                assertNull(ra.result)
                assertNotNull("The next blur is not stuck behind a download", rb.result)
                assertFalse(rb.missed)
                assertEquals("已缓存", hero.title.text.toString())
                val empty = Recorder()
                load.invoke(main, hero, HeroTarget(Series("c", "无封面", cover = ""), "热门发现", null), empty)
                assertTrue("An empty cover is final", empty.finished && !empty.missed && empty.result == null)
            } finally { controller.destroy() }
        }
    }

    @Test fun heroReportsWhenItsOwnCoverHasLoaded() {
        val hero = spotlight()
        val reported = mutableListOf<HeroTarget>()
        hero.onCoverShown = { reported += it }
        val target = HeroTarget(resumeSeries, "接着看", resumeEntry)
        hero.showText(target)
        hero.image.setImageDrawable(null)
        assertTrue("Clearing the image is not a load", reported.isEmpty())
        hero.image.setImageBitmap(Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888))
        assertEquals(listOf(target), reported)
    }

    private fun idleHeroWorker(main: MainActivity) {
        (field(main, "heroWorker") as java.util.concurrent.ExecutorService).submit {}.get(5, TimeUnit.SECONDS)
        advance(10)
    }

    @Test fun homeHeroBlurAppearsOnceItsUncachedCoverFinishesLoading() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = controller.get()
        try {
            val library = field(main, "library") as Library
            (field(library, "loader") as java.util.concurrent.ExecutorService).submit {}.get(5, TimeUnit.SECONDS)
            advance(1)
            val url = "https://example.invalid/late-hero.png"
            setField(main, "tab", 0)
            setField(main, "catalog", listOf(Series("late1", "封面未缓存", cover = url), Series("late2", "第二部")))
            MainActivity::class.java.getDeclaredMethod("showCatalog", Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, false, false, false)
            val decor = main.window.decorView
            decor.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, 960, 540)
            advance(300)
            idleHeroWorker(main)
            val hero = descendants(decor).filterIsInstance<HomeSpotlight>().single()
            assertEquals("封面未缓存", hero.title.text.toString())
            assertFalse("Cover not cached yet: gradients only", backdropDrawables(hero).any { it is BitmapDrawable })
            // The hero's own cover download finishes: bytes on disk, image set on the view.
            val source = Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888)
            val bytes = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            ArtworkCache(File(main.applicationContext.cacheDir, "artwork-v1")).put(url, bytes)
            hero.image.setImageBitmap(source)
            idleHeroWorker(main)
            advance(250)
            assertTrue("The blur is requested again and fades in", backdropDrawables(hero).any { it is BitmapDrawable })
        } finally { controller.destroy() }
    }
}
