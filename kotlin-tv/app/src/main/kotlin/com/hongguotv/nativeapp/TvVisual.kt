// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Shared visual language for browsing pages, modal panels and playback controls. */
internal object TvVisual {
    val accent get() = TvStyle.accent
    val value get() = TvStyle.muted
    val primary get() = TvStyle.text
    val focusedValue get() = TvStyle.text

    /** Glass-like solid panel: dark gray at 92% (white at 92% in the light theme), 16dp corners. */
    fun panel(context: Context, modal: Boolean = false) = TvStyle.shape(
        context,
        if (TvStyle.current.id == "light") Color.argb(235, 255, 255, 255) else Color.argb(235, 40, 40, 44),
        if (modal) TvStyle.outline else Color.TRANSPARENT, radius = 16,
    )

    fun styleAlertDialog(dialog: AlertDialog) {
        val context = dialog.context
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(TvStyle.text)
        val titleId = context.resources.getIdentifier("alertTitle", "id", "android")
        if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(TvStyle.text)
        val buttonBackground = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(TvStyle.raised, TvStyle.surface),
        )
        for (which in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
            dialog.getButton(which)?.apply {
                setTextColor(TvStyle.text)
                backgroundTintList = buttonBackground
            }
        }
        dialog.window?.setBackgroundDrawable(panel(context, modal = true))
        dialog.window?.setDimAmount(.6f)
    }

    fun row(context: Context, focused: Boolean, selected: Boolean = false, category: Boolean = false): Drawable =
        if (focused || selected || category) TvStyle.card(context, focused, selected, FocusKind.ROW)
        else TvStyle.shape(context, Color.TRANSPARENT, radius = 12)

    fun tab(context: Context, focused: Boolean, selected: Boolean): Drawable =
        if (focused || selected) TvStyle.card(context, focused, selected, FocusKind.BUTTON)
        else TvStyle.pill(context, Color.TRANSPARENT)

    fun backdrop(context: Context): Drawable = android.graphics.drawable.ColorDrawable(TvStyle.background)

}

/** Detail page favorite button: a single glyph, the full action stays in contentDescription. */
internal fun favoriteGlyph(favorited: Boolean) = if (favorited) "✓" else "＋"

/**
 * Fixed light-on-dark colors for controls drawn over video (the player's episode panel sits on
 * the HUD's near-black scrim): the dark theme's values whatever the selected theme, so the light
 * theme's dark text and dark focus capsule never vanish into the scrim.
 */
internal object Overlay {
    val text = Color.parseColor("#F5F5F7")
    val muted = Color.argb(158, 235, 235, 245)
    val accent = Color.parseColor("#FF5A4E")
    const val focus = Color.WHITE
    const val onFocus = Color.BLACK
    private var tile: Drawable.ConstantState? = null

    /** White capsule for a focused segment, cached like [TvStyle.pill]. */
    fun capsule(context: Context): Drawable = TvStyle.pill(context, focus)

    /** White 12dp tile for a focused episode, built once and shared via its ConstantState. */
    fun tile(context: Context): Drawable {
        val state = tile ?: TvStyle.shape(context, focus, radius = 12).constantState!!.also { tile = it }
        return state.newDrawable(context.resources)
    }
}

/** iOS segmented control colors: the bar, and the current segment while it is not focused. */
internal fun segmentBarColor() =
    if (TvStyle.current.id == "light") Color.argb(15, 0, 0, 0) else Color.argb(20, 255, 255, 255)
internal fun segmentOnColor() =
    if (TvStyle.current.id == "light") Color.WHITE else Color.argb(56, 255, 255, 255)

/**
 * iOS-style segmented control (spec 5.4): a rounded bar (white 8%) holding text segments; the
 * [selected] one sits on white 22%, the focused one turns into the white focus capsule. Segments
 * are tagged `segment-<i>` and scroll horizontally when they do not fit; [trailing] (e.g. the
 * "跳转集数" capsule) sits at the far right. All drawables come from the ConstantState caches.
 */
