# 红果TV 苹果风格界面 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把红果TV 全应用换成 Apple TV 风格（深色、半透明面板、胶囊、焦点变白放大），并按示意图重排首页、详情、设置三页，不牺牲低配电视性能。

**Architecture:** 先在公共样式层（`TvStyle` / `TvVisual` / 新增 `TvFocus`）落地两套主题和统一焦点效果，所有页面自动换皮；再加静态模糊工具和首页大区"跟焦点换剧"控制器；最后逐页重排首页、详情、设置，并在电视上验收。

**Tech Stack:** Kotlin、Android View（全部代码拼界面，无布局 XML）、minSdk 对应 Android 9 设备、JUnit4 + Robolectric（`@Config(sdk = [28])`）。

**Spec:** `docs/superpowers/specs/2026-12-05-apple-style-ui-design.md`（示意图 `kotlin-tv/design/apple-style/mockup.html`）。每个任务的实现者都要读 spec 对应小节。

## Global Constraints

- 分支 `perf/low-end-tv`，代码在 `kotlin-tv/`，包名 `com.hongguotv.nativeapp`，源码 `app/src/main/kotlin/com/hongguotv/nativeapp/`，测试 `app/src/test/kotlin/com/hongguotv/nativeapp/`。
- 构建/测试命令（下文记作 `$G`）：在 `kotlin-tv/` 下 `./gradlew -Porg.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`。单测：`$G :app:testDebugUnitTest --tests 'com.hongguotv.nativeapp.<Test>'`；全量：`$G :core:test :app:testDebugUnitTest`。
- 主题只剩 2 套，id 沿用 `dark` / `light`；未知 id 回退 `dark`。
- 深色：背景 `#000000`，面板一级白 7%，二级白 12%，正文 `#F5F5F7`，次级 `rgba(235,235,245,.62)`，三级 `rgba(235,235,245,.36)`，分隔线 `rgba(84,84,88,.45)`，强调 `#FF5A4E`，开关开 `#30D158`。
- 浅色：背景 `#F2F2F7`、面板 `#FFFFFF`、正文 `#1C1C1E`、次级 `#3C3C43` 60%；焦点为深底白字。
- 焦点：白底黑字（海报不涂白，加 2dp 白边）；放大 海报 1.08 / 选集块 1.10 / 按钮 1.06 / 侧栏项 1.04 / 设置行 1.02；120ms 减速曲线；只改 `scaleX/scaleY/translationZ`，用 `View.animate()`。
- 圆角：海报/大卡 12dp，详情封面与首页大图 14dp，分组列表 14dp，选集块 12dp，弹窗面板 16dp；按钮全胶囊（高 34–36dp，圆角=高/2），纯图标按钮圆形。
- 字号：页面大标题 26–32sp 粗体，区块标题 15sp 半粗，正文 13.5–14sp，辅助 11.5–12.5sp；不得小于现有界面最小字号。
- 性能：不用 `RenderEffect`、不做每帧模糊；模糊图每张封面只算一次并缓存；不做持续循环动画；状态 drawable 一律走 ConstantState 缓存；每页最多一层全屏渐变 + 一层模糊背景。
- 不改业务逻辑、接口、播放链路；不增删任何设置项；不新增功能（首页大区不加"＋"）。
- 现有测试 `ThemeUsabilityTest`、`CatalogShellTest`、`BrandResourcesTest`、`HomeFeedScreenTest` 必须继续通过（按两套主题更新）。
- 提交：每个任务结束提交一次，英文 commit message，结尾带 `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`。开工前工作区里还有未提交的解码/缓存改动，**先由用户决定是否单独提交**，不要混进本计划的提交。

## Review Focus

