package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-mdpi")
class TvChoiceDialogOpacityTest {
    private fun fill(d: android.graphics.drawable.Drawable?) = (d as GradientDrawable).color!!.defaultColor

    @Test fun panelAndOptionRowsAreOpaqueInEveryTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val tools = TvTools(activity)
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                tools.choose("界面主题", listOf("深色", "浅色", "其他"), null, {}, selected = 0)
                val root = ShadowAlertDialog.getLatestAlertDialog().findViewById<View>(android.R.id.content)
                val first = root.findViewWithTag<LinearLayout>("choice-0")
                val unfocused = listOf(first, root.findViewWithTag<LinearLayout>("choice-1"), root.findViewWithTag<LinearLayout>("choice-2"))
                // Focus sits on the selected row (0); rows 1 and 2 are unfocused, 0 is checked-and-focused.
                unfocused.drop(1).forEach {
                    assertEquals("${theme.id} row ${it.tag}", 255, Color.alpha(fill(it.background)))
                }
                unfocused[2].requestFocus()
                assertEquals("${theme.id} checked row", 255, Color.alpha(fill(unfocused[0].background)))
                var p: View? = first.parent as View
                while (p != null && p.background !is GradientDrawable) p = p.parent as? View
                assertEquals("${theme.id} panel", 255, Color.alpha(fill(p!!.background)))
                tools.close()
            }
        } finally { TvStyle.select(activity, TvStyle.themes.first()); tools.destroy(); controller.pause().stop().destroy() }
    }
}