internal fun segmentedControl(
    context: Context,
    labels: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
    trailing: View?,
    transparent: Boolean = false,
): LinearLayout {
    val density = context.resources.displayMetrics.density
    fun dp(n: Float) = (n * density).toInt()
    val bar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    val strip = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        // Over video (player panel) the bar stays clear.
        if (!transparent) background = TvStyle.shape(context, segmentBarColor(), radius = 12)
        clipChildren = false
        clipToPadding = false
    }
    val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        // Room for the focused segment's 1.06 scale at both ends.
        setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
        addView(strip)
    }
    val segments = labels.mapIndexed { index, label ->
        TextView(context).apply {
            id = View.generateViewId()
            tag = "segment-$index"
            text = label
            textSize = 12.5f
            gravity = Gravity.CENTER
            includeFontPadding = false
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            isSelected = index == selected
            minWidth = dp(72f)
            setPadding(dp(14f), 0, dp(14f), 0)
            fun paint(focused: Boolean) {
                background = when {
                    focused && transparent -> Overlay.capsule(context)
                    focused -> TvStyle.card(context, true, kind = FocusKind.BUTTON)
                    isSelected && !transparent -> TvStyle.pill(context, segmentOnColor())
                    else -> TvStyle.pill(context, Color.TRANSPARENT)
                }
                // Transparent mode keeps the player's previous colors: accent marks the current range.
                setTextColor(when {
                    transparent -> if (focused) Overlay.onFocus else if (isSelected) Overlay.accent else Overlay.muted
                    focused -> TvStyle.onFocus
                    isSelected -> TvStyle.text
                    else -> TvStyle.muted
                })
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
            }
            paint(false)
            TvFocus.apply(this, FocusKind.BUTTON) { focused -> paint(focused) }
            setOnClickListener { onPick(index) }
        }.also { strip.addView(it, LinearLayout.LayoutParams(-2, dp(30f))) }
    }
    segments.forEachIndexed { i, cell ->
        cell.nextFocusLeftId = segments.getOrNull(i - 1)?.id ?: cell.id
        cell.nextFocusRightId = segments.getOrNull(i + 1)?.id ?: trailing?.takeIf { it.id != View.NO_ID }?.id ?: cell.id
    }
    bar.addView(scroll, LinearLayout.LayoutParams(0, -2, 1f))
    if (trailing != null) bar.addView(trailing, LinearLayout.LayoutParams(-2, dp(34f)).apply { leftMargin = dp(12f) })
    segments.getOrNull(selected)?.let { active ->
        scroll.post { scroll.scrollTo((active.left - scroll.width / 2 + active.width / 2).coerceAtLeast(0), 0) }
    }
    return bar
}

/** Keeps the complete label as accessible text; draws label and current value separately. */
internal class SettingsValueView(context: Context) : TextView(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    init { setSingleLine(true) }
    override fun onDraw(canvas: Canvas) {
        val parts = text.toString().split("  ·  ", limit = 2)
        val right = parts.getOrNull(1) ?: "›"
        ink.typeface = typeface
        ink.textSize = textSize
        val available = (width - paddingLeft - paddingRight).toFloat().coerceAtLeast(0f)
        val valueText = TextUtils.ellipsize(right, android.text.TextPaint(ink), available * .45f, TextUtils.TruncateAt.END).toString()
        val valueWidth = ink.measureText(valueText)
        val gap = 18 * resources.displayMetrics.density
        val title = TextUtils.ellipsize(parts[0], android.text.TextPaint(ink),
            (available - valueWidth - gap).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
        val baseline = height / 2f - (ink.fontMetrics.ascent + ink.fontMetrics.descent) / 2
        ink.color = TvVisual.primary
        canvas.drawText(title, paddingLeft.toFloat(), baseline, ink)
        ink.color = if (hasFocus()) TvVisual.focusedValue else TvVisual.value
        canvas.drawText(valueText, width - paddingRight - valueWidth, baseline, ink)
    }
}

/** One focus target per settings row; this child only displays the boolean value. */
internal class SettingsSwitch(context: Context) : Switch(context) {
    var rowFocused: Boolean = false
        set(value) { field = value; invalidate() }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension(resolveSize((54 * d).toInt(), widthMeasureSpec), resolveSize((30 * d).toInt(), heightMeasureSpec))
    }
    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val h = minOf(height.toFloat(), 26 * d)
        val top = (height - h) / 2
        val inset = 2 * d
        val rect = RectF(inset, top + inset, width - inset, top + h - inset)
        ink.color = if (isChecked) TvVisual.accent else TvStyle.outline
        canvas.drawRoundRect(rect, h / 2, h / 2, ink)
        if (rowFocused) {
            ink.style = Paint.Style.STROKE
            ink.strokeWidth = d
            ink.color = TvVisual.focusedValue
            canvas.drawRoundRect(RectF(d / 2, top + d / 2, width - d / 2, top + h - d / 2), h / 2, h / 2, ink)
            ink.style = Paint.Style.FILL
        }
        val radius = h / 2 - 5 * d
        ink.color = Color.WHITE
        canvas.drawCircle(if (isChecked) width - h / 2 else h / 2, height / 2f, radius, ink)
    }
}
