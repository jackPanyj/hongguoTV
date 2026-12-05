// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.*

/** Shared episode ranges, grid and focus paths for detail and playback. */
internal class EpisodeSelectorView(
    context: Context,
    count: Int,
    current: Int,
    val group: Int,
    lastWatched: Int?,
    lastCompleted: Boolean,
    onGroup: (Int) -> Unit,
    onJump: (Int, View) -> Unit,
    onSelect: (Int) -> Unit,
    private val transparent: Boolean = false,
    private val showJump: Boolean = true,
    columns: Int = 10,
    private val touchMode: Boolean = false,
) : LinearLayout(context) {
    val groupButtons = mutableListOf<TextView>()
    val episodes = mutableListOf<View>()
    val jump: TextView
    private var focusedEpisode = if (current / 20 == group) current else group * 20
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    /** Number on top, the existing marker (当前 / 上次 / 已看) underneath at 9.5sp. */
    private fun tileText(number: String, marker: String?, markerColor: Int): CharSequence {
        if (marker == null) return number
        return SpannableString("$number\n$marker").apply {
            val from = number.length + 1
            setSpan(RelativeSizeSpan(MARKER_SP / TILE_SP), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(markerColor), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Tiles share the row by weight, so every column always fits; see [TileRow] for the 74dp cap. */
    private fun tileParams() = LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(10) }

    /**
     * Episode row. On the detail page its width is capped so each tile is at most 74dp wide
     * (spec 5.4); a narrower screen shrinks the tiles instead of clipping the last columns.
     * The player panel ([maxWidth] = 0) keeps the full available width.
     */
    private class TileRow(context: Context, private val maxWidth: Int) : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var spec = widthMeasureSpec
            if (maxWidth > 0) {
                val size = MeasureSpec.getSize(widthMeasureSpec)
                val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) maxWidth
                    else minOf(size, maxWidth)
                spec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
            }
            super.onMeasure(spec, heightMeasureSpec)
        }
    }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        val maxGroup = (count - 1).coerceAtLeast(0) / 20
        jump = TextView(context).apply {
            id = View.generateViewId()
            text = "跳转集数"
            textSize = 13f
            gravity = Gravity.CENTER
            includeFontPadding = false
            isFocusable = true
            isFocusableInTouchMode = !touchMode
            isClickable = true
            setPadding(dp(16), 0, dp(16), 0)
            background = TvStyle.card(context, false, kind = FocusKind.BUTTON)
            setTextColor(TvStyle.text)
            TvFocus.apply(this, FocusKind.BUTTON) { focused -> setTextColor(if (focused) TvStyle.onFocus else TvStyle.text) }
            setOnClickListener { onJump(focusedEpisode, this) }
        }
        val labels = (0..maxGroup).map { index -> "${index * 20 + 1}–${minOf((index + 1) * 20, count)}" }
        val ranges = segmentedControl(context, labels, group, { index -> if (index != group) onGroup(index) },
            if (showJump) jump else null, transparent)
        labels.indices.forEach { index ->
            val cell = ranges.findViewWithTag<TextView>("segment-$index")
            cell.tag = "episode-group-$index"
            cell.contentDescription = "第 ${index * 20 + 1} 至 ${minOf((index + 1) * 20, count)} 集分组"
            cell.isFocusableInTouchMode = !touchMode
            groupButtons += cell
        }
        addView(ranges, LayoutParams(-1, dp(46)))
        addView(TextView(context).apply {
            text = if (touchMode) "点按集数播放" else "高亮为当前集 · 上次为续播位置 · 方向键选择，确定播放"
            textSize = 12f
            setTextColor(if (transparent) Overlay.muted else TvStyle.muted)
            setPadding(dp(6), dp(4), 0, dp(4))
        })
        (group * 20 until minOf((group + 1) * 20, count)).toList().chunked(columns).forEach { numbers ->
            val rowPadding = dp(6) * 2
            // The last column has no right margin, so the cap is exactly columns × 74dp plus gaps.
            val row = TileRow(context, if (transparent) 0 else columns * dp(74) + (columns - 1) * dp(10) + rowPadding).apply {
                clipChildren = false
                clipToPadding = false
                // 1.10 focus scale on a 74×50 tile overflows by ~4dp per side.
                setPadding(dp(6), dp(5), dp(6), dp(5))
            }
            numbers.forEach { index ->
                val marker = when {
                    index == current -> "当前"
                    index == lastWatched -> if (lastCompleted) "已看" else "上次"
                    else -> null
                }
                val number = "${index + 1}"
                val normal = tileText(number, marker, when {
                    transparent -> if (index == current) Overlay.accent else Overlay.muted
                    else -> if (index == current) TvStyle.accent else TvStyle.muted
                })
                val focusedText = tileText(number, marker, if (transparent) Overlay.onFocus else TvStyle.onFocus)
                val cell = TextView(context).apply {
                    id = View.generateViewId()
                    tag = "episode-$index"
                    text = normal
                    textSize = TILE_SP
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    isFocusable = true
                    isFocusableInTouchMode = !touchMode
                    isClickable = true
                    isSelected = index == current
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                    contentDescription = "第 ${index + 1} 集"
                    fun paint(focused: Boolean) {
                        // Over video (player panel) unfocused tiles stay clear, as before the restyle.
                        background = when {
                            transparent -> if (focused) Overlay.tile(context) else null
                            else -> TvStyle.card(context, focused, isSelected, FocusKind.EPISODE,
                                unfocusedFill = if (isSelected) TvStyle.currentTile else null)
                        }
                        setTextColor(when {
                            transparent -> if (focused) Overlay.onFocus else if (isSelected) Overlay.accent else Overlay.text
                            focused -> TvStyle.onFocus
                            else -> TvStyle.text
                        })
                        text = if (focused) focusedText else normal
                    }
                    paint(false)
                    TvFocus.apply(this, FocusKind.EPISODE) { focused ->
                        paint(focused)
                        if (focused) focusedEpisode = index
                    }
                    setOnClickListener { onSelect(index) }
                }
                row.addView(cell, tileParams())
                episodes += cell
            }
            repeat(columns - numbers.size) { row.addView(Space(context), tileParams()) }
            (row.getChildAt(row.childCount - 1).layoutParams as LayoutParams).rightMargin = 0
            addView(row, LayoutParams(-1, -2))
        }
        val activeGroup = groupButtons[group.coerceIn(groupButtons.indices)]
        groupButtons.forEachIndexed { i, cell ->
            cell.nextFocusLeftId = groupButtons.getOrNull(i - 1)?.id ?: cell.id
            cell.nextFocusRightId = groupButtons.getOrNull(i + 1)?.id ?: if (showJump) jump.id else cell.id
            cell.nextFocusUpId = cell.id
            cell.nextFocusDownId = episodes.firstOrNull()?.id ?: cell.id
        }
        jump.nextFocusLeftId = groupButtons.last().id
        jump.nextFocusRightId = jump.id
        jump.nextFocusUpId = jump.id
        jump.nextFocusDownId = episodes.firstOrNull()?.id ?: jump.id
        episodes.forEachIndexed { i, cell ->
            cell.nextFocusLeftId = if (i % columns == 0) cell.id else episodes[i - 1].id
            cell.nextFocusRightId = if (i % columns == columns - 1 || i == episodes.lastIndex) cell.id else episodes[i + 1].id
            cell.nextFocusUpId = if (i >= columns) episodes[i - columns].id else activeGroup.id
            cell.nextFocusDownId = episodes.getOrNull(i + columns)?.id ?: cell.id
        }
    }

    private companion object {
        const val TILE_SP = 16f
        const val MARKER_SP = 9.5f
    }
}