1. **覆盖已有的焦点监听**：View 只有一个 `OnFocusChangeListener`，`TvFocus.apply` 若直接 set 会吞掉 `HomeScreen` 卡片的 `selected(...)` 回调，大区就不跟焦点了。期望：原回调照常触发。→ Task 2 测试 `applyKeepsTheCallersFocusCallback`。
2. **放大后被裁切**：每排第一张海报、侧栏首项放大 1.08/1.04 后左边被父容器裁掉。期望：首页行容器和侧栏 `clipChildren=false`、`clipToPadding=false`。→ Task 3、Task 6 测试。
3. **过期的大区结果**：快速翻海报或首页重建（`renderHome` 再次执行）后，旧剧的模糊图晚到覆盖新剧。期望：只显示最后停下的那部。→ Task 5 测试 `lateResultForAnEarlierSeriesIsDropped`。
4. **封面为空 / 加载失败**：`Series.cover == ""` 或图片失败时大区不能残留上一部的背景。期望：退回纯色渐变底，文字照常更新。→ Task 6 测试 `emptyCoverClearsThePreviousBackdrop`。
5. **浅色主题焦点对比度**：浅色下焦点"深底白字"若沿用白底会看不清。期望：两套主题的 `text/background`、`onFocus/focus` 对比度都 ≥ 4.5。→ Task 1 测试 `everyThemeKeepsReadableContrast`。

---

### Task 1: 两套苹果配色

**Files:**
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/TvStyle.kt:12-45`
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/ThemeUsabilityTest.kt`

**Interfaces:**
- Produces: `TvStyle.Palette` 新增字段 `tertiary: Int, focus: Int, onFocus: Int, separator: Int, positive: Int`（加在现有字段之后）；`TvStyle.tertiary/focus/onFocus/separator/positive` 取值属性；`TvStyle.themes` 恰好两项 `dark`（label "深色"）、`light`（label "浅色"）；`internal fun contrast(a: Int, b: Int): Double`（WCAG 对比度，半透明前景先按背景合成）。

- [ ] **Step 1: 写失败测试**（追加到 `ThemeUsabilityTest`）

```kotlin
@Test fun onlyTwoAppleThemesRemain() {
    assertEquals(listOf("dark", "light"), TvStyle.themes.map { it.id })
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
@Test fun legacySandThemeFallsBackToDark() { /* 写入 "sand" 后 TvStyle.load → current.id == "dark" */ }
```

- [ ] **Step 2: 运行确认失败** — `$G :app:testDebugUnitTest --tests 'com.hongguotv.nativeapp.ThemeUsabilityTest'`，期望编译失败（`positive` 等未定义）。
- [ ] **Step 3: 实现** — 按 Global Constraints 色值替换 `themes`；半透明色用 `Color.argb` 表示（例如面板一级 `0x12FFFFFF`），`contrast` 对带 alpha 的前景先与 `background` 合成再算相对亮度。浅色 `focus=#1C1C1E`、`onFocus=#FFFFFF`。
- [ ] **Step 4: 运行通过** — 同上命令，全部 PASS（含原有两条主题测试）。
- [ ] **Step 5: 提交** — `git add` 两个文件，`git commit -m "ui: two Apple-style palettes"`。

### Task 2: 统一焦点辅助与新的公共形状

**Files:**
- Create: `app/src/main/kotlin/com/hongguotv/nativeapp/TvFocus.kt`
- Modify: `TvStyle.kt`（`shape`、`card`），`TvVisual.kt`（`panel`、`row`、`tab`、`styleAlertDialog`、`backdrop`）
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/TvFocusTest.kt`

**Interfaces:**
- Consumes: Task 1 的 `TvStyle.focus/onFocus/separator`。
- Produces:
  - `internal enum class FocusKind(val scale: Float) { POSTER(1.08f), EPISODE(1.10f), BUTTON(1.06f), RAIL(1.04f), ROW(1.02f) }`
  - `internal object TvFocus { const val DURATION_MS = 120L; fun apply(view: View, kind: FocusKind, onChange: ((Boolean) -> Unit)? = null) }` —— 设置焦点监听：动画缩放、`translationZ`（聚焦 6dp，失焦 0）、对非 POSTER 换背景为 `TvStyle.card(focused=…)`，然后调用 `onChange`。
  - `TvStyle.card(context, focused, selected, kind: FocusKind = FocusKind.BUTTON)`：聚焦 = `focus` 填充；POSTER 聚焦 = 透明填充 + 2dp 白边；选中未聚焦 = 白 12%；圆角按 kind（POSTER/EPISODE 12dp，ROW 12dp，BUTTON/RAIL 胶囊 = 999dp 让 GradientDrawable 自动取半高）。缓存 key 加入 kind 和圆角。
  - `TvStyle.pill(context, color: Int): Drawable`（胶囊，同样走 ConstantState 缓存）。
  - `TvVisual.panel` 改为 16dp 圆角、`rgba(40,40,44,.92)`（浅色用 `#FFFFFF` 92%）。`row`/`tab` 委托给 `TvStyle.card`（tab 选中 = 白 12% 胶囊，不用强调色描边）。

