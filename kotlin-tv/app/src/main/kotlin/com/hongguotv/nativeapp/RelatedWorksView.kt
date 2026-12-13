// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.*
import com.hongguotv.core.RelatedWork

/** A remote-friendly, independently loaded strip below the episode grid. */
internal class RelatedWorksView(
    context: Context,
    private val upper: List<View>,
    private val loadCover: (ImageView, String) -> Unit,
    private val reserveLabel: (RelatedWork) -> String,
    private val open: (RelatedWork, View) -> Unit,
    private val reload: () -> Unit,
) : LinearLayout(context) {
    private var allDialog: AlertDialog? = null
    private var refreshButton: TextView? = null
    private val labels = mutableListOf<Pair<RelatedWork, TextView>>()

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float = 15f) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(TvStyle.text)
            includeFontPadding = false
        }

    /** Capsule action (刷新 / 全部季): white focus capsule with dark text, 1.06. */
    private fun capsule(view: TextView) = view.apply {
        id = View.generateViewId()
        isFocusable = true
        isFocusableInTouchMode = false
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = TvStyle.card(context, false, kind = FocusKind.BUTTON)
        TvFocus.apply(this, FocusKind.BUTTON) { focused -> setTextColor(if (focused) TvStyle.onFocus else TvStyle.text) }
    }

    /** Artwork frame whose 2dp focus ring is a cached foreground over the image. */
    private fun artwork(image: ImageView) = FrameLayout(context).apply {
        background = TvStyle.shape(context, TvStyle.surface, radius = 12)
        clipToOutline = true
        addView(image, FrameLayout.LayoutParams(-1, -1))
    }

    private var ring: android.graphics.drawable.Drawable? = null
    private fun ring() = ring ?: TvStyle.card(context, true, kind = FocusKind.POSTER).also { ring = it }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(0, dp(14), 0, dp(12))
        loading()
    }

    private fun reset(status: String) {
        removeAllViews()
        labels.clear()
        val heading =
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        heading.addView(label("相关作品", 15f).apply { setTypeface(null, android.graphics.Typeface.BOLD) }, LayoutParams(0, -2, 1f))
        val refresh =
            capsule(label("刷新", 13.5f)).apply {
                setOnClickListener { reload() }
                nextFocusUpId = upper.lastOrNull()?.id ?: id
            }
        refreshButton = refresh
        heading.addView(refresh)
        addView(heading)
        if (status.isNotBlank())
            addView(
                label(status, 12.5f).apply {
                    setTextColor(TvStyle.muted)
                    setPadding(0, dp(8), 0, dp(8))
                }
            )
        upper.takeLast(10).forEach { it.nextFocusDownId = refresh.id }
    }

    fun loading() {
        reset("正在加载相关作品…")
    }

    fun failed() {
        reset("相关作品暂时无法加载，可按刷新重试；当前剧集仍可正常观看。")
    }

    fun show(rows: List<RelatedWork>) {
        reset(if (rows.isEmpty()) "暂无相关剧集" else "左右选择其他季；待上线作品可预约")
        if (rows.isEmpty()) return
        val allButton = capsule(label("全部季 / 相关作品 · ${rows.size} 项 ›", 13.5f)).apply {
            setOnClickListener { showAll(rows, this) }
        }
        addView(allButton, LayoutParams(-2, dp(34)).apply { leftMargin = dp(4) })
        val scroll =
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
            }
        // Room for the focused card's 1.08 scale (150dp wide → ~6dp per side).
        val line = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(10), dp(8), dp(8))
        }
        scroll.addView(line)
        addView(scroll)
        val cards =
            rows.map { work ->
                val card =
                    LinearLayout(context).apply {
                        orientation = VERTICAL
                        id = View.generateViewId()
                        tag = work.series.id
                        isFocusable = true
                        isFocusableInTouchMode = false
                        contentDescription = work.series.title + "，" + work.label
                    }
                val image =
                    ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                // Landscape card, 150×84dp (spec 5.4); centre-crop keeps the cover's middle.
                val frame = artwork(image)
                card.addView(frame, LayoutParams(dp(CARD_W), dp(CARD_H)))
                loadCover(image, work.series.cover)
                card.addView(
                    label(work.series.title, 12.5f).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                    LayoutParams(-1, -2).apply { topMargin = dp(8) },
                )
                card.addView(label(work.season, 11.5f).apply { setTextColor(TvStyle.tertiary) },
                    LayoutParams(-1, -2).apply { topMargin = dp(3) })
                val status = label(if (work.upcoming) reserveLabel(work) else "已上线 · 查看剧集", 11.5f).apply {
                    setTextColor(TvStyle.tertiary)
                }
                card.addView(status, LayoutParams(-1, -2).apply { topMargin = dp(2) })
                labels += work to status
                card.setOnClickListener { open(work, card) }
                TvFocus.apply(card, FocusKind.POSTER) { focused ->
                    frame.foreground = if (focused) ring() else null
                    val view = card
                    if (focused) {
                        loadCover(image, work.series.cover)
                        view.requestRectangleOnScreen(
                            android.graphics.Rect(0, 0, view.width, view.height),
                            false,
                        )
                    }
                }
                line.addView(card, LayoutParams(dp(CARD_W), -2).apply { rightMargin = dp(16) })
                card
            }
        cards.forEachIndexed { index, card ->
            card.nextFocusLeftId = cards.getOrNull(index - 1)?.id ?: card.id
            card.nextFocusRightId = cards.getOrNull(index + 1)?.id ?: card.id
            card.nextFocusUpId = allButton.id
            card.nextFocusDownId = card.id
        }
        refreshButton?.nextFocusDownId = allButton.id
        allButton.nextFocusUpId = refreshButton?.id ?: allButton.id
        allButton.nextFocusDownId = cards.first().id
        upper.takeLast(10).forEachIndexed { index, view ->
            view.nextFocusDownId = cards[minOf(index, cards.lastIndex)].id
        }
    }

    private fun showAll(rows: List<RelatedWork>, anchor: View) {
        allDialog?.dismiss()
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = TvVisual.panel(context, modal = true)
        }
        panel.addView(label("全部季 / 相关作品 · ${rows.size} 项", 20f))
        val grid = GridLayout(context).apply {
            columnCount = 4
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val cells = rows.map { work ->
            LinearLayout(context).apply {
                orientation = VERTICAL
                id = View.generateViewId()
                isFocusable = true
                setPadding(dp(6), dp(6), dp(6), dp(6))
                contentDescription = work.series.title + "，" + work.label
                tag = "all-${work.series.id}"
                val poster = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val frame = artwork(poster)
                addView(frame, LayoutParams(-1, dp(164)))
                loadCover(poster, work.series.cover)
                addView(label(work.series.title, 13f).apply {
                    maxLines = 2
                    minLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(label(if (work.upcoming) reserveLabel(work) else work.label, 12f))
                TvFocus.apply(this, FocusKind.POSTER) { focused ->
                    frame.foreground = if (focused) ring() else null
                    if (focused) loadCover(poster, work.series.cover)
                }
                setOnClickListener { allDialog?.dismiss(); open(work, anchor) }
            }.also { cell -> grid.addView(cell, GridLayout.LayoutParams().apply {
                width = dp(148); height = -2
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }) }
        }
        cells.forEachIndexed { i, cell ->
            cell.nextFocusLeftId = if (i % 4 > 0) cells[i - 1].id else cell.id
            cell.nextFocusRightId = if (i % 4 < 3) cells.getOrNull(i + 1)?.id ?: cell.id else cell.id
            cell.nextFocusUpId = cells.getOrNull(i - 4)?.id ?: cell.id
            cell.nextFocusDownId = cells.getOrNull(i + 4)?.id ?: cell.id
        }
        panel.addView(ScrollView(context).apply { clipChildren = false; clipToPadding = false; addView(grid) }, LayoutParams(-1, 0, 1f))
        val dialog = AlertDialog.Builder(context).setView(panel).create()
        allDialog = dialog
        dialog.setOnDismissListener {
            if (allDialog === dialog) allDialog = null
            if (anchor.isAttachedToWindow) anchor.requestFocus()
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(dp(680), minOf(dp(420), (resources.displayMetrics.heightPixels * .85f).toInt()))
        cells.firstOrNull()?.requestFocus()
    }

    override fun onDetachedFromWindow() {
        allDialog?.dismiss()
        allDialog = null
        super.onDetachedFromWindow()
    }

    fun refreshLabels() {
        labels.forEach { (work, view) -> if (work.upcoming) view.text = reserveLabel(work) }
    }

    private companion object {
        const val CARD_W = 150
        const val CARD_H = 84
    }
}
