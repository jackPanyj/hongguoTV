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
    )
    private fun palette(id: String, label: String, vararg colors: String) =
        colors.map { Color.parseColor(it) }.let {
            Palette(id, label, it[0], it[1], it[2], it[3], it[4], it[5], it[6])
        }
    val themes = listOf(
        palette("dark", "经典黑", "#111317", "#1D2026", "#2B2F36", "#FF705F", "#F3F4F6", "#A4ACB9", "#40454E"),
        palette("light", "纯净白", "#F3F5F8", "#FFFFFF", "#E1E7F0", "#B83226", "#172033", "#526078", "#BCC6D5"),
        palette("sand", "暖米色", "#F4EFE5", "#FFFBF2", "#E8DDC9", "#984020", "#332A20", "#6D604E", "#C7B89D"),
        palette("forest", "森林绿", "#101E1A", "#192D26", "#2A4539", "#88D5A7", "#EFF8F1", "#AAC1B2", "#4B6858"),
        palette("ocean", "深海蓝", "#101B2D", "#192B43", "#2A405E", "#87C7FF", "#F0F6FF", "#ADBDD3", "#49617F"),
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
