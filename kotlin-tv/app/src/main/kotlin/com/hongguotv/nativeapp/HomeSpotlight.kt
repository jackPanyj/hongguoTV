// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Apple TV–style home hero (spec 5.3): a static blurred backdrop across the full width, copy on
 * the left, the original cover on the right. Its height is fixed at construction so the first
 * frame never jumps; [showText] swaps the copy at once and [show] crossfades the backdrop.
 */
internal class HomeSpotlight(
    context: Context,
    private val cover: (ImageView, String) -> Unit,
    private val open: (HeroTarget, Boolean) -> Unit,
) : FrameLayout(context) {
    companion object {
        const val FADE_MS = 200L

        /** "第 N 集 · 进度 · 类型 · 总集数" from the card's own data; no detail request. */
        fun meta(target: HeroTarget): String {
            val label = target.entry?.label.orEmpty()
            val progress = if (label.startsWith("第 ")) label else ""
            val other = if (progress.isEmpty() && "长按" !in label && label != "查看剧集") label else ""
            return listOf(progress, target.series.tags, target.series.badge, other)
                .flatMap { it.split('·') }
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(" · ")
        }

        fun hasProgress(entry: HomeScreen.Entry?) =
            entry != null && (entry.progress != null || entry.resume && entry.label.startsWith("第 "))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** 55% of the screen height, reserved before any content arrives. */
    val heroHeight = (resources.displayMetrics.heightPixels * .55f).toInt()
    internal val backdrop = FrameLayout(context)
    internal val eyebrow: TextView
    internal val title: TextView
    internal val meta: TextView
    internal val image: ImageView
    val play: TextView
    val detail: TextView
    var target: HeroTarget? = null
        private set
    private var coverUrl: String? = null
    private var backdropBitmap: Bitmap? = null
    /** Called with the current target when its cover image has loaded into [image]. */
    var onCoverShown: ((HeroTarget) -> Unit)? = null

    /**
     * One backdrop layer (blur + two gradients). It sits on a hardware layer: the three
     * full-width fills are rasterised once into a texture, and every later frame (scrolling the
     * rows, the 200ms crossfade's alpha) composites that one texture. Drawn directly, the weak
     * MiTV GPU paid for all three fills per layer per frame, and the crossfade's two stacked
     * layers made it miss frames (spec 6.6).
     */
    private class Layer(context: Context) : View(context) {
        init { setLayerType(LAYER_TYPE_HARDWARE, null) }

        override fun hasOverlappingRendering() = false
    }

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heroHeight)
        clipChildren = false
        clipToPadding = false
        addView(backdrop, LayoutParams(-1, -1))
        backdrop.addView(Layer(context).apply { background = blurredBackdropDrawable(context, null) }, LayoutParams(-1, -1))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(32), dp(34), dp(44), 0)
        }
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        fun label(size: Float, color: Int, lines: Int = 1) = TextView(context).apply {
            textSize = size
            setTextColor(color)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        eyebrow = label(12f, TvStyle.accent).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = .05f
        }
        title = label(32f, TvStyle.text, 2).apply { setTypeface(typeface, Typeface.BOLD) }
        meta = label(13f, TvStyle.muted)
        info.addView(eyebrow)
        info.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        info.addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val actions = LinearLayout(context).apply { clipChildren = false; clipToPadding = false }
        fun action(resume: Boolean) = label(14f, TvStyle.text).apply {
            id = View.generateViewId()
            isFocusable = true
            isClickable = true
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(18), 0, dp(18), 0)
            background = TvStyle.card(context, false, kind = FocusKind.BUTTON)
            TvFocus.apply(this, FocusKind.BUTTON) { focused -> setTextColor(if (focused) TvStyle.onFocus else TvStyle.text) }
            setOnClickListener { target?.let { open(it, resume) } }
        }
        play = action(true).apply { text = "▶ 播放"; tag = "home:spotlight:play" }
        detail = action(false).apply { text = "查看详情"; tag = "home:spotlight:detail" }
        actions.addView(play, LinearLayout.LayoutParams(-2, dp(36)))
        actions.addView(detail, LinearLayout.LayoutParams(-2, dp(36)).apply { leftMargin = dp(12) })
        play.nextFocusRightId = detail.id
        detail.nextFocusLeftId = play.id
        info.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) })
        content.addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(12); rightMargin = dp(24) })

        image = CoverImageView(context).apply {
            onImage = { target?.let { onCoverShown?.invoke(it) } }
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            val radius = 14 * resources.displayMetrics.density
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
            translationZ = 12 * resources.displayMetrics.density
        }
        content.addView(image, LinearLayout.LayoutParams(dp(150), dp(214)))
        addView(content, LayoutParams(-1, -1))
    }

    /** Swap eyebrow, title, meta, buttons and cover right away; the backdrop is left as it is. */
    fun showText(next: HeroTarget) {
        if (next == target) return
        target = next
        eyebrow.text = next.shelfTitle
        title.text = next.series.title
        meta.text = meta(next)
        play.text = if (hasProgress(next.entry)) "▶ 继续观看" else "▶ 播放"
        contentDescription = "${next.shelfTitle}，${next.series.title}"
        if (next.series.cover != coverUrl) {
            coverUrl = next.series.cover
            if (next.series.cover.isBlank()) image.setImageDrawable(null)
            cover(image, next.series.cover)
        }
        for (view in listOf(eyebrow, title, meta, image)) {
            view.animate().cancel()
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(FADE_MS).start()
        }
    }

    /**
     * Show [next] with its blurred [small] cover (null = gradients only, e.g. an empty cover).
     * A new backdrop layer fades in over the old one, which is removed once it is covered.
     */
    fun show(next: HeroTarget, small: Bitmap?) {
        showText(next)
        if (small === backdropBitmap && backdrop.childCount > 0) return
        backdropBitmap = small
        val layer = Layer(context).apply {
            background = blurredBackdropDrawable(context, small)
            alpha = 0f
        }
        backdrop.addView(layer, LayoutParams(-1, -1))
        layer.animate().alpha(1f).setDuration(FADE_MS).withEndAction {
            val index = backdrop.indexOfChild(layer)
            if (index > 0) backdrop.removeViews(0, index)
        }.start()
    }
}
