// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.hongguotv.core.Series
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Geometry on a 2x screen like the MiTV (xhdpi). At mdpi a density bug cannot show: cached
 * drawable states used to be rescaled from 160dpi by newDrawable(res), doubling radius and ring.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-xhdpi")
class PosterRingGeometryTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val density get() = activity.resources.displayMetrics.density

    private fun round(drawable: Drawable) = drawable as GradientDrawable

    private fun strokeWidth(drawable: Drawable): Int {
        val state = round(drawable).constantState!!
        return state.javaClass.getDeclaredField("mStrokeWidth").apply { isAccessible = true }.getInt(state)
    }

    /** The ring's stroke is centred on a rect inset by half its width: outer radius = r + w/2. */
    private fun assertRingWrapsClip(clip: Drawable, ring: Drawable) {
        val width = strokeWidth(ring)
        assertEquals("2dp ring", 2 * density, width.toFloat(), .5f)
        assertEquals("Ring outer edge lies on the artwork clip", round(clip).cornerRadius,
            round(ring).cornerRadius + width / 2f, .01f)
    }

    @Test fun cardsKeepTheirDpSizesOnA2xScreen() {
        assertEquals(2f, density)
        assertEquals(12 * density, round(TvStyle.card(activity, false, kind = FocusKind.POSTER)).cornerRadius, .01f)
        assertEquals(12 * density, round(TvStyle.card(activity, true, kind = FocusKind.ROW)).cornerRadius, .01f)
        assertEquals(12 * density, round(Overlay.tile(activity)).cornerRadius, .01f)
    }

    @Test fun posterRingIsConcentricWithTheArtworkClip() {
        // Home rows, 排行 / 找剧 grid cards and the 我的 collection all clip the artwork to the
        // unfocused POSTER card and draw the focused POSTER card over it.
        assertRingWrapsClip(TvStyle.card(activity, false, kind = FocusKind.POSTER), TvStyle.card(activity, true, kind = FocusKind.POSTER))
        // Related works clip to a plain 12dp shape.
        assertRingWrapsClip(TvStyle.shape(activity, TvStyle.surface, radius = 12), TvStyle.card(activity, true, kind = FocusKind.POSTER))
        // 随心看's video panel clips to the 16dp panel.
        assertRingWrapsClip(TvVisual.panel(activity), TvStyle.posterRing(activity, 16f))
    }

    @Test fun homePosterRingMatchesItsClipInTheRealCard() {
        val top = View(activity).apply { id = View.generateViewId(); isFocusable = true }
        val home = HomeScreen(activity, top, { _, _ -> }, { _, _, _, _ -> }, { _, _ -> }, { _, _ -> }, {})
        activity.setContentView(home)
        home.render(listOf(HomeScreen.Shelf("hot", "热门发现", (1..3).map { HomeScreen.Entry(Series("h$it", "热 $it"), "全 $it 集") })),
            "", false, null)
        val card = home.findViewWithTag<android.view.ViewGroup>("hot:h1")
        card.requestFocus()
        val poster = card.getChildAt(0)
        assertTrue(poster.clipToOutline)
        assertRingWrapsClip(poster.background, poster.foreground)
    }

    @Test fun heroBackdropLayersAreHardwareLayers() {
        val hero = HomeSpotlight(activity, { _, _ -> }) { _, _ -> }
        hero.show(HeroTarget(Series("a", "甲", cover = "x"), "接着看", null), Bitmap.createBitmap(48, 68, Bitmap.Config.ARGB_8888))
        assertTrue(hero.backdrop.childCount > 0)
        for (i in 0 until hero.backdrop.childCount)
            assertEquals("Backdrop fills are drawn once into a texture", View.LAYER_TYPE_HARDWARE, hero.backdrop.getChildAt(i).layerType)
    }
}
