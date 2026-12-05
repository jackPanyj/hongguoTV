package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DetailLayoutTest {
    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun fill(view: android.view.View): Int =
        (view.background as GradientDrawable).color!!.defaultColor

    @Test fun segmentedControlMarksCurrentSegment() {
        val activity = activity()
        var picked = -1
        val control = segmentedControl(activity, listOf("1–20", "21–40", "41–60"), 1, { picked = it }, null)
        activity.setContentView(control)
        val segments = (0..2).map { control.findViewWithTag<TextView>("segment-$it") }
        assertEquals(Color.argb(56, 255, 255, 255), fill(segments[1]))
        assertEquals(Color.TRANSPARENT, fill(segments[0]))
        assertEquals(Color.TRANSPARENT, fill(segments[2]))
        assertTrue(segments[1].isSelected)
        segments[2].performClick()
        assertEquals(2, picked)
    }

    @Test fun favoriteGlyphReflectsState() {
        assertEquals("✓", favoriteGlyph(true))
        assertEquals("＋", favoriteGlyph(false))
    }

    private fun marker(tile: TextView): Pair<String, Int> {
        val text = tile.text as Spanned
        val newline = text.indexOf('\n')
        assertTrue("tile ${tile.text} has a marker line", newline > 0)
        val size = text.getSpans(newline + 1, text.length, RelativeSizeSpan::class.java).single()
        assertEquals(9.5f, tile.textSize / tile.resources.displayMetrics.scaledDensity * size.sizeChange, .01f)
        val color = text.getSpans(newline + 1, text.length, ForegroundColorSpan::class.java).single()
        return text.substring(newline + 1) to color.foregroundColor
    }

    private fun selector(activity: Activity, current: Int, lastWatched: Int, completed: Boolean) =
        EpisodeSelectorView(
            activity, 12, current, 0, lastWatched, completed,
            onGroup = {}, onJump = { _, _ -> }, onSelect = {},
        ).also { activity.setContentView(it) }

    private fun layout(view: android.view.View, widthDp: Int) {
        val px = (widthDp * view.resources.displayMetrics.density).toInt()
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, px, view.measuredHeight)
    }

    /** Right edge of [child] in [ancestor]'s coordinates. */
    private fun rightIn(child: android.view.View, ancestor: android.view.View): Int {
        var x = child.right
        var parent = child.parent as android.view.View
        while (parent !== ancestor) { x += parent.left; parent = parent.parent as android.view.View }
        return x
    }

    @Test fun narrowScreenShrinksTilesInsteadOfClippingTheLastColumn() {
        val activity = activity()
        val density = activity.resources.displayMetrics.density
        val selector = EpisodeSelectorView(activity, 20, 0, 0, null, false, onGroup = {}, onJump = { _, _ -> }, onSelect = {})
        layout(selector, 760)
        val last = selector.episodes[9]
        assertTrue("last tile right ${rightIn(last, selector)} within ${selector.width}", rightIn(last, selector) <= selector.width)
        assertTrue(last.width < (74 * density).toInt())
        assertTrue(last.width > 0)
        // Second row lines up with the first.
        assertEquals(selector.episodes[0].width, selector.episodes[10].width)
    }

    private fun assertPlayerPanelReadable(activity: Activity) {
        val selector = EpisodeSelectorView(activity, 45, 3, 0, null, false, onGroup = {}, onJump = { _, _ -> }, onSelect = {},
            transparent = true, showJump = false)
        activity.setContentView(selector)
        assertNull(selector.episodes[0].background)
        assertNull(selector.episodes[3].background)
        assertEquals(Overlay.text, (selector.episodes[0] as TextView).currentTextColor)
        assertEquals(Overlay.accent, (selector.episodes[3] as TextView).currentTextColor)
        val current = selector.groupButtons[0]
        assertEquals(Color.TRANSPARENT, fill(current))
        assertEquals(Overlay.accent, current.currentTextColor)
        assertEquals(Overlay.muted, selector.groupButtons[1].currentTextColor)
        assertNull((current.parent as android.view.View).background)
        // Focus is the white capsule / tile with black text in every theme.
        selector.episodes[1].requestFocus()
        assertEquals(Color.WHITE, fill(selector.episodes[1]))
        assertEquals(Color.BLACK, (selector.episodes[1] as TextView).currentTextColor)
        selector.groupButtons[1].requestFocus()
        assertEquals(Color.WHITE, fill(selector.groupButtons[1]))
        assertEquals(Color.BLACK, selector.groupButtons[1].currentTextColor)
        // Light text over the HUD's near-black scrim stays readable.
        assertTrue(TvStyle.contrast(Overlay.text, Color.BLACK) >= 4.5)
        assertTrue(TvStyle.contrast(Overlay.muted, Color.BLACK) >= 4.5)
    }

    @Test fun playerPanelTilesAndSegmentsStayClearOverVideo() {
        val activity = activity()
        TvStyle.select(activity, TvStyle.themes.first { it.id == "dark" })
        assertPlayerPanelReadable(activity)
    }

    @Test fun playerPanelKeepsLightOnDarkColorsInTheLightTheme() {
        val activity = activity()
        try {
            TvStyle.select(activity, TvStyle.themes.first { it.id == "light" })
            assertPlayerPanelReadable(activity)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first { it.id == "dark" })
        }
    }

    @Test fun tilesAreExactly74dpOnTheTvDetailPage() {
        val activity = activity()
        val density = activity.resources.displayMetrics.density
        val selector = EpisodeSelectorView(activity, 20, 0, 0, null, false, onGroup = {}, onJump = { _, _ -> }, onSelect = {})
        // 960dp TV: 5% insets (48dp each side) and the content's 8dp side padding leave 848dp.
        layout(selector, 848)
        selector.episodes.forEach { assertEquals((74 * density).toInt(), it.width) }
    }

    @Test fun episodeTileKeepsExistingMarkers() {
        val activity = activity()
        val density = activity.resources.displayMetrics.density
        // The selector marks the current episode plus one resume episode, shown as 上次 or 已看.
        val resumed = selector(activity, current = 3, lastWatched = 2, completed = false)
        val current = resumed.episodes[3] as TextView
        assertEquals("当前" to TvStyle.accent, marker(current))
        assertEquals("上次" to TvStyle.muted, marker(resumed.episodes[2] as TextView))
        assertEquals("4\n当前", current.text.toString())
        layout(resumed, 960)
        assertEquals((74 * density).toInt().toFloat(), current.width.toFloat(), 1f)
        assertEquals((50 * density).toInt(), current.height)
        val finished = selector(activity, current = 3, lastWatched = 1, completed = true)
        assertEquals("已看" to TvStyle.muted, marker(finished.episodes[1] as TextView))
        assertEquals("1", (finished.episodes[0] as TextView).text.toString())
    }

    private fun field(target: Any, name: String): Any? =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private fun setField(target: Any, name: String, value: Any?) =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)

    private fun layers(drawable: android.graphics.drawable.Drawable?): List<android.graphics.drawable.Drawable> = when (drawable) {
        null -> emptyList()
        is android.graphics.drawable.LayerDrawable -> (0 until drawable.numberOfLayers).flatMap { layers(drawable.getDrawable(it)) }
        else -> listOf(drawable)
    }

    private fun descendants(view: android.view.View): List<android.view.View> =
        listOf(view) + if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun detailBlurAppearsOnceTheUncachedCoverFinishesLoading() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = controller.get()
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun idle() {
            (field(main, "heroWorker") as java.util.concurrent.ExecutorService).submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS)
            looper.idleFor(java.time.Duration.ofMillis(10))
        }
        try {
            val library = field(main, "library") as Library
            (field(library, "loader") as java.util.concurrent.ExecutorService).submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS)
            looper.idle()
            val url = "https://example.invalid/late-detail.png"
            setField(main, "detail", com.hongguotv.core.Detail(com.hongguotv.core.Series("d1", "详情页", cover = url), listOf("e1", "e2")))
            MainActivity::class.java.getDeclaredMethod("showDetail", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, false)
            idle()
            val root = field(main, "root") as android.view.View
            assertFalse("Cover not cached yet: gradient only", layers(root.background).any { it is android.graphics.drawable.BitmapDrawable })
            val source = android.graphics.Bitmap.createBitmap(30, 40, android.graphics.Bitmap.Config.ARGB_8888)
            val bytes = java.io.ByteArrayOutputStream().also { source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            ArtworkCache(java.io.File(main.applicationContext.cacheDir, "artwork-v1")).put(url, bytes)
            val cover = descendants(main.window.decorView).filterIsInstance<CoverImageView>().single()
            cover.setImageBitmap(source)
            idle()
            assertTrue("The page's own cover load triggers the blur", layers(root.background).any { it is android.graphics.drawable.BitmapDrawable })
        } finally { controller.destroy() }
    }

    @Test fun unfocusedCurrentEpisodeTileHasAVisibleBlockInEveryTheme() {
        val activity = activity()
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                val selector = selector(activity, 3, -1, false)
                val current = selector.episodes[3] as TextView
                val other = selector.episodes[5] as TextView
                // Differs from the page and is actually visible against it (not just off by one shade).
                fun opaque(v: android.view.View) = fill(v) != TvStyle.background &&
                    TvStyle.contrast(fill(v), TvStyle.background) >= 1.2
                assertTrue("${theme.id} initial", opaque(current))
                // Focus round trip must restore the same block.
                current.requestFocus()
                assertEquals(TvStyle.focus, fill(current))
                assertEquals(TvStyle.onFocus, current.currentTextColor)
                other.requestFocus()
                assertTrue("${theme.id} after focus loss", opaque(current))
            }
        } finally { TvStyle.select(activity, TvStyle.themes.first()) }
    }
}
