package com.hongguotv.nativeapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ThemeUsabilityTest {
    @Test fun informationDialogsUseReadableTextInEveryTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val tools = TvTools(activity)
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                tools.info("提示", "这是一条重要提示", null)
                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                assertEquals(theme.label, theme.text,
                    dialog.findViewById<TextView>(android.R.id.message).currentTextColor)
                tools.close()
            }
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            tools.destroy()
            controller.pause().stop().destroy()
        }
    }

    @Test fun savedThemeRestoresAndUnknownThemeFallsBack() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                TvStyle.load(activity)
                assertEquals(theme, TvStyle.current)
                assertEquals(theme.text, TvStyle.text)
            }
            activity.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .edit().putString("theme", "removed-theme").commit()
            TvStyle.load(activity)
            assertEquals("dark", TvStyle.current.id)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            controller.pause().stop().destroy()
        }
    }

    @Test fun updateWindowUsesTheApplicationPalette() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val updater = AppUpdater(activity) { false }
        try {
            updater.resume()
            for (palette in TvStyle.themes) {
                TvStyle.select(activity, palette)
                updater.show(null)
                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                val panelId = dialog.context.resources.getIdentifier("parentPanel", "id", "android")
                val panel = dialog.findViewById<View>(panelId)
                val surface = panel.background as android.graphics.drawable.GradientDrawable
                // Apple-style dialogs sit on an opaque panel (surface flattened over the background).
                assertEquals(TvVisual.panelColor, surface.color!!.defaultColor)
                val checkbox = views(dialog.window!!.decorView).filterIsInstance<CheckBox>().single()
                assertEquals(palette.text, checkbox.currentTextColor)
                assertEquals(palette.accent, checkbox.buttonTintList!!.getColorForState(
                    intArrayOf(android.R.attr.state_checked), 0,
                ))
                assertEquals(palette.text, dialog.getButton(AlertDialog.BUTTON_POSITIVE).currentTextColor)
                dialog.dismiss()
            }
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            updater.destroy()
            controller.pause().stop().destroy()
        }
    }

    @Test fun playbackControlsStayReadableOverTheDarkPlayerInLightTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            TvStyle.select(activity, TvStyle.themes.single { it.id == "light" })
            val colors = mutableListOf<Int>()
            val canvas = object : Canvas() {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                    colors += paint.color
                }
            }
            val speed = PlaybackIconButton(activity, "speed").apply { text = "倍速 1×" }
            speed.layout(0, 0, 100, 50)
            speed.draw(canvas)
            assertEquals(listOf(Color.WHITE), colors)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            controller.pause().stop().destroy()
        }
    }

    @Test fun onlyTwoAppleThemesRemain() {
        assertEquals(listOf("dark", "light"), TvStyle.themes.map { it.id })
        assertEquals(listOf("深色", "浅色"), TvStyle.themes.map { it.label })
        val dark = TvStyle.themes.first()
        assertEquals(Color.BLACK, dark.background)
        assertEquals(Color.parseColor("#F5F5F7"), dark.text)
        assertEquals(Color.parseColor("#FF5A4E"), dark.accent)
        assertEquals(Color.parseColor("#30D158"), dark.positive)
        assertEquals(Color.WHITE, dark.focus)
    }

    @Test fun everyThemeKeepsReadableContrast() {
        TvStyle.themes.forEach {
            assertTrue(it.label, TvStyle.contrast(it.text, it.background) >= 4.5)
            assertTrue(it.label, TvStyle.contrast(it.onFocus, it.focus) >= 4.5)
            assertTrue(it.label, TvStyle.contrast(it.muted, it.background) >= 4.5)
        }
    }

    @Test fun legacySandThemeFallsBackToDark() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            listOf("sand", "forest", "ocean").forEach { legacy ->
                activity.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                    .edit().putString("theme", legacy).commit()
                TvStyle.load(activity)
                assertEquals(legacy, "dark", TvStyle.current.id)
            }
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            controller.pause().stop().destroy()
        }
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }

    /** [top] (translucent) painted over the opaque [under]. */
    private fun over(top: Int, under: Int): Int {
        val k = Color.alpha(top) / 255.0
        fun mix(f: Int, u: Int) = Math.round(f * k + u * (1 - k)).toInt()
        return Color.rgb(mix(Color.red(top), Color.red(under)), mix(Color.green(top), Color.green(under)),
            mix(Color.blue(top), Color.blue(under)))
    }

    /**
     * Worst case behind the detail page's text: the cover is solid black (light theme) or solid
     * white (dark theme) and the text sits where the page's single gradient is thinnest.
     */
    private fun worstDetailBackground(activity: Activity, cover: Int): Int {
        val source = android.graphics.Bitmap.createBitmap(96, 136, android.graphics.Bitmap.Config.ARGB_8888)
            .apply { eraseColor(cover) }
        val blurred = StaticBlur.render(source, TvStyle.background)
        val pixel = blurred.getPixel(blurred.width / 2, blurred.height / 2)
        val layers = detailBackdropDrawable(activity, blurred) as android.graphics.drawable.LayerDrawable
        val scrim = (0 until layers.numberOfLayers).map { layers.getDrawable(it) }
            .filterIsInstance<android.graphics.drawable.GradientDrawable>().single()
        val thinnest = scrim.colors!!.minByOrNull { Color.alpha(it) }!!
        return over(thinnest, pixel)
    }

    @Test fun detailTextStaysReadableOverTheWorstBlurredCoverInTheLightTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            TvStyle.select(activity, TvStyle.themes.single { it.id == "light" })
            val back = worstDetailBackground(activity, Color.BLACK)
            assertTrue("body (muted) ${TvStyle.contrast(TvStyle.muted, back)}", TvStyle.contrast(TvStyle.muted, back) >= 4.5)
            assertTrue("title ${TvStyle.contrast(TvStyle.text, back)}", TvStyle.contrast(TvStyle.text, back) >= 3.0)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            controller.pause().stop().destroy()
        }
    }

    @Test fun detailTextStaysReadableOverTheWorstBlurredCoverInTheDarkTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        try {
            TvStyle.select(activity, TvStyle.themes.single { it.id == "dark" })
            val back = worstDetailBackground(activity, Color.WHITE)
            assertTrue("title ${TvStyle.contrast(TvStyle.text, back)}", TvStyle.contrast(TvStyle.text, back) >= 4.5)
            // Two gradients used to leave about 2.7:1 for muted text at the top-right corner.
            assertTrue("body (muted) ${TvStyle.contrast(TvStyle.muted, back)}", TvStyle.contrast(TvStyle.muted, back) >= 3.0)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
            controller.pause().stop().destroy()
        }
    }
}