- [ ] **Step 1: 写失败测试**

```kotlin
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28])
class TvFocusTest {
    @Test fun focusScalesByKindAndRestores() {
        // 建 View 放进 Activity，TvFocus.apply(view, FocusKind.EPISODE)；requestFocus 后 ShadowLooper 推进 120ms
        // assertEquals(1.10f, view.scaleX, .001f)；清焦点后推进 → scaleX == 1f
    }
    @Test fun applyKeepsTheCallersFocusCallback() {
        val seen = mutableListOf<Boolean>()
        // TvFocus.apply(view, FocusKind.POSTER) { seen += it }；聚焦再失焦 → seen == [true, false]
    }
    @Test fun cardDrawablesShareStatePerThemeAndKind() {
        // 两次 TvStyle.card(ctx, true, kind=ROW) 的 constantState 相同；切到 light 后不同
    }
    @Test fun focusedButtonUsesFocusFillAndPosterKeepsImage() {
        // card(ctx, true, kind=BUTTON) 的 GradientDrawable 颜色 == TvStyle.focus；kind=POSTER 填充透明
    }
}
```

- [ ] **Step 2: 运行确认失败** — `--tests 'com.hongguotv.nativeapp.TvFocusTest'`，期望 `TvFocus` 未定义。
- [ ] **Step 3: 实现** `TvFocus.kt` 和 `TvStyle/TvVisual` 改动。动画用 `animate().scaleX(s).scaleY(s).translationZ(z).setDuration(120).setInterpolator(DecelerateInterpolator())`；聚焦前 `animate().cancel()`。
- [ ] **Step 4: 运行** `TvFocusTest` + `ThemeUsabilityTest` + `CatalogShellTest`，全部 PASS。
- [ ] **Step 5: 全量** `$G :core:test :app:testDebugUnitTest` PASS（旧页面调用 `card()` 的默认参数不变，应不受影响）。
- [ ] **Step 6: 提交** — `git commit -m "ui: shared TvFocus helper and Apple-style shapes"`。

### Task 3: 左侧栏换皮

**Files:**
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/CatalogShell.kt`（rail 构建与 `paintNavigation`，约 40-120 行）
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/CatalogShellTest.kt`

**Interfaces:**
- Consumes: `TvFocus.apply(view, FocusKind.RAIL) { paint() }`、`TvStyle.card(kind=RAIL)`。
- Produces: 无新接口；条目与顺序不变。

- [ ] **Step 1: 写失败测试**（追加）—— `railItemsArePillsThatScaleWithoutClipping`：rail 容器及其父 `clipChildren == false`、`clipToPadding == false`；每个导航项高度 == 36dp；当前页项背景色 == 白 12%（`0x1FFFFFFF`），其余透明。
- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现** —— rail 背景用竖向 `GradientDrawable`（比主区稍亮的深灰，例如 `#141416 → #0A0A0B`，浅色按层级换算），右侧 1px `separator` 分隔线；条目 36dp 胶囊，普通文字 `muted`，焦点 `onFocus`；用 `TvFocus.apply` 代替原来的 `setOnFocusChangeListener`，回调里仍调用 `paint()`。
- [ ] **Step 4: 运行** `CatalogShellTest` PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: Apple-style side rail"`。

### Task 4: 静态模糊与模糊背景缓存

