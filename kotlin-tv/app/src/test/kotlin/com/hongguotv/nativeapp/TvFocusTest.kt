package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TvFocusTest {
    private fun host(): Pair<Activity, FrameLayout> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        return activity to root
    }

    private fun focusable(activity: Activity, root: FrameLayout): TextView =
        TextView(activity).apply { isFocusable = true; root.addView(this) }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)

    @Test fun focusScalesByKindAndRestores() {
        val (activity, root) = host()
        val other = focusable(activity, root)
        val view = focusable(activity, root)
        TvFocus.apply(view, FocusKind.EPISODE)
        other.requestFocus()
        view.requestFocus()
        settle()
        assertEquals(1.10f, view.scaleX, .001f)
        assertEquals(1.10f, view.scaleY, .001f)
        assertEquals(6 * activity.resources.displayMetrics.density, view.translationZ, .01f)
        other.requestFocus()
        settle()
        assertEquals(1f, view.scaleX, .001f)
        assertEquals(0f, view.translationZ, .001f)
    }

    @Test fun applyKeepsTheCallersFocusCallback() {
        val (activity, root) = host()
        val other = focusable(activity, root)
        val view = focusable(activity, root)
        val seen = mutableListOf<Boolean>()
        TvFocus.apply(view, FocusKind.POSTER) { seen += it }
        other.requestFocus()
        view.requestFocus()
        other.requestFocus()
        assertEquals(listOf(true, false), seen)
    }

    @Test fun cardDrawablesShareStatePerThemeAndKind() {
        val (activity, _) = host()
        try {
            val a = TvStyle.card(activity, true, kind = FocusKind.ROW).constantState
            val b = TvStyle.card(activity, true, kind = FocusKind.ROW).constantState
            assertSame(a, b)
            val rail = TvStyle.card(activity, true, kind = FocusKind.RAIL).constantState
            assertNotSame(a, rail)
            TvStyle.select(activity, TvStyle.themes.first { it.id == "light" })
            assertNotSame(a, TvStyle.card(activity, true, kind = FocusKind.ROW).constantState)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
        }
    }

    @Test fun focusedButtonUsesFocusFillAndPosterKeepsImage() {
        val (activity, _) = host()
        val button = TvStyle.card(activity, true, kind = FocusKind.BUTTON) as GradientDrawable
        assertEquals(TvStyle.focus, button.color!!.defaultColor)
        val poster = TvStyle.card(activity, true, kind = FocusKind.POSTER) as GradientDrawable
        assertEquals(Color.TRANSPARENT, poster.color!!.defaultColor)
        val selected = TvStyle.card(activity, false, selected = true, kind = FocusKind.BUTTON) as GradientDrawable
        assertEquals(TvStyle.raised, selected.color!!.defaultColor)
    }

    @Test fun pillsAreCachedAndRoundCapsule() {
        val (activity, _) = host()
        val a = TvStyle.pill(activity, TvStyle.raised)
        assertSame(a.constantState, TvStyle.pill(activity, TvStyle.raised).constantState)
        assertNotSame(a.constantState, TvStyle.pill(activity, TvStyle.surface).constantState)
    }
}
