// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.view.View
import android.view.animation.DecelerateInterpolator

/** How much a view grows when it takes focus; also selects the card shape in [TvStyle.card]. */
internal enum class FocusKind(val scale: Float) {
    POSTER(1.08f), EPISODE(1.10f), BUTTON(1.06f), RAIL(1.04f), ROW(1.02f)
}

/** The single place that animates focus: scale + translationZ, 120ms decelerate, GPU only. */
internal object TvFocus {
    const val DURATION_MS = 120L
    private const val LIFT_DP = 6f
    private val interpolator = DecelerateInterpolator()

    /**
     * Installs the focus listener. [onChange] runs after the animation is started so callers
     * keep their own side effects (text colors, spotlight updates) without owning a listener.
     * Non-poster kinds also swap their background to the matching [TvStyle.card] state; [shape]
     * picks that card's outline when it differs from the scale kind (keyboard keys: BUTTON scale
     * on a 12dp ROW block; picker rows: ROW scale on a BUTTON capsule).
     */
    fun apply(view: View, kind: FocusKind, shape: FocusKind = kind, onChange: ((Boolean) -> Unit)? = null) {
        view.onFocusChangeListener = View.OnFocusChangeListener { v, focused ->
            animate(v, kind, focused)
            if (shape != FocusKind.POSTER) v.background = TvStyle.card(v.context, focused, false, shape)
            onChange?.invoke(focused)
        }
    }

    /** Starts the 120ms scale/lift animation; also used by adapter views whose cards never own focus. */
    fun animate(v: View, kind: FocusKind, focused: Boolean) {
        val scale = if (focused) kind.scale else 1f
        val lift = if (focused) LIFT_DP * v.resources.displayMetrics.density else 0f
        v.animate().cancel()
        v.animate().scaleX(scale).scaleY(scale).translationZ(lift)
            .setDuration(DURATION_MS).setInterpolator(interpolator).start()
    }

    /** Jumps straight to the focused/unfocused scale (recycled adapter views must not animate). */
    fun snap(v: View, kind: FocusKind, focused: Boolean) {
        v.animate().cancel()
        val scale = if (focused) kind.scale else 1f
        v.scaleX = scale
        v.scaleY = scale
        v.translationZ = if (focused) LIFT_DP * v.resources.displayMetrics.density else 0f
    }
}
