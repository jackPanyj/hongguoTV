// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Shared visual language for browsing pages, modal panels and playback controls. */
internal object TvVisual {
    val accent get() = TvStyle.accent

    /** Fully opaque panel color (nothing behind a dialog may show through). */
    val panelColor get() = if (TvStyle.current.id == "light") Color.rgb(255, 255, 255) else Color.rgb(40, 40, 44)

    /** Solid panel: dark gray (white in the light theme), 16dp corners. */
    fun panel(context: Context, modal: Boolean = false) = TvStyle.shape(
        context,
        panelColor,
        if (modal) TvStyle.outline else Color.TRANSPARENT, radius = 16,
    )

    fun styleAlertDialog(dialog: AlertDialog) {
        val context = dialog.context
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(TvStyle.text)
        val titleId = context.resources.getIdentifier("alertTitle", "id", "android")
        if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(TvStyle.text)
        // Dialog buttons are capsules (spec 5.6): focus fill + onFocus text, 1.06 scale.
        for (which in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
            dialog.getButton(which)?.apply {
                backgroundTintList = null
                stateListAnimator = null
                (parent as? android.view.ViewGroup)?.apply { clipChildren = false; clipToPadding = false }
                focusText(this, FocusKind.BUTTON)
            }
        }
        dialog.window?.setBackgroundDrawable(panel(context, modal = true))
        // Some TV frameworks draw their own opaque panels over the window background.
        fun frameworkPanel(name: String): View? {
            val id = context.resources.getIdentifier(name, "id", "android")
            return if (id == 0) null else dialog.findViewById(id)
        }
        frameworkPanel("parentPanel")?.apply {
            background = panel(context)
            for (part in listOf("topPanel", "contentPanel", "customPanel", "buttonPanel")) {
                frameworkPanel(part)?.background = null
            }
        }
        dialog.window?.setDimAmount(.6f)
        focusPositive(dialog)
    }

    /**
     * Dialogs open with focus on the confirm button (user preference) unless focus already sits in
     * the dialog's own content (a list, an input) or the confirm button is disabled.
     */
    fun focusPositive(dialog: AlertDialog) {
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        positive.post {
            val current = dialog.currentFocus
            if (dialog.isShowing && positive.isShown && positive.isEnabled &&
                (current == null || current is android.widget.Button)) positive.requestFocus()
        }
    }

    /**
     * Player progress (spec 5.6 "进度条圆头"): a capsule track with a capsule fill whose length
     * follows the [android.R.id.progress] layer's level, so both ends stay round at any value.
     * Colors are fixed light-on-dark ([Overlay]) because the bar always sits over video.
     */
    fun roundProgress(context: Context, fill: Int = Overlay.accent, track: Int = Color.argb(61, 255, 255, 255)): Drawable =
        android.graphics.drawable.LayerDrawable(arrayOf(CapsuleBar(track, full = true), CapsuleBar(fill, full = false))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }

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
    /** Per density: the state holds pixels (one entry on a real TV). */
    private val tiles = HashMap<Float, Drawable.ConstantState>()

    /** White capsule for a focused segment, cached like [TvStyle.pill]. */
    fun capsule(context: Context): Drawable = TvStyle.pill(context, focus)

