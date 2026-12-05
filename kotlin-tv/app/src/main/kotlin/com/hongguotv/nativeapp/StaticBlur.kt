package com.hongguotv.nativeapp

import android.graphics.Bitmap

/** One-shot cover blur: tiny downscale + box blur + tint toward the theme. Never per-frame. */
internal object StaticBlur {
    const val WIDTH = 48
    /** Dark backgrounds: scale the blur to 55% so light text stays readable on it. */
    const val DARKEN = .55f
    /** Light backgrounds: mix 70% of the background into the blur so dark text stays readable. */
    const val LIGHT_LIFT = .7f

    /** Separable box blur (sliding-window sums, clamped edges), repeated [passes] times. Alpha is blurred too. */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray {
        if (radius <= 0 || width <= 0 || height <= 0) return pixels.copyOf()
        var src = pixels.copyOf()
        var dst = IntArray(pixels.size)
        repeat(passes) {
            blurLine(src, dst, width, height, 1, width, radius)   // horizontal
            blurLine(dst, src, height, width, width, 1, radius)   // vertical
        }
        return src
    }

    /** [lines] lines of [len] pixels; pixel i of line l is at l*lineStride + i*step. */
    private fun blurLine(src: IntArray, dst: IntArray, len: Int, lines: Int, step: Int, lineStride: Int, r: Int) {
        val window = 2 * r + 1
        for (l in 0 until lines) {
            val base = l * lineStride
            var a = 0; var rr = 0; var g = 0; var b = 0
            for (k in -r..r) {
                val p = src[base + k.coerceIn(0, len - 1) * step]
                a += p ushr 24; rr += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                dst[base + i * step] = ((a / window) shl 24) or ((rr / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = src[base + (i - r).coerceIn(0, len - 1) * step]
                val inn = src[base + (i + r + 1).coerceIn(0, len - 1) * step]
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    fun darken(pixels: IntArray, factor: Float): IntArray = IntArray(pixels.size) {
        val p = pixels[it]
        val r = (((p shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((p shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((p and 0xFF) * factor).toInt().coerceIn(0, 255)
        (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    }

    /** Mixes [amount] of the opaque [color] into every pixel's RGB; alpha is kept. */
    fun lift(pixels: IntArray, color: Int, amount: Float): IntArray {
        val keep = 1 - amount
        val cr = ((color shr 16) and 0xFF) * amount
        val cg = ((color shr 8) and 0xFF) * amount
        val cb = (color and 0xFF) * amount
        return IntArray(pixels.size) {
            val p = pixels[it]
            val r = Math.round(((p shr 16) and 0xFF) * keep + cr).coerceIn(0, 255)
            val g = Math.round(((p shr 8) and 0xFF) * keep + cg).coerceIn(0, 255)
            val b = Math.round((p and 0xFF) * keep + cb).coerceIn(0, 255)
            (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Relative luminance above which [background] counts as a light theme. */
    private fun isLight(background: Int): Boolean {
        val r = (background shr 16) and 0xFF
        val g = (background shr 8) and 0xFF
        val b = background and 0xFF
        return .2126 * r + .7152 * g + .0722 * b > 127.5
    }

    /**
     * Returns a new small bitmap; [source] is left untouched (never recycled). On a dark
     * [background] the blur is darkened by [DARKEN]; on a light one it is lifted toward the
     * background by [LIGHT_LIFT], since dark text sits on it there.
     */
    fun render(source: Bitmap, background: Int = android.graphics.Color.BLACK): Bitmap {
        val w = WIDTH
        val h = (source.height * w / source.width.coerceAtLeast(1)).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        val blurred = boxBlur(px, w, h, 4, 3)
        val out = if (isLight(background)) lift(blurred, background, LIGHT_LIFT) else darken(blurred, DARKEN)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
