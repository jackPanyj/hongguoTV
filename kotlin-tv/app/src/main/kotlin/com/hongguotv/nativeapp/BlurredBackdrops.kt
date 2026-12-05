package com.hongguotv.nativeapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import java.util.concurrent.Executor

internal fun interface Cancellable { fun cancel() }

/**
 * LRU cache of blurred cover backdrops, computed once per key on [worker], delivered on [main].
 * Bitmaps are never recycled here (callers may still draw them). A second request for a key
 * that is still in flight simply computes again; the later result overwrites the earlier one.
 */
internal class BlurredBackdrops(
    private val maxEntries: Int = 16,
    private val worker: Executor,
    private val main: Executor,
) {
    private val cache = object : LinkedHashMap<String, Bitmap>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > maxEntries
    }

    @Synchronized fun get(key: String): Bitmap? = cache[key]

    @Synchronized private fun put(key: String, bmp: Bitmap) { cache[key] = bmp }

    fun request(key: String, source: () -> Bitmap?, done: (Bitmap?) -> Unit): Cancellable {
        val hit = get(key)
        if (hit != null) { done(hit); return Cancellable { } }
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        worker.execute {
            if (cancelled.get()) return@execute
            val result = try { source() } catch (_: Throwable) { null }
            if (result != null) put(key, result)
            main.execute { if (!cancelled.get()) done(result) }
        }
        return Cancellable { cancelled.set(true) }
    }
}

/** Blurred cover (optional) under a left-to-right fade and a bottom fade, both into the theme background. */
internal fun blurredBackdropDrawable(context: Context, small: Bitmap?): Drawable {
    val bg = TvStyle.background
    val clear = bg and 0x00FFFFFF
    val side = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(bg, (0xCC shl 24) or clear, clear),
    )
    val bottom = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(clear, bg))
    val layers = ArrayList<Drawable>()
    if (small != null) {
        layers += BitmapDrawable(context.resources, small).apply {
            isFilterBitmap = true
            gravity = Gravity.FILL
        }
    }
    layers += side
    layers += bottom
    return LayerDrawable(layers.toTypedArray())
}

/**
 * Alpha of the detail scrim's thinnest (right) end. With [StaticBlur.LIGHT_LIFT] this keeps
 * muted text at 4.5:1 or more even over a black cover in the light theme (ThemeUsabilityTest).
 */
internal const val DETAIL_SCRIM_MIN = .4f

/**
 * Detail page backdrop (performance rule: one blur layer + at most one full-screen gradient).
 * The info column runs almost to the right edge, so the left-to-right fade never goes fully
 * clear: its right end keeps [DETAIL_SCRIM_MIN] of the theme background.
 */
internal fun detailBackdropDrawable(context: Context, small: Bitmap?): Drawable {
    val bg = TvStyle.background
    val clear = bg and 0x00FFFFFF
    fun alpha(fraction: Float) = (Math.round(fraction * 255) shl 24) or clear
    val scrim = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(bg, alpha(.8f), alpha(DETAIL_SCRIM_MIN)))
    val layers = ArrayList<Drawable>()
    if (small != null) {
        layers += BitmapDrawable(context.resources, small).apply {
            isFilterBitmap = true
            gravity = Gravity.FILL
        }
    }
    layers += scrim
    return LayerDrawable(layers.toTypedArray())
}

/**
 * Cover image that reports when an image lands on it (the normal artwork load finishing), so a
 * cache-only blur that missed can ask again. Clearing the image does not report.
 */
internal class CoverImageView(context: Context) : android.widget.ImageView(context) {
    var onImage: (() -> Unit)? = null

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        if (drawable != null) onImage?.invoke()
    }
}
