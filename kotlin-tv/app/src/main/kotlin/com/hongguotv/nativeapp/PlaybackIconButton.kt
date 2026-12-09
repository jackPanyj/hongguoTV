// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.widget.TextView

/**
 * Icon-only transport control; text remains the accessible action name. Drawn as a capsule
 * (a circle when square) over video, so its colors come from [Overlay] in every theme: a faint
 * white pill at rest, the white focus pill with a black glyph when focused, 1.06 scale.
 */
internal class PlaybackIconButton(context: Context, private val action: String) : TextView(context) {
    init {
        id = generateViewId()
        isFocusable = true
        isFocusableInTouchMode = false
        isClickable = true
        paintFocus(false)
        // TvFocus installs a theme card first; onChange repaints with the fixed over-video pills.
        TvFocus.apply(this, FocusKind.BUTTON) { focused -> paintFocus(focused) }
    }
    private fun paintFocus(focused: Boolean) {
        background = TvStyle.pill(context, if (focused) Overlay.focus else REST)
        invalidate()
    }
    private val ink: Int get() = if (isFocused) Overlay.onFocus else Color.WHITE
    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        contentDescription = text
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        if (action == "speed" || action == "quality") {
            val label = text.toString().substringAfterLast(' ')
            val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                textSize = (if (action == "quality") 18 else 24) * resources.displayMetrics.scaledDensity
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                textAlign = android.graphics.Paint.Align.CENTER
            }
            canvas.drawText(label, width / 2f, height / 2f - (pen.ascent() + pen.descent()) / 2f, pen)
            return
        }
        val kind = when (action) {
            "transport-play" -> if (text.toString() == "暂停") 11 else 10
            "episodes" -> 1
            "danmaku" -> 13
            "comments" -> 14
            else -> 4
        }
        val size = (28 * resources.displayMetrics.density).toInt()
        // The playback HUD uses a dark scrim in every app theme.
        TvGlyph(kind, size, ink).apply {
            setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2)
            draw(canvas)
        }
    }

    private companion object {
        /** White 12% resting pill: shows the capsule shape without competing with the video. */
        val REST = Color.argb(31, 255, 255, 255)
    }
}