**Files:**
- Create: `app/src/main/kotlin/com/hongguotv/nativeapp/StaticBlur.kt`
- Create: `app/src/main/kotlin/com/hongguotv/nativeapp/BlurredBackdrops.kt`
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/StaticBlurTest.kt`

**Interfaces:**
- Produces:
  - `internal object StaticBlur { const val WIDTH = 48; fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray; fun darken(pixels: IntArray, factor: Float): IntArray; fun render(source: Bitmap): Bitmap }` —— `render` 先缩到 48px 宽（保持比例），`boxBlur(radius=4, passes=3)`，`darken(.55f)`，返回小图。
  - `internal class BlurredBackdrops(private val maxEntries: Int = 16, private val worker: Executor, private val main: Executor) { fun get(key: String): Bitmap?; fun request(key: String, source: () -> Bitmap?, done: (Bitmap?) -> Unit): Cancellable }`，`internal fun interface Cancellable { fun cancel() }`。LRU 用 `LinkedHashMap(accessOrder=true)`；`request` 命中缓存时同步回调；取消后不回调。
  - `internal fun blurredBackdropDrawable(context: Context, small: Bitmap?): Drawable` —— `BitmapDrawable`（`isFilterBitmap=true`，`CENTER_CROP` 效果用 `Gravity.FILL`）叠"左→右黑色渐变 + 底部到纯黑渐变"的 `LayerDrawable`；`small == null` 时只返回渐变层。

- [ ] **Step 1: 写失败测试**

```kotlin
class StaticBlurTest {
    @Test fun uniformImageStaysUniform() { /* 全 0xFF336699 → boxBlur 后每个像素不变 */ }
    @Test fun singleBrightPixelSpreadsAndKeepsAlpha() { /* 9x9 中心白其余黑，r=1 一遍 → 中心变暗、邻居变亮、alpha 全 0xFF */ }
    @Test fun darkenScalesRgbOnly() { /* 0xFF808080 * .5 → 0xFF404040 */ }
    @Test fun cacheEvictsLeastRecentlyUsed() { /* maxEntries=2，同步 Executor，请求 a,b，get(a)，请求 c → get(b)==null, get(a)!=null */ }
    @Test fun cancelledRequestNeverCallsBack() { /* worker 手动排队，cancel 后执行 → done 未被调用 */ }
}
```

  （`BlurredBackdrops` 的测试用 Robolectric 以创建 `Bitmap`；`boxBlur/darken` 是纯函数。）

- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现** —— 横竖两向滑动窗口求和的 box blur，边缘夹取；三遍近似高斯。
- [ ] **Step 4: 运行** `StaticBlurTest` PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: static cover blur with LRU backdrop cache"`。

### Task 5: 首页大区"跟焦点换剧"控制器

**Files:**
- Create: `app/src/main/kotlin/com/hongguotv/nativeapp/HeroFocusController.kt`
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/HeroFocusControllerTest.kt`

**Interfaces:**
- Consumes: Task 4 的 `BlurredBackdrops`、`Cancellable`。
- Produces:
  - `internal data class HeroTarget(val series: Series, val shelfTitle: String, val entry: HomeScreen.Entry?)`
  - `internal class HeroFocusController(private val handler: Handler, private val visible: () -> Boolean, private val load: (HeroTarget, (Bitmap?) -> Unit) -> Cancellable, private val show: (HeroTarget, Bitmap?) -> Unit, private val delayMs: Long = 250)`，方法：`fun focus(target: HeroTarget)`（重置 250ms 计时）、`fun onVisibilityChanged()`（重新露出时若 pending/last 与当前显示不同则立即应用）、`fun dispose()`（取消计时和在途加载）。
  - 规则：计时到点且 `visible()` 才调用 `load`；新 `focus` 取消上一次在途 `load`；`load` 结果只在 target 仍是最新时 `show`；不可见时只记下最新 target。

- [ ] **Step 1: 写失败测试**（Robolectric，主 Looper，`ShadowLooper.idleMainLooper(ms, MILLISECONDS)` 推进时间）

```kotlin
@Test fun onlyTheSeriesFocusedForQuarterSecondIsShown()   // focus(a)，100ms 后 focus(b)，再 250ms → show 只收到 b
@Test fun lateResultForAnEarlierSeriesIsDropped()         // a 计时到点开始 load 未完成；focus(b) → a 的 Cancellable.cancel 被调用；a 的回调晚到 → show 不含 a
@Test fun hiddenHeroDefersUntilVisibleAgain()             // visible=false 时 focus(a) 过 300ms → load 未调用；visible=true + onVisibilityChanged() → show(a)
@Test fun disposeCancelsPendingWork()                     // focus(a) 后 dispose，推进 300ms → load 未调用
```

- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现**（`Handler.postDelayed` + 自增 token 判断结果是否过期）。
- [ ] **Step 4: 运行** PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: debounced hero focus controller"`。

