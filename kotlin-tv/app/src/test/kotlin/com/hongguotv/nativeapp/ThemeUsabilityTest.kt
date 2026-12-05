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
                assertEquals(theme.text, TvVisual.primary)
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
}
