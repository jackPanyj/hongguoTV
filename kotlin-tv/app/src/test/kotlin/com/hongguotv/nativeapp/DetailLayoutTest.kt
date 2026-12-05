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

    @Test fun episodeTileKeepsExistingMarkers() {
        val activity = activity()
        val density = activity.resources.displayMetrics.density
        // The selector marks the current episode plus one resume episode, shown as 上次 or 已看.
        val resumed = selector(activity, current = 3, lastWatched = 2, completed = false)
        val current = resumed.episodes[3] as TextView
        assertEquals("当前" to TvStyle.accent, marker(current))
        assertEquals("上次" to TvStyle.muted, marker(resumed.episodes[2] as TextView))
        assertEquals("4\n当前", current.text.toString())
        assertEquals((74 * density).toInt(), current.layoutParams.width)
        assertEquals((50 * density).toInt(), current.layoutParams.height)
        val finished = selector(activity, current = 3, lastWatched = 1, completed = true)
        assertEquals("已看" to TvStyle.muted, marker(finished.episodes[1] as TextView))
        assertEquals("1", (finished.episodes[0] as TextView).text.toString())
    }
}
