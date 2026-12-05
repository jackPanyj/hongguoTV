// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class SettingsGroupsTest {
    private fun get(target: Any, name: String) =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private fun host(): Pair<Activity, LinearLayout> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(root)
        return activity to root
    }

    private fun focusableRow(activity: Activity, label: String) = TextView(activity).apply {
        id = View.generateViewId()
        text = label
        isFocusable = true
        isFocusableInTouchMode = true
        TvFocus.apply(this, FocusKind.ROW)
    }

    @Test fun groupDrawsInsetSeparatorsBetweenRowsOnly() {
        val (activity, root) = host()
        val density = activity.resources.displayMetrics.density
        val group = SettingsGroup(activity, "画质", "说明文字")
        val rows = listOf("一", "二", "三").map { focusableRow(activity, it) }
        rows.forEach(group::add)
        root.addView(group)
        assertEquals(2, group.separators.size)
        // Rows and separators alternate inside the card: row, separator, row, separator, row.
        assertEquals(listOf(rows[0], group.separators[0], rows[1], group.separators[1], rows[2]),
            (0 until group.card.childCount).map { group.card.getChildAt(it) })
        group.separators.forEach { line ->
            val params = line.layoutParams as LinearLayout.LayoutParams
            assertEquals((16 * density).toInt(), params.leftMargin)
            assertEquals(0, params.rightMargin)
            assertTrue(params.height in 1..(1 * density).toInt().coerceAtLeast(1))
            assertEquals(View.VISIBLE, line.visibility)
        }
        val card = group.card.background as GradientDrawable
        assertEquals(14 * density, card.cornerRadius, .01f)
        assertEquals(Color.argb(19, 255, 255, 255), card.color!!.defaultColor)
        assertEquals("画质", group.titleView!!.text.toString())
        assertEquals(TvStyle.tertiary, group.titleView!!.currentTextColor)
        assertEquals("说明文字", group.footnoteView!!.text.toString())
        assertEquals(TvStyle.tertiary, group.footnoteView!!.currentTextColor)
        // Group name and footnote sit outside the rounded card.
        assertEquals(listOf(group.titleView, group.card, group.footnoteView),
            (0 until group.childCount).map { group.getChildAt(it) })
        assertNull(SettingsGroup(activity, null, null).run { titleView ?: footnoteView })
    }

    @Test fun focusedRowHidesNeighbourSeparators() {
        val (activity, root) = host()
        val outside = TextView(activity).apply { isFocusable = true; root.addView(this) }
        val group = SettingsGroup(activity, null, null)
        val rows = (1..4).map { focusableRow(activity, "行$it") }
        val seen = mutableListOf<Boolean>()
        // The row's own listener (TvFocus + caller callback) keeps working after add().
        TvFocus.apply(rows[1], FocusKind.ROW) { seen += it }
        rows.forEach(group::add)
        root.addView(group)
        fun visibility() = group.separators.map { it.visibility }
        outside.requestFocus()
        assertEquals(List(3) { View.VISIBLE }, visibility())
        rows[1].requestFocus()
        assertEquals(listOf(View.INVISIBLE, View.INVISIBLE, View.VISIBLE), visibility())
        rows[3].requestFocus()
        assertEquals(listOf(View.VISIBLE, View.VISIBLE, View.INVISIBLE), visibility())
        outside.requestFocus()
        assertEquals(List(3) { View.VISIBLE }, visibility())
        assertEquals(listOf(true, false), seen)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        assertEquals(1f, rows[1].scaleX, .001f)
    }

    @Test fun switchUsesPositiveColorWhenOn() {
        val (activity, root) = host()
        val density = activity.resources.displayMetrics.density
        val switch = AppleSwitch(activity)
        root.addView(switch, LinearLayout.LayoutParams(-2, -2))
        switch.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        assertEquals((42 * density).toInt(), switch.measuredWidth)
        assertEquals((25 * density).toInt(), switch.measuredHeight)
        switch.layout(0, 0, switch.measuredWidth, switch.measuredHeight)
        val tracks = mutableListOf<Int>()
        val recorder = object : Canvas() {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { tracks += paint.color }
        }
        assertFalse(switch.isChecked)
        switch.draw(recorder)
        switch.isChecked = true
        switch.draw(recorder)
        assertEquals(TvStyle.positive, switch.trackColor)
        assertEquals(TvStyle.positive, tracks.last())
        assertNotEquals(TvStyle.positive, tracks.first())
        assertFalse(switch.isFocusable)
    }

    @Test fun focusedRowValueStaysReadableInBothThemes() {
        val (activity, _) = host()
        try {
            TvStyle.select(activity, TvStyle.themes.single { it.id == "dark" })
            assertEquals(Color.argb(140, 0, 0, 0), settingsValueColor(true))
            assertEquals(TvStyle.muted, settingsValueColor(false))
            TvStyle.select(activity, TvStyle.themes.single { it.id == "light" })
            assertEquals(Color.argb(140, 255, 255, 255), settingsValueColor(true))
            assertTrue(TvStyle.contrast(settingsValueColor(true), TvStyle.focus) >= 3.0)
        } finally {
            TvStyle.select(activity, TvStyle.themes.first())
        }
    }

    /** The setting's name: the label before the "  ·  value" part, or a toggle row's label child. */
    private fun label(row: View): String = when (row) {
        is TextView -> row.text.toString().substringBefore("  ·  ")
        is ViewGroup -> (row.getChildAt(0) as TextView).text.toString()
        else -> error("unexpected row $row")
    }

    /** Every category's focusable settings rows, captured from the code before the regrouping. */
    private val snapshot = mapOf(
        0 to listOf("检查更新", "更新线路"),
        1 to listOf(
            "默认清晰度", "自动降低清晰度", "默认倍速", "弹幕设置", "画面模式", "画面旋转", "竖屏播放",
            "解码方式", "播放线路", "清除视频缓存", "常驻播放进度", "显示网速", "自动连播",
            "跨季自动连播（需开启自动连播）", "看完整部后自动接相关剧单下一部（需开启自动连播）",
        ),
        2 to listOf("界面主题", "界面缩放", "启动页面", "随心看自动播放", "播放时钟"),
        3 to listOf("登录与账户管理", "手机控制台 · 搜索 / 遥控 / 账户片单"),
        4 to listOf("关于hongguoTV", "开源许可"),
    )

    @Test fun playbackCategoryKeepsEverySetting() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val library = get(activity, "library") as Library
            (get(library, "loader") as ExecutorService).submit {}.get(5, TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper()
            MainActivity::class.java.getDeclaredMethod("switchTab", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, 6)
            val root = activity.findViewById<View>(android.R.id.content)
            val density = activity.resources.displayMetrics.density
            val actual = (0 until 5).associateWith { category ->
                val entry = root.findViewWithTag<View>("settings-category-$category")
                assertEquals((40 * density).toInt(), entry.layoutParams.height)
                entry.performClick()
                @Suppress("UNCHECKED_CAST")
                val rows = get(activity, "settingsRows") as List<View>
                rows.forEach { row ->
                    assertTrue("$row must be focusable", row.isFocusable)
                    assertTrue("$row must be on screen", row.isAttachedToWindow)
                }
                // Every row sits in a rounded group; existing explanations become group footnotes.
                rows.forEach { row -> assertTrue(row.parent?.parent is SettingsGroup) }
                rows.map(::label)
            }
            assertEquals(snapshot.keys, actual.keys)
            root.findViewWithTag<View>("settings-category-1").performClick()
            val groups = mutableListOf<SettingsGroup>()
            fun collect(view: View) {
                if (view is SettingsGroup) groups += view
                if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
            }
            collect(root)
            assertEquals(listOf("画质", "播放", "存储"), groups.map { it.titleView?.text.toString() })
            assertEquals(listOf("默认清晰度", "自动降低清晰度", "解码方式"), groups[0].rows.map(::label))
            assertEquals(listOf("默认倍速", "自动连播", "显示网速"), groups[1].rows.take(3).map(::label))
            assertEquals(listOf("清除视频缓存"), groups[2].rows.map(::label))
            assertEquals("关闭后保持所选清晰度；片源不足时使用最高可用档，播放失败时可手动切换清晰度或解码方式。",
                groups[0].footnoteView!!.text.toString())
            snapshot.forEach { (category, expected) ->
                val got = actual.getValue(category)
                assertEquals("category $category count", expected.size, got.size)
                assertEquals("category $category items", expected.toSet(), got.toSet())
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
