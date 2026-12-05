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
     * Non-poster kinds also swap their background to the matching [TvStyle.card] state.
     */
    fun apply(view: View, kind: FocusKind, onChange: ((Boolean) -> Unit)? = null) {
        view.onFocusChangeListener = View.OnFocusChangeListener { v, focused ->
            val scale = if (focused) kind.scale else 1f
            val lift = if (focused) LIFT_DP * v.resources.displayMetrics.density else 0f
            v.animate().cancel()
            v.animate().scaleX(scale).scaleY(scale).translationZ(lift)
                .setDuration(DURATION_MS).setInterpolator(interpolator).start()
            if (kind != FocusKind.POSTER) v.background = TvStyle.card(v.context, focused, false, kind)
            onChange?.invoke(focused)
        }
    }
}