### Task 6: 首页重排（大区 + 海报行）

**Files:**
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/HomeSpotlight.kt`（整体重写布局）
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/HomeScreen.kt`（卡片样式 ~360-440，`selected` 回调带上行名，行容器裁切设置）
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/MainActivity.kt`（`renderHome` ~2107：构造大区与控制器、初始目标）
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/HomeSpotlightTest.kt`

**Interfaces:**
- Consumes: `TvFocus.apply(…, FocusKind.POSTER/BUTTON)`、`BlurredBackdrops`、`blurredBackdropDrawable`、`HeroFocusController`、`HeroTarget`、`ArtworkLoader.load(view, url, priority, widthPx, heightPx)`。
- Produces:
  - `HomeSpotlight(context, cover: (ImageView, String) -> Unit, open: (HeroTarget, Boolean) -> Unit)`，方法 `fun show(target: HeroTarget, backdrop: Bitmap?)`（200ms 透明度交叉淡入：新层 alpha 0→1，结束后移除旧层）、保留 `play` / `detail` 两个按钮引用（`play` 文案：有进度 "▶ 继续观看"，无进度 "▶ 播放"；`detail` 文案 "查看详情"）。高度在构造时即固定为主区高度的 55%（内容未到也占位）。
  - `HomeScreen` 的 `selected` 改为 `(Series, String /*label*/, String /*shelfTitle*/, Entry?) -> Unit`；`MainActivity` 中唯一调用方同步修改。

- [ ] **Step 1: 写失败测试**

```kotlin
@Test fun heroShowsShelfEyebrowAndResumeLabel()      // show(HeroTarget(series, "接着看", entryWithResume), null) → 眉题 "接着看"、颜色 == TvStyle.accent、play 文案 "▶ 继续观看"
@Test fun heroWithoutProgressOffersPlay()            // entry=null → "▶ 播放"
@Test fun emptyCoverClearsThePreviousBackdrop()      // 先 show(a, bitmap)，再 show(b(cover=""), null) 并推进 200ms → 背景层只剩渐变（无 BitmapDrawable）
@Test fun heroReservesHeightBeforeContentArrives()   // 刚构造未 show 时 layoutParams.height > 0
@Test fun posterRowsDoNotClipScaledCards()           // HomeScreen.render 后每个行容器 clipChildren=false、clipToPadding=false，左右 padding ≥ 海报宽 * .04
```

- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现 HomeSpotlight** —— 按 spec 5.3：左侧眉题 12sp 半粗强调色、剧名 32sp 粗体、元信息一行（第 N 集 · 进度 · 类型 · 总集数，取自 `Series.badge/tags` 与 `Entry`，不发详情请求）、两个胶囊按钮；右侧封面 150×214dp 圆角 14dp + `translationZ`。背景层铺满全宽：用负 margin 抵消 `CatalogShell` body 的 24dp 内边距。
- [ ] **Step 4: 实现 HomeScreen 卡片** —— 竖版海报 120×170dp、间距 20dp；海报下两行（剧名 12.5sp `text`、集数/进度 11.5sp `tertiary`）；有进度时海报内底部 3dp 白色进度条；焦点用 `TvFocus.apply(card, FocusKind.POSTER) { if (it) selected(series, label, shelf.title, entry) }`。
- [ ] **Step 5: 接线 MainActivity.renderHome** —— 建一个 Activity 级 `BlurredBackdrops`（worker 用现有后台执行器或单线程 `Executors.newSingleThreadExecutor()`，main 用 `mainExecutor`）；`load` 优先从 `ArtworkLoader` 内存缓存取封面，缺失才走正常加载；`visible` = 大区 `getGlobalVisibleRect` 为真；ScrollView 滚动监听里调用 `onVisibilityChanged()`；初始目标 = "接着看"第一部，否则第一排第一部；页面离开时 `dispose()`。大区按钮获得焦点时不调用 `focus()`，所以从第一排按"上"进入时大区停在最后选中的剧。不要让首屏等待模糊：先 `show(target, null)`，模糊回来再淡入。
- [ ] **Step 6: 运行** `HomeSpotlightTest`、`HomeFeedScreenTest` 及全量测试 PASS。
- [ ] **Step 7: 提交** — `git commit -m "ui: Apple-style home hero that follows focus"`。

