// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.hongguotv.core.*
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/** Task 9: every remaining page and component draws readable focus states (spec 5.1, 5.6). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class RestyleSmokeTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    @After fun resetTheme() = TvStyle.select(activity, TvStyle.themes.first())

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)

    private fun layout(view: View, width: Int = 960, height: Int = 540) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        ShadowLooper.idleMainLooper()
    }

    private fun fill(drawable: Drawable?): Int = (drawable as GradientDrawable).color!!.defaultColor
    private fun radius(drawable: Drawable?): Float = (drawable as GradientDrawable).cornerRadius
    private val density get() = activity.resources.displayMetrics.density
    private val capsule get() = 999 * density

    private fun assertReadable(label: String, text: TextView, fill: Int) =
        assertTrue("$label contrast ${TvStyle.contrast(text.currentTextColor, fill)}",
            TvStyle.contrast(text.currentTextColor, fill) >= 4.5)

    // ---- Pickers -------------------------------------------------------------------------

    @Test fun pickerRowsArePillsWithAccentCheck() {
        val anchor = TextView(activity).apply { isFocusableInTouchMode = true }
        activity.setContentView(anchor)
        val tools = TvTools(activity)
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                tools.choose("默认清晰度", listOf("1080P", "720P", "480P"), anchor, {}, selected = 1)
                val root = ShadowAlertDialog.getLatestAlertDialog().findViewById<View>(android.R.id.content)
                val current = root.findViewWithTag<LinearLayout>("choice-1")
                val other = root.findViewWithTag<LinearLayout>("choice-0")
                val marker = current.getChildAt(current.childCount - 1) as TextView
                assertTrue(marker.text.toString().endsWith("✓"))
                assertEquals(TvStyle.accent, marker.currentTextColor)
                // The check stays legible as a glyph (>= 3:1) on the focus capsule too.
                assertTrue(TvStyle.contrast(TvStyle.accent, TvStyle.focus) >= 3.0)
                assertTrue(current.hasFocus())
                assertEquals(capsule, radius(current.background), .5f)
                assertEquals(TvStyle.focus, fill(current.background))
                assertReadable("${theme.id} focused picker row", current.getChildAt(0) as TextView, TvStyle.focus)
                other.requestFocus()
                assertEquals(capsule, radius(current.background), .5f)
                assertEquals(TvStyle.flatten(TvStyle.raised, TvVisual.panelColor), fill(current.background))
                assertEquals(TvStyle.text, (current.getChildAt(0) as TextView).currentTextColor)
                assertEquals(TvStyle.accent, marker.currentTextColor)
                tools.close()
            }
        } finally { tools.destroy() }
    }

    @Test fun gridPickerSelectedChoiceUsesRaisedCapsuleAndBodyText() {
        val tools = TvTools(activity)
        try {
            tools.chooseGrid("题材", listOf("全部", "穿越", "甜宠", "复仇", "逆袭"), 2, null) {}
            val root = ShadowAlertDialog.getLatestAlertDialog().findViewById<View>(android.R.id.content)
            val choices = views(root).filterIsInstance<TextView>().filter { it.isFocusable && it.text.isNotEmpty() && it.text.toString() in listOf("全部", "穿越", "甜宠", "复仇", "逆袭") }
            val selected = choices.single { it.text == "甜宠" }
            assertTrue(selected.hasFocus())
            assertReadable("grid focused", selected, TvStyle.focus)
            choices.single { it.text == "全部" }.requestFocus()
            assertEquals(TvStyle.raised, fill(selected.background))
            assertEquals(capsule, radius(selected.background), .5f)
            assertEquals(TvStyle.text, selected.currentTextColor)
        } finally { tools.destroy() }
    }

    @Test fun alertDialogButtonsAreCapsulesWithReadableFocus() {
        val tools = TvTools(activity)
        try {
            TvStyle.themes.forEach { theme ->
                TvStyle.select(activity, theme)
                tools.confirm("清除缓存", "确定清除？", null) {}
                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                // 用户要求：弹窗出来默认焦点在「确认」上。
                assertTrue(ok.hasFocus())
                assertEquals(TvStyle.focus, fill(ok.background))
                assertEquals(capsule, radius(ok.background), .5f)
                assertReadable("${theme.id} dialog button", ok, TvStyle.focus)
                assertEquals(TvStyle.text, cancel.currentTextColor)
                tools.close()
            }
        } finally { tools.destroy() }
    }

    // ---- Search --------------------------------------------------------------------------

    private fun searchPanel(history: List<String> = emptyList()) = TvSearchPanel(activity, "", history,
        TextView(activity).apply { id = View.generateViewId() }, { emptyList() }, {})

    @Test fun searchKeysScaleOnFocus() {
        val panel = searchPanel(listOf("红果"))
        try {
            activity.setContentView(panel)
            layout(panel)
            val key = views(panel).filterIsInstance<TextView>().first { it.text == "H" }
            key.requestFocus()
            settle()
            assertEquals(1.06f, key.scaleX, .001f)
            // Keys are 12dp-rounded blocks (spec 5.6), not capsules; focus = focus fill + onFocus ink.
            assertEquals(12 * density, radius(key.background), .5f)
            assertEquals(TvStyle.focus, fill(key.background))
            assertReadable("search key", key, TvStyle.focus)
            val delete = views(panel).filterIsInstance<TextView>().first { it.text == "删除" }
            delete.requestFocus()
            settle()
            assertEquals(1f, key.scaleX, .001f)
            assertEquals(12 * density, radius(key.background), .5f)
            assertEquals(TvStyle.text, key.currentTextColor)
            assertEquals(capsule, radius(delete.background), .5f)
            assertReadable("search action", delete, TvStyle.focus)
            val recent = views(panel).filterIsInstance<TextView>().first { it.text == "红果" }
            recent.requestFocus()
            assertEquals(12 * density, radius(recent.background), .5f)
            assertReadable("recent search", recent, TvStyle.focus)
        } finally { panel.suggestions.close() }
    }

    @Test fun searchSuggestionChipsReadableOnFocus() {
        val input = android.widget.EditText(activity)
        val view = SearchSuggestionsView(activity, input, emptyList(), { null }, { emptyList() }, {}, grid = true)
        try {
            activity.setContentView(FrameLayout(activity).apply { addView(input); addView(view) })
            view.restore(listOf("一念关山", "二十不惑"))
            val chip = view.viewAt(0) as TextView
            chip.requestFocus()
            assertEquals(TvStyle.focus, fill(chip.background))
            assertEquals(12 * density, radius(chip.background), .5f)
            assertReadable("suggestion chip", chip, TvStyle.focus)
            (view.viewAt(1) as TextView).requestFocus()
            assertEquals(TvStyle.text, chip.currentTextColor)
        } finally { view.close() }
    }

    // ---- Catalog grids (排行 / 找剧 / 搜索结果) ------------------------------------------------

    private fun catalog(columns: Int, bind: (Series, View?) -> View): ContinuousCatalogView {
        val upper = TextView(activity).apply { id = View.generateViewId(); isFocusable = true }
        val list = ContinuousCatalogView(activity, columns, upper, bind, {}, {}, { _, _ -> }, {})
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(upper)
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        list.show((1..12).map { Series("$it", "剧$it", badge = "全 $it 集") }, false)
        return list
    }

    @Test fun posterGridKeepsArtworkOnFocusWithRingAndScale() {
        val list = catalog(6) { item, recycled ->
            (recycled as? CatalogPosterCard ?: CatalogPosterCard(activity)).apply { show(item) }
        }
        try {
            layout(list.rootView)
            list.grid.requestFocus()
            layout(list.rootView)
            settle()
            val focused = list.grid.getChildAt(0) as CatalogPosterCard
            val other = list.grid.getChildAt(1) as CatalogPosterCard
            assertNotEquals("poster card must not get the white focus fill", TvStyle.focus, fill(focused.background))
            assertEquals(12 * density, radius(focused.background), .5f)
            assertNotNull(focused.poster.foreground)
            assertNull(other.poster.foreground)
            assertEquals(TvStyle.text, focused.title.currentTextColor)
            assertEquals(1.08f, focused.scaleX, .001f)
            assertEquals(1f, other.scaleX, .001f)
            assertTrue(TvStyle.contrast(focused.title.currentTextColor, TvStyle.background) >= 4.5)
        } finally { list.close() }
    }

    @Test fun searchResultCardTurnsReadableOnFocus() {
        val list = catalog(3) { item, recycled ->
            (recycled as? SearchResultCard ?: SearchResultCard(activity)).apply { show(item) }
        }
        try {
            layout(list.rootView)
            list.grid.requestFocus()
            layout(list.rootView)
            val card = list.grid.getChildAt(0)
            assertEquals(TvStyle.focus, fill(card.background))
            assertEquals(12 * density, radius(card.background), .5f)
            views(card).filterIsInstance<TextView>().forEach { assertReadable("search result", it, TvStyle.focus) }
            list.upper().requestFocus()
            layout(list.rootView)
            assertEquals(TvStyle.text, views(card).filterIsInstance<TextView>().first().currentTextColor)
        } finally { list.close() }
    }

    private fun ContinuousCatalogView.upper(): View = (parent as ViewGroup).getChildAt(0)

    @Test fun rankingTabsAreCapsulesAndSelectedUsesBodyText() {
        val state = RankBrowserState()
        val items = (1..12).map { Series(it.toString(), "剧$it") }
        state.endRefresh(RankBoard.ALL, RankSnapshot(RankBoard.ALL, items,
            ComicRanking(items.associate { it.id to RankPosition(it.id.toInt(), "热") }, 2, "今日已更新")))
        val nav = (0..7).map { TextView(activity).apply { id = View.generateViewId(); isFocusable = true } }
        val tools = TvTools(activity)
        val screen = RankingScreen(activity, state, nav, tools, { _, _ -> }, {}, { _, _ -> }, { _, _ -> })
        try {
            activity.setContentView(FrameLayout(activity).apply { addView(screen) })
            screen.start(false, false)
            layout(screen.rootView)
            val tabs = RankBoard.entries.map { board -> views(screen).filterIsInstance<TextView>().first { it.text == board.label } }
            val selected = tabs[RankBoard.ALL.ordinal]
            selected.requestFocus()
            assertTrue(selected.hasFocus())
            assertEquals(TvStyle.focus, fill(selected.background))
            assertReadable("focused ranking tab", selected, TvStyle.focus)
            tabs.first { it !== selected }.requestFocus()
            assertEquals(TvStyle.raised, fill(selected.background))
            assertEquals(capsule, radius(selected.background), .5f)
            assertEquals("selected tab uses body text, not accent", TvStyle.text, selected.currentTextColor)
            val grid = views(screen).filterIsInstance<android.widget.GridView>().single()
            grid.requestFocus()
            layout(screen.rootView)
            val card = grid.getChildAt(0) as CatalogPosterCard
            assertNotEquals(TvStyle.focus, fill(card.background))
            assertNotNull(card.poster.foreground)
            assertEquals(TvStyle.text, card.title.currentTextColor)
        } finally { screen.close(); tools.destroy() }
    }

    @Test fun discoveryChipsReadableOnFocus() {
        val state = DiscoveryBrowserState().apply {
            groups = listOf(DiscoveryGroup("genre", "类型", listOf(DiscoveryFilter("1", "都市"), DiscoveryFilter("2", "古装"))))
            items = (1..10).map { Series("$it", "作品$it") }
            loaded = true
        }
        val upper = TextView(activity).apply { id = View.generateViewId(); isFocusable = true }
        val screen = DiscoveryScreen(activity, state, upper, { _, _ -> }, {}, { _, _ -> }, { _, _, _ -> })
        activity.setContentView(screen)
        screen.start(false)
        layout(screen)
        val chips = views(screen).filterIsInstance<TextView>().filter { it.isFocusable && it.text.toString() in listOf("全部类型", "都市") }
        val all = chips.single { it.text == "全部类型" }
        val city = chips.single { it.text == "都市" }
        city.requestFocus()
        assertEquals(TvStyle.focus, fill(city.background))
        assertEquals(capsule, radius(city.background), .5f)
        assertReadable("discovery chip", city, TvStyle.focus)
        // "全部类型" is the current choice: raised capsule with body text, no accent.
        assertEquals(TvStyle.raised, fill(all.background))
        assertEquals(TvStyle.text, all.currentTextColor)
    }

    // ---- 我的 (library cards in MainActivity) -----------------------------------------------

    @Test fun libraryPosterCardsKeepTheirImageOnFocus() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val main = controller.get()
        try {
            val library = get(main, "library") as Library
            Library::class.java.getDeclaredField("index").apply { isAccessible = true }.set(library,
                LibraryIndex(BackupData(listOf(Series("111", "本机收藏测试")), emptyList(), emptySet(), emptyList(), BackupSettings())))
            val account = get(main, "cloudAccount") as AccountController
            account.onHistoryChanged = null
            set(account, "busy", true)
            MainActivity::class.java.getDeclaredMethod("switchTab", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, 3)
            @Suppress("UNCHECKED_CAST")
            val card = (get(main, "catalogCards") as Map<String, View>).getValue("111") as ViewGroup
            card.requestFocus()
            assertTrue(card.hasFocus())
            assertNotEquals("library card must not turn white", TvStyle.focus, fill(card.background))
            assertEquals(12 * density, radius(card.background), .5f)
            val artwork = card.getChildAt(0) as FrameLayout
            assertNotNull(artwork.foreground)
            views(card).filterIsInstance<TextView>().filter { it.text.toString() == "本机收藏测试" }
                .forEach { assertEquals(TvStyle.text, it.currentTextColor) }
            // Personal tabs (capsules): the current tab is raised with body text.
            val root = main.findViewById<View>(android.R.id.content)
            val tab = views(root).filterIsInstance<TextView>().first { it.text == "收藏" }
            assertFalse(tab.hasFocus())
            assertEquals(capsule, radius(tab.background), .5f)
            assertEquals(TvStyle.raised, fill(tab.background))
            assertEquals(TvStyle.text, tab.currentTextColor)
        } finally { controller.destroy() }
    }

    @Test fun libraryScrollKeepsTheScaledCardOfAMiddleRowInView() = libraryScroll(fits = false)

    /** Taller screen: a scaled row fits the viewport, so captions at the bottom edge are checked too. */
    @Test @Config(qualifiers = "w960dp-h1000dp-land-mdpi")
    fun libraryScrollKeepsTheWholeScaledRowInViewWhenItFits() = libraryScroll(fits = true)

    private fun libraryScroll(fits: Boolean) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val main = controller.get()
        try {
            val favorites = (1..20).map { Series("f$it", "收藏$it", badge = "全 $it 集") }
            val library = get(main, "library") as Library
            Library::class.java.getDeclaredField("index").apply { isAccessible = true }.set(library,
                LibraryIndex(BackupData(favorites, emptyList(), emptySet(), emptyList(), BackupSettings())))
            val account = get(main, "cloudAccount") as AccountController
            account.onHistoryChanged = null
            set(account, "busy", true)
            MainActivity::class.java.getDeclaredMethod("switchTab", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, 3)
            val decor = main.window.decorView
            val (w, h) = main.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            fun pump() {
                repeat(2) { layout(decor, w, h) }
                shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
                layout(decor, w, h)
            }
            pump()
            @Suppress("UNCHECKED_CAST")
            val cards = (get(main, "catalogCards") as Map<String, View>).values.toList()
            assertTrue("needs at least four rows", cards.size >= 16)
            val scroll = get(main, "catalogScroll") as android.widget.ScrollView
            // Down from row 0 to row 2 (bottom edge), then up from row 3 to row 1 (top edge).
            for (index in listOf(0, 5, 10, 15, 10, 5)) {
                val card = cards[index]
                card.requestFocus()
                pump()
                assertEquals(1.08f, card.scaleX, .001f)
                // Card bounds in the scroller's content coordinates, then grown by the 1.08 scale.
                val bounds = Rect(0, 0, card.width, card.height)
                scroll.offsetDescendantRectToMyCoords(card, bounds)
                val grow = card.height * (card.scaleY - 1f) / 2f
                val scaledTop = bounds.top - grow
                val scaledBottom = bounds.bottom + grow
                val view = "${scroll.scrollY}..${scroll.scrollY + scroll.height}"
                // The ring's top edge is never cut, moving down or up.
                assertTrue("card $index ring top $scaledTop above viewport $view", scaledTop >= scroll.scrollY - 1)
                // A scaled card that fits the viewport is fully visible, caption included.
                if (scaledBottom - scaledTop <= scroll.height)
                    assertTrue("card $index bottom $scaledBottom below viewport $view",
                        scaledBottom <= scroll.scrollY + scroll.height + 1)
            }
            assertTrue("the test must actually scroll", scroll.scrollY > 0)
            assertEquals("row vs viewport", fits, cards[0].height * 1.08f + 4 < scroll.height)
        } finally { controller.destroy() }
    }

    private fun get(target: Any, name: String): Any? =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private fun set(target: Any, name: String, value: Any?) {
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    // ---- Shared card helper (comments, producer works) ---------------------------------------

    @Test fun focusCardInksEveryTextOnTheFocusFillAndRestores() {
        val root = LinearLayout(activity)
        val other = TextView(activity).apply { isFocusable = true }
        val card = LinearLayout(activity).apply { isFocusable = true; orientation = LinearLayout.VERTICAL }
        val head = TextView(activity).apply { setTextColor(TvStyle.muted) }
        val body = TextView(activity).apply { setTextColor(TvStyle.text) }
        card.addView(head); card.addView(body)
        root.addView(other); root.addView(card)
        activity.setContentView(root)
        focusCard(card)
        assertEquals(12 * density, radius(card.background), .5f)
        card.requestFocus()
        assertEquals(TvStyle.focus, fill(card.background))
        assertReadable("card head", head, TvStyle.focus)
        assertReadable("card body", body, TvStyle.focus)
        other.requestFocus()
        assertEquals(TvStyle.muted, head.currentTextColor)
        assertEquals(TvStyle.text, body.currentTextColor)
    }

    // ---- Detail page: segmented control (ruling 3) -----------------------------------------

    @Test fun twelveSegmentsScrollAndNeverOverlapTheJumpCapsule() {
        val count = 237
        val labels = (0..(count - 1) / 20).map { "${it * 20 + 1}–${minOf((it + 1) * 20, count)}" }
        assertEquals(12, labels.size)
        val jump = TextView(activity).apply {
            id = View.generateViewId(); text = "跳转集数"; isFocusable = true
            setPadding(18, 0, 18, 0)
        }
        val bar = segmentedControl(activity, labels, 0, {}, jump)
        val root = FrameLayout(activity).apply { addView(bar, FrameLayout.LayoutParams(848, 46)) }
        activity.setContentView(root)
        layout(root, 960, 540)
        val segments = labels.indices.map { bar.findViewWithTag<TextView>("segment-$it") }
        fun visible(view: View): Rect? = Rect().takeIf { view.getGlobalVisibleRect(it) }
        val trailing = visible(jump)!!
        fun assertClear(i: Int) {
            val rect = visible(segments[i]) ?: return
            assertTrue("segment $i ${rect} overlaps 跳转集数 $trailing", rect.right <= trailing.left)
        }
        segments.indices.forEach(::assertClear)
        // D-pad: every segment is reachable by → and comes fully into view; the last → goes to 跳转集数.
        var cursor: View = segments.first()
        cursor.requestFocus()
        for (i in segments.indices) {
            assertSame(segments[i], cursor)
            assertTrue(cursor.hasFocus())
            layout(root, 960, 540)
            settle()
            // The focus animation has run: check the scaled capsule, not the resting bounds.
            assertEquals("segment $i scaled", 1.06f, cursor.scaleX, .001f)
            val rect = visible(cursor)
            assertNotNull("segment $i must be on screen when focused", rect)
            // Strictly inside the scroller's clip: a scaled capsule touching the clip edge is cut.
            val clip = visible(cursor.parent.parent.parent as View)!!
            assertTrue("segment $i scaled capsule $rect must sit inside the clip $clip",
                rect!!.left > clip.left && rect.right < clip.right)
            assertTrue("segment $i scaled width", rect.width() >= (cursor.width * cursor.scaleX).toInt())
            segments.indices.forEach(::assertClear)
            val next = root.findViewById<View>(cursor.nextFocusRightId)
            if (i < segments.lastIndex) { next.requestFocus(); cursor = next } else assertSame(jump, next)
        }
    }

    // ---- Settings switch (ruling 4) ---------------------------------------------------------

    @Test fun offSwitchStaysVisibleOnTheFocusedRow() {
        val switch = AppleSwitch(activity).apply { isChecked = false }
        val resting = switch.trackColor
        switch.rowFocused = true
        assertEquals(Color.rgb(0x78, 0x78, 0x80), switch.trackColor)
        assertEquals(255, Color.alpha(switch.trackColor))
        // White knob stands out from the opaque track; the track stands out from the white row.
        assertTrue(TvStyle.contrast(Color.WHITE, switch.trackColor) >= 3.0)
        assertTrue(TvStyle.contrast(switch.trackColor, Color.WHITE) >= 3.0)
        switch.isChecked = true
        assertEquals(TvStyle.positive, switch.trackColor)
        switch.isChecked = false
        switch.rowFocused = false
        assertEquals(resting, switch.trackColor)
    }

    @Test fun settingsToggleRowTellsItsSwitchAboutFocus() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val main = controller.get()
        try {
            set(get(main, "library")!!, "index", LibraryIndex(BackupData(emptyList(), emptyList(), emptySet(), emptyList(), BackupSettings())))
            MainActivity::class.java.getDeclaredMethod("switchTab", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(main, 6)
            val root = main.findViewById<View>(android.R.id.content)
            root.findViewWithTag<View>("settings-category-1").performClick()
            val switch = views(root).filterIsInstance<AppleSwitch>().first()
            val row = switch.parent as View
            row.requestFocus()
            assertTrue(switch.rowFocused)
            root.findViewWithTag<View>("settings-category-1").requestFocus()
            assertFalse(switch.rowFocused)
        } finally { controller.destroy() }
    }

    // ---- Player HUD (ruling 6) --------------------------------------------------------------

    @Test fun hudButtonsAreCirclesWithDarkInkWhenFocusedInEveryTheme() {
        TvStyle.themes.forEach { theme ->
            TvStyle.select(activity, theme)
            val root = LinearLayout(activity)
            val other = TextView(activity).apply { text = "x"; isFocusable = true; isFocusableInTouchMode = true }
            val speed = PlaybackIconButton(activity, "speed").apply { text = "倍速 1×" }
            root.addView(other); root.addView(speed, LinearLayout.LayoutParams(64, 52))
            activity.setContentView(root)
            layout(root)
            assertEquals(capsule, radius(speed.background), .5f)
            val resting = fill(speed.background)
            assertTrue("resting HUD pill stays translucent", Color.alpha(resting) < 80)
            assertEquals(Color.WHITE, Color.rgb(Color.red(resting), Color.green(resting), Color.blue(resting)))
            speed.requestFocus()
            settle()
            assertEquals(1.06f, speed.scaleX, .001f)
            assertEquals(Overlay.focus, fill(speed.background))
            assertEquals(capsule, radius(speed.background), .5f)
            val inks = mutableListOf<Int>()
            speed.draw(object : Canvas() {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) { inks += paint.color }
            })
            assertEquals(listOf(Overlay.onFocus), inks)
            other.requestFocus()
            assertFalse(speed.isFocused)
            inks.clear()
            speed.draw(object : Canvas() {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) { inks += paint.color }
            })
            assertEquals(listOf(Color.WHITE), inks)
        }
    }

    @Test fun hudProgressHasRoundCaps() {
        val drawable = TvVisual.roundProgress(activity) as LayerDrawable
        val bar = drawable.findDrawableByLayerId(android.R.id.progress)
        assertNotNull(bar)
        assertNotNull(drawable.findDrawableByLayerId(android.R.id.background))
        drawable.setBounds(0, 0, 200, 4)
        bar.level = 5000
        val radii = mutableListOf<Pair<RectF, Float>>()
        drawable.draw(object : Canvas() {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { radii += RectF(rect) to rx }
        })
        // Track and progress are both drawn as capsules: radius = half the 4px height.
        assertTrue(radii.size >= 2)
        radii.forEach { (_, r) -> assertEquals(2f, r, .01f) }
        assertEquals(100f, radii.last().first.width(), 1f)
        bar.level = 0
        radii.clear()
        drawable.draw(object : Canvas() {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { radii += RectF(rect) to rx }
        })
        assertEquals("empty progress draws only the track", 1, radii.size)
    }
}
