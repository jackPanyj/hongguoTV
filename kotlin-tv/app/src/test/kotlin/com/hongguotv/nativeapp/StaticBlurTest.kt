package com.hongguotv.nativeapp

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StaticBlurTest {
    private val direct = Executor { it.run() }
    private fun bmp() = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    @Test fun uniformImageStaysUniform() {
        val px = IntArray(10 * 7) { 0xFF336699.toInt() }
        val out = StaticBlur.boxBlur(px, 10, 7, 4)
        assertTrue(out.all { it == 0xFF336699.toInt() })
    }

    @Test fun singleBrightPixelSpreadsAndKeepsAlpha() {
        val px = IntArray(81) { 0xFF000000.toInt() }
        px[4 * 9 + 4] = 0xFFFFFFFF.toInt()
        val out = StaticBlur.boxBlur(px, 9, 9, 1, passes = 1)
        assertTrue((out[40] and 0xFF) < 0xFF)
        assertTrue((out[40] and 0xFF) > 0)
        assertTrue((out[4 * 9 + 3] and 0xFF) > 0)
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test fun darkenScalesRgbOnly() {
        val out = StaticBlur.darken(intArrayOf(0xFF808080.toInt()), .5f)
        assertEquals(0xFF404040.toInt(), out[0])
    }

    @Test fun renderScalesToFixedWidthKeepingRatio() {
        val src = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val out = StaticBlur.render(src)
        assertEquals(StaticBlur.WIDTH, out.width)
        assertEquals(27, out.height)
        assertFalse(src.isRecycled)
    }

    @Test fun cacheEvictsLeastRecentlyUsed() {
        val c = BlurredBackdrops(2, direct, direct)
        c.request("a", { bmp() }) {}
        c.request("b", { bmp() }) {}
        assertNotNull(c.get("a"))
        c.request("c", { bmp() }) {}
        assertNull(c.get("b"))
        assertNotNull(c.get("a"))
        assertNotNull(c.get("c"))
    }

    @Test fun cacheHitCallsBackSynchronously() {
        val queue = ArrayList<Runnable>()
        val c = BlurredBackdrops(2, { queue.add(it) }, direct)
        c.request("a", { bmp() }) {}
        queue.forEach { it.run() }
        queue.clear()
        var got: Bitmap? = null
        c.request("a", { error("must not run") }) { got = it }
        assertNotNull(got)
        assertTrue(queue.isEmpty())
    }

    @Test fun cancelledRequestNeverCallsBack() {
        val queue = ArrayList<Runnable>()
        val c = BlurredBackdrops(2, { queue.add(it) }, direct)
        var called = false
        c.request("a", { bmp() }) { called = true }.cancel()
        queue.forEach { it.run() }
        assertFalse(called)
    }

    @Test fun nullOrThrowingSourceYieldsNullAndCachesNothing() {
        val c = BlurredBackdrops(2, direct, direct)
        var r1: Bitmap? = bmp()
        var r2: Bitmap? = bmp()
        c.request("n", { null }) { r1 = it }
        c.request("t", { error("boom") }) { r2 = it }
        assertNull(r1); assertNull(r2)
        assertNull(c.get("n")); assertNull(c.get("t"))
    }

    @Test fun drawableLayersGradientsAndOptionalBitmap() {
        val ctx = RuntimeEnvironment.getApplication()
        val withBmp = blurredBackdropDrawable(ctx, bmp()) as LayerDrawable
        assertTrue(withBmp.getDrawable(0) is BitmapDrawable)
        assertTrue((withBmp.getDrawable(0) as BitmapDrawable).isFilterBitmap)
        assertEquals(3, withBmp.numberOfLayers)
        val without = blurredBackdropDrawable(ctx, null) as LayerDrawable
        assertEquals(2, without.numberOfLayers)
    }

    @Test fun renderKeepsTheDarkThemeDarkening() {
        val src = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFFFFFF.toInt()) }
        val out = StaticBlur.render(src, 0xFF000000.toInt())
        assertEquals(0xFF8C8C8C.toInt(), out.getPixel(out.width / 2, out.height / 2))
    }

    @Test fun renderLiftsTowardALightBackgroundInsteadOfDarkening() {
        val background = 0xFFF2F2F7.toInt()
        val src = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt()) }
        val px = StaticBlur.render(src, background).let { it.getPixel(it.width / 2, it.height / 2) }
        fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
        for (shift in listOf(16, 8, 0)) {
            assertEquals(ch(background, shift) * StaticBlur.LIGHT_LIFT, ch(px, shift).toFloat(), 1.5f)
        }
    }

    @Test fun detailBackdropIsOneBlurLayerAndOneGradient() {
        val ctx = RuntimeEnvironment.getApplication()
        val withBmp = detailBackdropDrawable(ctx, bmp()) as LayerDrawable
        assertEquals(2, withBmp.numberOfLayers)
        assertTrue(withBmp.getDrawable(0) is BitmapDrawable)
        assertTrue(withBmp.getDrawable(1) is android.graphics.drawable.GradientDrawable)
        assertEquals(1, (detailBackdropDrawable(ctx, null) as LayerDrawable).numberOfLayers)
    }
}
