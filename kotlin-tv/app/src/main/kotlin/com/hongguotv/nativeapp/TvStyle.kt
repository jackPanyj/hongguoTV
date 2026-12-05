// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

// TV 界面的公共颜色及背景样式；调整公共外观时优先查看此处。

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Shared native colors and shapes; no live blur or focus animation. */
object TvStyle {
    data class Palette(
        val id: String, val label: String, val background: Int, val surface: Int,
        val raised: Int, val accent: Int, val text: Int, val muted: Int, val outline: Int,
        val tertiary: Int, val focus: Int, val onFocus: Int, val separator: Int, val positive: Int,
    )
    private fun rgba(hex: Int, alpha: Double) =
        Color.argb(Math.round(alpha * 255).toInt(), hex shr 16 and 0xFF, hex shr 8 and 0xFF, hex and 0xFF)
    val themes = listOf(
        Palette(
            "dark", "深色",
            background = Color.BLACK, surface = rgba(0xFFFFFF, .07), raised = rgba(0xFFFFFF, .12),
            accent = Color.parseColor("#FF5A4E"), text = Color.parseColor("#F5F5F7"),
            muted = rgba(0xEBEBF5, .62), outline = rgba(0x545458, .45),
            tertiary = rgba(0xEBEBF5, .36), focus = Color.WHITE, onFocus = Color.BLACK,
            separator = rgba(0x545458, .45), positive = Color.parseColor("#30D158"),
        ),
        // Secondary text is #3C3C43 at 85%: iOS's 60% only reaches about 3:1 on #F2F2F7.
        Palette(
            "light", "浅色",
            background = Color.parseColor("#F2F2F7"), surface = Color.WHITE,
            raised = Color.parseColor("#E5E5EA"), accent = Color.parseColor("#D32F24"),
            text = Color.parseColor("#1C1C1E"), muted = rgba(0x3C3C43, .85),
            outline = rgba(0x3C3C43, .29), tertiary = rgba(0x3C3C43, .55),
            focus = Color.parseColor("#1C1C1E"), onFocus = Color.WHITE,
            separator = rgba(0x3C3C43, .29), positive = Color.parseColor("#34C759"),
        ),
    )
    var current: Palette = themes.first()
        private set
    fun load(context: Context) {
        val id = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getString("theme", "dark")
        current = themes.firstOrNull { it.id == id } ?: themes.first()
    }
    fun select(context: Context, palette: Palette) {
        current = palette
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme", palette.id).apply()
    }
    val background get() = current.background
    val surface get() = current.surface
    val raised get() = current.raised
    val accent get() = current.accent
    val text get() = current.text
    val muted get() = current.muted
    val outline get() = current.outline
    val tertiary get() = current.tertiary
    val focus get() = current.focus
    val onFocus get() = current.onFocus
    val separator get() = current.separator
    val positive get() = current.positive

    /** WCAG contrast ratio; a translucent [a] is composited over the theme background first. */
    internal fun contrast(a: Int, b: Int): Double {
        val bg = current.background
        fun flat(c: Int, under: Int): Int {
            val k = Color.alpha(c) / 255.0
            fun mix(f: Int, u: Int) = Math.round(f * k + u * (1 - k)).toInt()
            return Color.rgb(mix(Color.red(c), Color.red(under)),
                mix(Color.green(c), Color.green(under)), mix(Color.blue(c), Color.blue(under)))
        }
        fun lum(c: Int): Double {
            fun ch(v: Int): Double { val s = v / 255.0; return if (s <= .03928) s / 12.92 else Math.pow((s + .055) / 1.055, 2.4) }
            return .2126 * ch(Color.red(c)) + .7152 * ch(Color.green(c)) + .0722 * ch(Color.blue(c))
        }
        val back = flat(b, bg)
        val la = lum(flat(a, back)); val lb = lum(back)
        return (maxOf(la, lb) + .05) / (minOf(la, lb) + .05)
    }
    const val POSTER_ASPECT = .7f

    fun shape(context: Context, color: Int, border: Int = Color.TRANSPARENT, radius: Int = 10) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius * context.resources.displayMetrics.density
            setStroke((2 * context.resources.displayMetrics.density).toInt(), border)
        }

    private data class CardKey(val fill: Int, val stroke: Int, val density: Float)
    private val cards = HashMap<CardKey, android.graphics.drawable.Drawable.ConstantState>()

    /**
     * Focus moves repaint every visible card. Building the gradient once per (theme, state) and
     * handing out light copies from its ConstantState avoids a fresh GradientDrawable state per
     * card per key press; each view still gets its own Drawable for bounds.
     */
    fun card(context: Context, focused: Boolean, selected: Boolean = false): android.graphics.drawable.Drawable {
        val density = context.resources.displayMetrics.density
        val key = CardKey(
            if (focused || selected) raised else surface,
            if (focused) text else Color.TRANSPARENT,
            density,
        )
        val state = cards.getOrPut(key) {
            GradientDrawable().apply {
                setColor(key.fill)
                cornerRadius = 7 * density
                setStroke(maxOf(1, (2 * density).toInt()), key.stroke)
            }.constantState!!
        }
        // No mutate(): callers never recolor a card, so copies can share the immutable state.
        return state.newDrawable(context.resources)
    }
}