    /** White 12dp tile for a focused episode, built once and shared via its ConstantState. */
    fun tile(context: Context): Drawable {
        val state = tiles.getOrPut(context.resources.displayMetrics.density) {
            TvStyle.shape(context, focus, radius = 12).constantState!!
        }
        // Without Resources: the state is already in pixels (see TvStyle.card).
        return state.newDrawable()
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
    val scroll = object : HorizontalScrollView(context) {
        // The stock focus scroll stops with the segment touching the scroller's edge (and its
        // end clamp ignores padding), so the 1.06-scaled capsule was cut by the clip below. Keep
        // the focused segment inside the 6dp side padding instead, within the scroll range.
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
            val child = getChildAt(0) ?: return 0
            val range = maxOf(0, child.width - (width - paddingLeft - paddingRight))
            val start = scrollX + paddingLeft
            val end = scrollX + width - paddingRight
            val delta = when {
                rect.left < start || rect.width() > end - start -> rect.left - start
                rect.right > end -> rect.right - end
                else -> 0
            }
            return (scrollX + delta).coerceIn(0, range) - scrollX
        }
    }.apply {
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
    // The scroller pads 6dp for the focus scale but its content must stop at its own edge:
    // with nothing clipping it, overflowing segments drew over the trailing capsule (237 eps =
    // 12 segments). This frame clips; [bar] stays unclipped so the trailing capsule can scale.
    val clip = android.widget.FrameLayout(context).apply { clipChildren = true; addView(scroll) }
    bar.addView(clip, LinearLayout.LayoutParams(0, -2, 1f))
    if (trailing != null) bar.addView(trailing, LinearLayout.LayoutParams(-2, dp(34f)).apply { leftMargin = dp(12f) })
    segments.getOrNull(selected)?.let { active ->
        scroll.post { scroll.scrollTo((active.left - scroll.width / 2 + active.width / 2).coerceAtLeast(0), 0) }
    }
    return bar
}

/**
 * Value (and chevron) color on a settings row: [TvStyle.muted] at rest; on the focus fill the
 * [TvStyle.onFocus] ink at 55% (black 55% on the dark theme's white row, white 55% on the light
 * theme's dark row) so it stays readable.
 */
internal fun settingsValueColor(focused: Boolean): Int =
    if (focused) TvStyle.onFocus.let { Color.argb(140, Color.red(it), Color.green(it), Color.blue(it)) }
    else TvStyle.muted

/**
 * Keeps the complete label as accessible text; draws label and current value separately.
 * Text "名称  ·  值" draws the name on the left and "值 ›" on the right; without a value only "›".
 * The label uses the view's text color at rest and [TvStyle.onFocus] while focused.
 */
internal class SettingsValueView(context: Context) : TextView(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val metrics = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    init { setSingleLine(true) }
    override fun onDraw(canvas: Canvas) {
        val parts = text.toString().split("  ·  ", limit = 2)
        val focused = hasFocus()
        val density = resources.displayMetrics.density
        ink.typeface = typeface
        ink.textSize = textSize
        metrics.set(ink)
        val chevron = "›"
        val chevronWidth = ink.measureText(chevron)
        val available = (width - paddingLeft - paddingRight).toFloat().coerceAtLeast(0f)
        val valueGap = 8 * density
        val valueText = parts.getOrNull(1)?.let {
            TextUtils.ellipsize(it, metrics, (available * .45f - chevronWidth - valueGap).coerceAtLeast(0f),
                TextUtils.TruncateAt.END).toString()
        }
        val valueWidth = valueText?.let { ink.measureText(it) + valueGap } ?: 0f
        val gap = 18 * density
        val title = TextUtils.ellipsize(parts[0], metrics,
            (available - valueWidth - chevronWidth - gap).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
        val baseline = height / 2f - (ink.fontMetrics.ascent + ink.fontMetrics.descent) / 2
        ink.color = if (focused) TvStyle.onFocus else currentTextColor
        canvas.drawText(title, paddingLeft.toFloat(), baseline, ink)
        val end = width - paddingRight.toFloat()
        ink.color = if (focused) settingsValueColor(true) else TvStyle.tertiary
        canvas.drawText(chevron, end - chevronWidth, baseline, ink)
        if (valueText != null) {
            ink.color = settingsValueColor(focused)
            canvas.drawText(valueText, end - chevronWidth - valueWidth, baseline, ink)
        }
    }
}

/**
 * iOS switch for a settings row (42x25dp): green [TvStyle.positive] track when on, translucent
 * gray when off, white knob. Display only: the row owns focus and toggles [isChecked].
 */
internal class AppleSwitch(context: Context) : View(context) {
    var isChecked: Boolean = false
        set(value) { if (field != value) { field = value; invalidate() } }
    /**
     * Set by the owning row while it is focused: the translucent OFF track nearly vanishes on the
     * dark theme's white focus row, so it turns opaque #787880 there (knob stays visible).
     */
    var rowFocused: Boolean = false
        set(value) { if (field != value) { field = value; invalidate() } }
    val trackColor: Int get() = when {
        isChecked -> TvStyle.positive
        rowFocused -> FOCUSED_OFF
        else -> OFF
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()

    init {
        isFocusable = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension(resolveSize((42 * d).toInt(), widthMeasureSpec), resolveSize((25 * d).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val h = minOf(height.toFloat(), 25 * d)
        val top = (height - h) / 2
        track.set(0f, top, width.toFloat(), top + h)
        ink.color = trackColor
        canvas.drawRoundRect(track, h / 2, h / 2, ink)
        val radius = h / 2 - 2 * d
        ink.color = Color.WHITE
        canvas.drawCircle(if (isChecked) width - h / 2 else h / 2, top + h / 2, radius, ink)
    }

    private companion object {
        /** rgba(120,120,128,.36): visible on the black page, the white focus row and the light theme. */
        val OFF = Color.argb(92, 120, 120, 128)
        /** Opaque iOS system gray for the OFF track on a focused row. */
        val FOCUSED_OFF = Color.rgb(0x78, 0x78, 0x80)
    }
}

/**
 * iOS grouped list (spec 5.5): an optional group name above a rounded card (white 7.5%, 14dp)
 * holding rows separated by 16dp-inset hairlines, and an optional footnote below; both texts in
 * [TvStyle.tertiary]. The separators next to the focused row hide so the white row stands alone.
 */
internal class SettingsGroup(context: Context, title: String?, footnote: String?) : LinearLayout(context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(n: Float) = (n * density).toInt()
    val titleView: TextView?
    val card: LinearLayout
    val footnoteView: TextView?
    val rows = mutableListOf<View>()
    val separators = mutableListOf<View>()
    private var focusedRow = -1
    private val reveal = Rect()

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        titleView = title?.let {
            caption(it).also { view ->
                view.setPadding(dp(16f), 0, dp(16f), dp(7f))
                addView(view, LayoutParams(-1, -2))
            }
        }
        card = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            background = TvStyle.shape(context, cardColor(), radius = 14)
        }
        addView(card, LayoutParams(-1, -2))
        footnoteView = footnote?.let {
            caption(it).also { view ->
                view.setPadding(dp(16f), dp(7f), dp(16f), 0)
                view.setLineSpacing(0f, 1.3f)
                addView(view, LayoutParams(-1, -2))
            }
        }
    }

    private fun caption(value: String) = TextView(context).apply {
        text = value
        textSize = 12f
        includeFontPadding = false
        setTextColor(TvStyle.tertiary)
    }

    /** Appends [row]; its existing focus listener keeps running before the separators update. */
    fun add(row: View) {
        if (rows.isNotEmpty()) {
            val line = View(context).apply { setBackgroundColor(TvStyle.separator) }
            card.addView(line, LayoutParams(-1, maxOf(1, dp(1f))).apply { leftMargin = dp(16f) })
            separators += line
        }
        val index = rows.size
        rows += row
        card.addView(row, LayoutParams(-1, -2))
        val prior = row.onFocusChangeListener
        row.setOnFocusChangeListener { view, focused ->
            prior?.onFocusChange(view, focused)
            if (focused) focusedRow = index else if (focusedRow == index) focusedRow = -1
            separators.forEachIndexed { i, line ->
                line.visibility = if (focusedRow == i || focusedRow == i + 1) View.INVISIBLE else View.VISIBLE
            }
            // Keep the group name (first row) or footnote (last row) on screen while scrolling.
            if (focused && (index == 0 || index == rows.lastIndex) && height > 0) {
                val rowTop = card.top + view.top
                reveal.set(0, if (index == 0) 0 else rowTop, width, if (index == rows.lastIndex) height else rowTop + view.height)
                requestRectangleOnScreen(reveal, true)
            }
        }
    }

    private companion object {
        fun cardColor() = if (TvStyle.current.id == "light") TvStyle.surface else Color.argb(19, 255, 255, 255)
    }
}

/** Capsule bar for [TvVisual.roundProgress]: [full] draws the whole track, else the level's share. */
private class CapsuleBar(color: Int, private val full: Boolean) : Drawable() {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val rect = RectF()
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val h = b.height().toFloat()
        val w = if (full) b.width().toFloat() else b.width() * level / 10000f
        if (w <= 0f) return
        rect.set(b.left.toFloat(), b.top.toFloat(), b.left + maxOf(w, h), b.bottom.toFloat())
        canvas.drawRoundRect(rect, h / 2, h / 2, ink)
    }
    override fun onLevelChange(level: Int): Boolean { invalidateSelf(); return true }
    override fun setAlpha(alpha: Int) { ink.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { ink.colorFilter = colorFilter }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Paints a focusable text control (spec 5.1): focused = [TvStyle.focus] fill with
 * [TvStyle.onFocus] text; selected but unfocused = [TvStyle.raised] with body text (no accent);
 * otherwise the resting surface with [rest]. [shape] picks the outline (BUTTON = capsule).
 */
internal fun paintFocusText(
    view: TextView, focused: Boolean, selected: Boolean = false,
    shape: FocusKind = FocusKind.BUTTON, rest: Int = TvStyle.text,
) {
    view.background = TvStyle.card(view.context, focused, selected, shape)
    view.setTextColor(when {
        focused -> TvStyle.onFocus
        selected -> TvStyle.text
        else -> rest
    })
}

/**
 * One call per text control: paints the current state, installs [TvFocus] ([kind] = scale,
 * [shape] = outline) and keeps [onChange] as the caller's own focus callback. Returns a repaint
 * for state changes made while the view keeps its focus state (e.g. a tab becoming current).
 */
internal fun focusText(
    view: TextView, kind: FocusKind, shape: FocusKind = kind,
    selected: () -> Boolean = { false }, rest: () -> Int = { TvStyle.text },
    onChange: ((Boolean) -> Unit)? = null,
): () -> Unit {
    val paint = { focused: Boolean -> paintFocusText(view, focused, selected(), shape, rest()) }
    paint(view.isFocused)
    TvFocus.apply(view, kind, shape) { focused -> paint(focused); onChange?.invoke(focused) }
    return { paint(view.isFocused) }
}

/**
 * Focusable card holding several texts (comments, producer works): [TvStyle.card] of [kind]
 * (12dp for ROW), and while focused every [TextView] inside switches to [TvStyle.onFocus];
 * each text gets the color it had just before focus back afterwards.
 */
internal fun focusCard(view: View, kind: FocusKind = FocusKind.ROW, onChange: ((Boolean) -> Unit)? = null) {
    val resting = HashMap<TextView, Int>()
    fun ink(node: View, focused: Boolean) {
        if (node is TextView) {
            if (focused) {
                if (node !in resting) resting[node] = node.currentTextColor
                node.setTextColor(TvStyle.onFocus)
            } else resting.remove(node)?.let(node::setTextColor)
        }
        if (node is android.view.ViewGroup) for (i in 0 until node.childCount) ink(node.getChildAt(i), focused)
    }
    view.background = TvStyle.card(view.context, view.isFocused, false, kind)
    TvFocus.apply(view, kind) { focused -> ink(view, focused); onChange?.invoke(focused) }
}