### Task 7: 剧集详情重排

**Files:**
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/MainActivity.kt`（`showDetail` ~2782 起，选集分组 ~2912）
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/EpisodePanel.kt` / `EpisodeSelectorView.kt`（选集块样式与标记字号，不改标记逻辑）
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/RelatedWorksView.kt`（横版卡 150×84dp）
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/DetailLayoutTest.kt`

**Interfaces:**
- Consumes: `TvFocus`、`blurredBackdropDrawable`、Task 6 的 `BlurredBackdrops` 实例（同一个）、`TvTools.choose`（"⋯"菜单）。
- Produces: `internal fun segmentedControl(context: Context, labels: List<String>, selected: Int, onPick: (Int) -> Unit, trailing: View?): LinearLayout`（放 `TvVisual.kt`，详情的选集分组用，trailing 放"跳转集数"胶囊）；`internal fun favoriteGlyph(favorited: Boolean) = if (favorited) "✓" else "＋"`。

- [ ] **Step 1: 写失败测试**

```kotlin
@Test fun segmentedControlMarksCurrentSegment()   // 3 段 selected=1 → 第 1 段背景 白22%，其余 透明；点第 2 段回调 2
@Test fun favoriteGlyphReflectsState()            // favoriteGlyph(true) == "✓"，false == "＋"
@Test fun episodeTileKeepsExistingMarkers()       // EpisodeSelectorView 渲染 current=3,lastWatched=2,lastCompleted=1 → 三个块分别带 "当前"(accent)/"上次"/"已看"(muted)，小字 9.5sp；块尺寸 74×50dp
```

- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现** —— 按 spec 5.4：整页模糊背景；左上"‹ 返回"小胶囊（删"剧集详情"标题，焦点路径/返回键不变）；封面 138×196dp；剧名 30sp；标签行（白 10% 底胶囊）；简介 2 行省略；按钮排：主按钮"▶ 继续第 N 集 / 开始观看"、"评论"、圆形"＋/✓"（调用现有收藏逻辑）、圆形"⋯"（`TvTools.choose` 列出"完整简介""制作方"等原有次要操作）；分段选择器替换分组按钮；底部相关推荐横版卡。
- [ ] **Step 4: 运行** 新测试 + 全量 PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: Apple-style series detail"`。

### Task 8: 设置页分组列表

**Files:**
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/MainActivity.kt`（设置分类与 `setting`/`toggle` helper ~2395 起）
- Modify: `app/src/main/kotlin/com/hongguotv/nativeapp/TvVisual.kt`（分组容器、iOS 开关、行）
- Test: `app/src/test/kotlin/com/hongguotv/nativeapp/SettingsGroupsTest.kt`

**Interfaces:**
- Consumes: `TvFocus.apply(row, FocusKind.ROW)`、`TvStyle.positive/separator/tertiary`。
- Produces（`TvVisual.kt`）：
  - `internal class SettingsGroup(context: Context, title: String?, footnote: String?) : LinearLayout` + `fun add(row: View)` —— 白 7.5% 底、圆角 14dp，行间 16dp 左缩进分隔线，组名/脚注三级色小字；行聚焦时隐藏上下相邻分隔线。
  - `internal class AppleSwitch(context: Context) : View`（42×25dp，开 = `positive`，关 = 灰，`isChecked` 属性）。
  - `setting(label, action)` / `toggle(label, checked, change)` 签名不变，改为生成 44dp 行（右侧值 `muted` + "›"，聚焦后值变黑 55%）。

- [ ] **Step 1: 写失败测试**

```kotlin
@Test fun groupDrawsInsetSeparatorsBetweenRowsOnly()   // add 3 行 → 2 条分隔线，左 margin 16dp
@Test fun focusedRowHidesNeighbourSeparators()        // 第 2 行聚焦 → 两侧分隔线 INVISIBLE；失焦恢复
@Test fun switchUsesPositiveColorWhenOn()             // AppleSwitch.isChecked=true 绘制轨道色 == TvStyle.positive
@Test fun playbackCategoryKeepsEverySetting()         // 渲染"播放"分类，收集所有行文字 == 改动前的设置项集合（快照列表写死在测试里，先用当前代码跑出来）
```

- [ ] **Step 2: 运行确认失败**（最后一条先在旧代码上跑出快照填进测试，再改代码）。
- [ ] **Step 3: 实现** —— 中间分类列表每项 40dp 圆角 12dp、当前分类白 12%、右侧"›"；播放分类按 spec 分组：画质（默认清晰度、自动降低清晰度、解码方式）、播放（默认倍速、自动连播、显示网速……）、存储（清除视频缓存）；其他分类同思路分组；原说明文字移到组脚注。
- [ ] **Step 4: 运行** 新测试 + 全量 PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: iOS-style grouped settings"`。

### Task 9: 其余页面与组件换皮

**Files:**
- Modify: `TvTools.kt`（选择器/确认框行改胶囊，选中项强调色 "✓"）、`TvSearchPanel.kt`（键盘键 12dp 圆角块，焦点白底黑字）、`DiscoveryScreen.kt` / `RankingScreen.kt` / `HomeFeedScreen.kt`（页签胶囊、卡片走新 `card`）、`PlaybackIconButton.kt` / `PlaybackRecoveryUi.kt`（HUD 按钮胶囊/圆形、进度条圆头）
- Test: 现有测试 + `app/src/test/kotlin/com/hongguotv/nativeapp/RestyleSmokeTest.kt`

**Interfaces:**
- Consumes: `TvFocus`、`TvStyle.card/pill`、`TvVisual.panel/tab`。不新增接口，不改布局结构。

- [ ] **Step 1: 写失败测试** —— `pickerRowsArePillsWithAccentCheck`（`TvTools.choose` 弹出后当前项文字以 "✓" 结尾且颜色 == accent，行背景为胶囊）；`searchKeysScaleOnFocus`（键盘任一键聚焦后 `scaleX == 1.06`）。
- [ ] **Step 2: 运行确认失败**。
- [ ] **Step 3: 实现** —— 把各处自写的 `setOnFocusChangeListener` 换成 `TvFocus.apply`（保留原回调逻辑放进 `onChange`）；可用 `grep -n setOnFocusChangeListener` 逐个过（当前 33 处）。
- [ ] **Step 4: 运行** 全量 `$G :core:test :app:testDebugUnitTest` PASS。
- [ ] **Step 5: 提交** — `git commit -m "ui: restyle remaining pages, pickers and HUD"`。

### Task 10: 电视验收

**Files:** 无代码改动（发现问题回到对应任务修）。

- [ ] **Step 1: 打包安装** —— 按 memory 里的签名 release 命令打 `.perf` 包，`adb -s 192.168.2.5:5555 install -r app/build/platform/outputs/apk/release/app-armeabi-v7a-release.apk`。
- [ ] **Step 2: 性能对比** —— `adb logcat` 里取改动前后各 3 次 `Home first-frame` 与 `Playback first frame`，均值差不超过 10%；首页海报上按住方向键连续翻 5 秒，`adb shell dumpsys gfxinfo com.hongguotv.nativeapp.perf` 的 janky frames 比例不高于改动前。
- [ ] **Step 3: 逐页过焦点** —— 首页、随心看、找剧、搜索、排行榜、我的、设置（每个分类）、详情、播放器 HUD、至少两种选择器：截图（`adb shell screencap`）确认焦点可见、放大不被裁、文字可读、原来能到达的元素都能到达；首页确认大区随焦点换剧、快速翻动不闪、滚出屏幕后不切换。
- [ ] **Step 4: 浅色主题** —— 设置里切浅色，检查首页、详情、设置三页，再切回深色。
- [ ] **Step 5: 对照示意图** —— 三张主页面截图与 `kotlin-tv/design/apple-style/mockup.html` 结构对照，记录差异给用户。
